package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 工具注册表。新增工具调用 {@link #registerTool} 收口，重复名字直接报错。
 * 外部只通过 {@link #toProviderTools} / {@link #execTool} 两个出口访问。
 */
public final class Tools {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 单条命令最长运行时间，超时直接杀进程。 */
    static final long SHELL_TIMEOUT_MS = 10_000;
    /** 命令输出超过这个字符数就截断，避免撑爆上下文。 */
    static final int MAX_OUTPUT_CHARS = 2000;

    private static final List<Tool> REGISTRY = new ArrayList<>();
    /** 工具可见性（Day 11）：null = 全部可见；技能白名单收敛模型能看到的工具。 */
    private static List<String> visibleTools;

    static {
        registerTool(new CurrentTimeTool());
        registerTool(new ShellTool());
        FileTools.builtin().forEach(Tools::registerTool);
        WebTools.builtin().forEach(Tools::registerTool);
        GitTools.builtin().forEach(Tools::registerTool);
        VerifyTools.builtin().forEach(Tools::registerTool);
    }

    private Tools() {}

    /** 注册工具；重名直接报错。 */
    public static void registerTool(Tool tool) {
        if (REGISTRY.stream().anyMatch(t -> t.name().equals(tool.name()))) {
            throw new IllegalArgumentException("工具 " + tool.name() + " 已注册");
        }
        REGISTRY.add(tool);
    }

    /** 当前注册的工具名（插件失败回滚用）。 */
    public static List<String> registeredNames() {
        List<String> names = new ArrayList<>();
        for (Tool tool : REGISTRY) {
            names.add(tool.name());
        }
        return names;
    }

    /** 当前可见性过滤（null = 全部可见）；规划/技能收敛与执行强制共用。 */
    public static List<String> visible() {
        return visibleTools;
    }

    /** 注销工具（技能卸载时用）。 */
    public static void unregisterTool(String name) {
        REGISTRY.removeIf(t -> t.name().equals(name));
    }

    /** 收敛模型可见工具；null 恢复全部可见（技能白名单用）。 */
    public static void setVisibleTools(List<String> names) {
        visibleTools = names == null ? null : List.copyOf(names);
    }

    /** 工具表出口：请求里带给模型的工具定义（受可见性收敛）。 */
    public static List<ToolSpec> toProviderTools() {
        List<ToolSpec> specs = new ArrayList<>();
        for (Tool tool : REGISTRY) {
            if (visibleTools != null && !visibleTools.contains(tool.name())) {
                continue;
            }
            specs.add(new ToolSpec(tool.name(), tool.description(), tool.parametersSchema()));
        }
        return specs;
    }


    /** 给未自带授权的工具加统一闸门（技能 / 插件注册路径用，堵住旁路）。 */
    public static Tool gated(Tool tool) {
        return new Tool() {
            public String name() { return tool.name(); }
            public String description() { return tool.description(); }
            public com.fasterxml.jackson.databind.JsonNode parametersSchema() { return tool.parametersSchema(); }

            public String run(java.util.Map<String, Object> args) throws Exception {
                if (!Permissions.authorize(tool.name())) {
                    return "已取消执行";
                }
                return tool.run(args);
            }
        };
    }
    /** 执行出口：按名字执行工具，返回文本结果；出错返回错误文本（不让对话崩掉）。 */
    public static String execTool(String name, String argsJson) {
        Tool tool = REGISTRY.stream().filter(t -> t.name().equals(name)).findFirst().orElse(null);
        if (tool == null) {
            return "未知工具：" + name;
        }
        // 中央闸门：deny 一律拒绝（ask/allow 由工具自身的授权环节处理）
        if (Permissions.policyFor(name) == Permissions.Policy.deny) {
            return "权限拒绝：工具 " + name + " 不允许执行";
        }
        // 可见性也要在执行层强制：收敛不只是「看不见」，是真的调不动
        if (visibleTools != null && !visibleTools.contains(name)) {
            return "工具不可见：" + name;
        }
        try {
            Map<String, Object> args = JSON.readValue(
                    argsJson == null || argsJson.isBlank() ? "{}" : argsJson,
                    new TypeReference<Map<String, Object>>() {});
            // 工具结果统一脱敏：敏感环境变量的真实值不得进上下文
            return Permissions.redact(tool.run(args));
        } catch (Exception e) {
            return "工具执行失败：" + e.getMessage();
        }
    }

    // ---------- 内置工具 ----------

    /** 获取当前本地时间（Asia/Shanghai）。 */
    private static final class CurrentTimeTool implements Tool {
        public String name() { return "get_current_time"; }
        public String description() { return "获取当前本地时间（Asia/Shanghai）。"; }
        public JsonNode parametersSchema() { return emptyObjectSchema(); }
        public String run(Map<String, Object> args) {
            if (!Permissions.authorize("get_current_time")) {
                return "已取消执行";
            }
            return ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.CHINA));
        }
    }

    /** 在本地执行 shell 命令（bash -c），执行前会向用户确认。 */
    private static final class ShellTool implements Tool {
        public String name() { return "run_shell"; }
        public String description() {
            return "在本地执行一条 shell 命令（bash -c），返回合并后的标准输出/错误。是否确认由权限配置决定。纯查看文件请优先用 ls / read / glob。";
        }
        public JsonNode parametersSchema() {
            ObjectNode command = JSON.createObjectNode();
            command.put("type", "string");
            command.put("description", "要执行的 shell 命令");
            ObjectNode props = JSON.createObjectNode();
            props.set("command", command);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("command");
            schema.put("additionalProperties", false);
            return schema;
        }
        public String run(Map<String, Object> args) throws Exception {
            Object command = args.get("command");
            if (command == null || String.valueOf(command).isBlank()) {
                return "缺少参数 command";
            }
            String cmd = String.valueOf(command);
            // 沙箱先裁决：deny 直接拒（不问人），allow 免问直跑，其余照旧 ask
            Sandbox.Decision decision = Sandbox.check(cmd);
            if (decision.verdict() == Sandbox.Verdict.DENY) {
                return "命令被沙箱拒绝（命中规则：" + decision.rule() + "）";
            }
            if (decision.verdict() != Sandbox.Verdict.ALLOW
                    && !Permissions.authorize("run_shell", "即将执行命令：" + cmd)) {
                return "已取消执行";
            }
            Path out = Files.createTempFile("garland-shell", ".out");
            try {
                Process process = new ProcessBuilder("bash", "-c", cmd)
                        .redirectErrorStream(true)
                        .redirectOutput(out.toFile())
                        .start();
                if (!process.waitFor(SHELL_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(2, TimeUnit.SECONDS);
                    return truncate(Files.readString(out, StandardCharsets.UTF_8)) + "\n[命令超时已终止]";
                }
                String output = Files.readString(out, StandardCharsets.UTF_8);
                return truncate(output.isEmpty() ? "(无输出)" : output);
            } finally {
                Files.deleteIfExists(out);
            }
        }
    }

    /** 超长截断并标注，避免撑爆上下文。 */
    static String truncate(String text) {
        if (text.length() > MAX_OUTPUT_CHARS) {
            return text.substring(0, MAX_OUTPUT_CHARS) + "\n…(已截断)";
        }
        return text;
    }

    /** 无参数工具的空对象 Schema。 */
    static JsonNode emptyObjectSchema() {
        ObjectNode schema = JSON.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", JSON.createObjectNode());
        schema.put("additionalProperties", false);
        return schema;
    }
}

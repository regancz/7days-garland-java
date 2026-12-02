package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 内置工具的两个出口：模型看到的工具表（toProviderTools）与执行入口（execTool）。
 * Day 3 加入 run_shell；Day 4 起收口为 Tool 接口 + 注册表。
 */
public final class Tools {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 单条命令最长运行时间，超时直接杀进程。 */
    static final long SHELL_TIMEOUT_MS = 10_000;
    /** 命令输出超过这个字符数就截断，避免撑爆上下文。 */
    static final int MAX_OUTPUT_CHARS = 2000;

    private Tools() {}

    /** 获取当前本地时间（Asia/Shanghai）。 */
    private static final ToolSpec CURRENT_TIME = new ToolSpec(
            "get_current_time",
            "获取当前本地时间（Asia/Shanghai）。",
            emptyObjectSchema());

    /** 在本地执行一条 shell 命令（bash -c），执行前会向用户确认。 */
    private static final ToolSpec RUN_SHELL = new ToolSpec(
            "run_shell",
            "在本地执行一条 shell 命令（bash -c），返回合并后的标准输出/错误。执行前会向用户确认。",
            shellSchema());

    /** 工具表：请求里带给模型的全部工具定义。 */
    public static List<ToolSpec> toProviderTools() {
        return List.of(CURRENT_TIME, RUN_SHELL);
    }

    /** 按名字执行工具，返回文本结果；出错返回错误文本（不让对话崩掉）。 */
    public static String execTool(String name, String argsJson) {
        try {
            return switch (name) {
                case "get_current_time" -> ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.CHINA));
                case "run_shell" -> runShell(stringArg(argsJson, "command"));
                default -> "不认识的工具：" + name;
            };
        } catch (Exception e) {
            return "工具执行出错：" + e.getMessage();
        }
    }

    /**
     * 执行 shell 命令：确认 → 跑（输出落临时文件，避免管道堵死子进程）→ 超时杀 → 截断。
     */
    static String runShell(String command) throws IOException, InterruptedException {
        if (command == null || command.isBlank()) {
            return "缺少参数 command";
        }
        if (!Confirm.confirm("即将执行命令：" + command)) {
            return "已取消执行";
        }
        Path out = Files.createTempFile("garland-shell", ".out");
        try {
            Process process = new ProcessBuilder("bash", "-c", command)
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

    /** 超长截断并标注，避免撑爆上下文。 */
    static String truncate(String text) {
        if (text.length() > MAX_OUTPUT_CHARS) {
            return text.substring(0, MAX_OUTPUT_CHARS) + "\n…(已截断)";
        }
        return text;
    }

    /** 从工具参数 JSON 里取字符串参数；缺失返回 null。 */
    private static String stringArg(String argsJson, String key) throws IOException {
        JsonNode node = JSON.readTree(argsJson == null || argsJson.isBlank() ? "{}" : argsJson);
        JsonNode value = node.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }

    /** 无参数工具的空对象 Schema。 */
    static JsonNode emptyObjectSchema() {
        ObjectNode schema = JSON.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", JSON.createObjectNode());
        schema.put("additionalProperties", false);
        return schema;
    }

    /** run_shell 的参数 Schema：{command: string}，必填。 */
    static JsonNode shellSchema() {
        ObjectNode command = JSON.createObjectNode();
        command.put("type", "string");
        command.put("description", "要执行的 shell 命令");
        ObjectNode properties = JSON.createObjectNode();
        properties.set("command", command);
        ObjectNode schema = JSON.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", properties);
        schema.putArray("required").add("command");
        schema.put("additionalProperties", false);
        return schema;
    }
}

package io.github.regancz.garland;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * 权限模型（Day 8）：工具级策略 ask / allow / deny + 允许访问的根目录，
 * 由 .garland/Garland.json 配置；附带路径越界防护与敏感信息屏蔽。
 * 确认实现可注入（TUI 输入行 / Day 8 起的权限策略替换）。
 */
public final class Permissions {

    /** 工具策略。 */
    public enum Policy { ask, allow, deny }

    /** 权限配置：允许访问的根目录 + 每个工具的策略。 */
    public record PermissionConfig(Path root, Map<String, Policy> tools) {}

    /** 敏感环境变量名特征：值不得出现在工具结果里。 */
    private static final Pattern SENSITIVE_NAME = Pattern.compile("(?:KEY|TOKEN|SECRET|PASSWORD)", Pattern.CASE_INSENSITIVE);

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 七个内置工具的默认策略：只读免问，动手必问。 */
    static Map<String, Policy> defaultTools() {
        Map<String, Policy> tools = new LinkedHashMap<>();
        tools.put("get_current_time", Policy.allow);
        tools.put("run_shell", Policy.ask);
        tools.put("ls", Policy.allow);
        tools.put("read", Policy.allow);
        tools.put("glob", Policy.allow);
        tools.put("write", Policy.ask);
        tools.put("patch", Policy.ask);
        // Day 9：规划与委派工具（只改自己的 TODO 内存，无副作用）
        tools.put("todo_write", Policy.allow);
        tools.put("delegate_task", Policy.allow);
        // Day 10：长期记忆工具
        tools.put("memory_write", Policy.allow);
        tools.put("memory_search", Policy.allow);
        // Day 21：并行委派
        tools.put("delegate_parallel", Policy.allow);
        // Day 22：git 看免问、提交必须确认
        tools.put("git_status", Policy.allow);
        tools.put("git_diff", Policy.allow);
        tools.put("git_log", Policy.allow);
        tools.put("git_commit", Policy.ask);
        // Day 24：验证命令安全（allow），超时更长、结构化结果
        tools.put("verify", Policy.allow);
        // Day 12：仓库内检索免问；网页抓取是外发请求，必须确认
        tools.put("search", Policy.allow);
        tools.put("fetch", Policy.ask);
        // Day 14：知识库采集（外发/入库）ask，检索 allow
        tools.put("rag_add", Policy.ask);
        tools.put("rag_search", Policy.allow);
        return tools;
    }

    private static PermissionConfig config = new PermissionConfig(Path.of("..").toAbsolutePath().normalize(), defaultTools());
    private static Predicate<String> confirmFn = prompt -> false;

    private Permissions() {}

    /** 注入配置与确认实现（与 Confirm.setConfirmFn 同构）。 */
    public static void setup(PermissionConfig next, Predicate<String> fn) {
        config = next;
        confirmFn = fn;
    }

    public static Path permissionRoot() {
        return config.root();
    }

    /** 工具策略；未登记的工具一律 deny。 */
    public static Policy policyFor(String tool) {
        return config.tools().getOrDefault(tool, Policy.deny);
    }

    /** 补登记工具策略（已有配置不覆盖）：技能自带工具默认 ask。 */
    public static void ensureToolPolicy(String tool, Policy policy) {
        config.tools().putIfAbsent(tool, policy);
    }

    /** 工具执行闸门：allow 放行、deny 拒绝、ask 找人确认（prompt 先脱敏）。 */
    public static boolean authorize(String tool, String prompt) {
        Policy policy = policyFor(tool);
        if (policy == Policy.allow) {
            return true;
        }
        if (policy == Policy.deny) {
            return false;
        }
        return confirmFn.test(redact(prompt));
    }

    /** 默认询问文案。 */
    public static boolean authorize(String tool) {
        return authorize(tool, "工具 " + tool + " 请求执行");
    }

    /**
     * 返回根目录内的绝对路径：挡 `..` 与绝对路径，并用 realpath 挡住借符号链接越界。
     */
    public static Path safePath(String input) {
        Path root = config.root().toAbsolutePath().normalize();
        Path target = root.resolve(input).normalize();
        String sep = root.getFileSystem().getSeparator();
        String rel = root.relativize(target).toString();
        if (rel.equals("..") || rel.startsWith(".." + sep) || Path.of(rel).isAbsolute()) {
            throw new IllegalArgumentException("路径越界：" + input);
        }
        // 符号链接防护：从目标向上找到第一个真实存在的祖先，realpath 后再验一次
        Path existing = target;
        while (!Files.exists(existing, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            Path parent = existing.getParent();
            if (parent == null) {
                throw new IllegalArgumentException("路径越界：" + input);
            }
            existing = parent;
        }
        try {
            Path realRoot = root.toRealPath();
            Path realExisting = existing.toRealPath();
            String realRel = realRoot.relativize(realExisting).toString();
            if (realRel.equals("..") || realRel.startsWith(".." + sep)) {
                throw new IllegalArgumentException("路径越界：" + input);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("路径越界：" + input);
        }
        return target;
    }

    /** glob 模式只允许根目录内的相对写法。 */
    public static String safeGlob(String pattern) {
        if (pattern == null || pattern.isBlank() || pattern.startsWith("/") || pattern.contains("\\")
                || java.util.Arrays.stream(pattern.split("[/\\\\]+")).anyMatch(seg -> seg.equals(".."))) {
            throw new IllegalArgumentException("路径越界：" + pattern);
        }
        return pattern;
    }

    /** 只屏蔽敏感环境变量的真实值，普通输出保持原样。 */
    public static String redact(String text) {
        String result = text;
        for (Map.Entry<String, String> entry : System.getenv().entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (!SENSITIVE_NAME.matcher(name).find() || value == null || value.isEmpty()) {
                continue;
            }
            result = result.replace(value, "[REDACTED:" + name + "]");
        }
        return result;
    }

    /**
     * 从 .garland/Garland.json 加载配置：缺失时写入默认（root=..），
     * 写错时报错、不静默放宽。
     */
    public static PermissionConfig loadPermissions() {
        Path file = Path.of(".garland/Garland.json");
        String raw;
        if (!Files.exists(file)) {
            raw = "{\"root\": \"..\", \"tools\": {}}";
            try {
                Files.createDirectories(file.getParent());
                ObjectNode defaults = JSON.createObjectNode();
                defaults.put("root", "..");
                ObjectNode tools = defaults.putObject("tools");
                defaultTools().forEach((name, policy) -> tools.put(name, policy.name()));
                Files.writeString(file, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(defaults) + "\n",
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuntimeException("写入默认权限配置失败：" + e.getMessage(), e);
            }
        } else {
            try {
                raw = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuntimeException("读取权限配置失败：" + e.getMessage(), e);
            }
        }
        Map<String, Object> value;
        try {
            value = JSON.readValue(raw, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("Garland.json 不是合法 JSON");
        }
        Object rootValue = value.get("root");
        if (!(rootValue instanceof String root) || root.isBlank()) {
            throw new IllegalArgumentException("Garland.json 的 root 必须是非空字符串");
        }
        Map<String, Policy> tools = defaultTools();
        Object toolsValue = value.get("tools");
        if (toolsValue instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Policy policy;
                try {
                    policy = Policy.valueOf(String.valueOf(entry.getValue()));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("工具 " + entry.getKey() + " 的策略必须是 ask / allow / deny");
                }
                tools.put(String.valueOf(entry.getKey()), policy);
            }
        } else if (toolsValue != null) {
            throw new IllegalArgumentException("Garland.json 的 tools 必须是对象");
        }
        return new PermissionConfig(file.getParent().toAbsolutePath().resolve(root).normalize(), tools);
    }
}

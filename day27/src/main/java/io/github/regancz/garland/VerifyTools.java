package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 验证回路（Day 24）：改完就验，别等用户发现。verify 工具跑构建 / 测试
 * 命令并结构化返回「通过 / 失败 + 错误尾部」——和 run_shell 分开的理由：
 * 验证命令安全（allow 直放行）、超时更长、输出取尾部（错误都在最后）。
 */
public final class VerifyTools {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 验证命令的超时：构建比随手命令慢得多。 */
    static final long VERIFY_TIMEOUT_MS = 60_000;
    /** 结果只带输出尾部：成功输出没人看，失败原因都在结尾。 */
    static final int TAIL_CHARS = 1500;

    private VerifyTools() {}

    static List<Tool> builtin() {
        return List.of(new VerifyTool());
    }

    private static final class VerifyTool implements Tool {
        public String name() { return "verify"; }
        public String description() {
            return "运行构建 / 测试等验证命令并结构化返回结果（通过 / 失败 + 错误尾部）。改完代码后用它自验，默认 allow 策略。";
        }
        public JsonNode parametersSchema() {
            ObjectNode command = JSON.createObjectNode();
            command.put("type", "string");
            command.put("description", "验证命令，如 \"mvn -q compile\" 或 \"npm test\"");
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
            String command = String.valueOf(args.getOrDefault("command", "")).trim();
            if (command.isEmpty()) {
                return "缺少参数 command";
            }
            // 与 run_shell 同一道命令沙箱：危险前缀照样拒
            Sandbox.Decision decision = Sandbox.check(command);
            if (decision.verdict() == Sandbox.Verdict.DENY) {
                return "命令被沙箱拒绝（命中规则：" + decision.rule() + "）";
            }
            if (!Permissions.authorize("verify", "即将运行验证命令：\n" + command + "\n确认执行？")) {
                return "已取消执行";
            }
            Path out = Files.createTempFile("garland-verify", ".out");
            try {
                Process process = new ProcessBuilder("bash", "-c", command)
                        .redirectErrorStream(true)
                        .redirectOutput(out.toFile())
                        .start();
                if (!process.waitFor(VERIFY_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly();
                    return "验证超时（" + VERIFY_TIMEOUT_MS / 1000 + "s）：\n" + tail(Files.readString(out, StandardCharsets.UTF_8));
                }
                int code = process.exitValue();
                String output = Files.readString(out, StandardCharsets.UTF_8);
                return code == 0
                        ? "验证通过：\n" + tail(output)
                        : "验证失败（退出码 " + code + "）：\n" + tail(output);
            } finally {
                Files.deleteIfExists(out);
            }
        }
    }

    /** 取输出尾部（错误都在最后）。 */
    static String tail(String output) {
        String trimmed = output.strip();
        if (trimmed.isEmpty()) {
            return "(无输出)";
        }
        return trimmed.length() <= TAIL_CHARS ? trimmed : "…" + trimmed.substring(trimmed.length() - TAIL_CHARS);
    }
}

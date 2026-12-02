package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 命令沙箱（Day 26）：run_shell 的命令级闸门——按前缀三层策略
 * deny / ask / allow，危险命令直接拒绝（连问都不问），白名单命令免问直跑，
 * 其余照旧问人。`.garland/sandbox.json` 可覆盖默认规则。
 */
public final class Sandbox {

    /** 一个命令的裁决。 */
    public enum Verdict { DENY, ASK, ALLOW }

    /** 裁决 + 命中的规则（deny 时给人看）。 */
    public record Decision(Verdict verdict, String rule) {}

    static final Path FILE = Path.of(".garland/sandbox.json");

    /** 默认拒绝的命令前缀：这些连问都不用问。 */
    static final List<String> DEFAULT_DENY = List.of(
            "rm -rf", "sudo", "mkfs", ":(){", "shutdown", "reboot", "halt",
            "chown -R", "kill -9 1", "chmod -R 777", "dd if=", "mkfs.ext", "> /dev/");

    private static final ObjectMapper JSON = new ObjectMapper();

    private static List<String> denyPatterns = new ArrayList<>(DEFAULT_DENY);
    private static List<String> askPatterns = new ArrayList<>();
    private static List<String> allowPatterns = new ArrayList<>();

    private Sandbox() {}

    /** 加载 .garland/sandbox.json（可选）：{deny:[], ask:[], allow:[]} 前缀规则。 */
    public static void load() {
        denyPatterns = new ArrayList<>(DEFAULT_DENY);
        askPatterns = new ArrayList<>();
        allowPatterns = new ArrayList<>();
        if (!Files.exists(FILE)) {
            return;
        }
        try {
            Map<String, List<String>> rules = JSON.readValue(FILE.toFile(), new TypeReference<Map<String, List<String>>>() {});
            if (rules.get("deny") != null) {
                denyPatterns.addAll(rules.get("deny"));
            }
            if (rules.get("ask") != null) {
                askPatterns.addAll(rules.get("ask"));
            }
            if (rules.get("allow") != null) {
                allowPatterns.addAll(rules.get("allow"));
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("sandbox.json 格式无效（应为 {deny:[],ask:[],allow:[]}）");
        }
    }

    /** 裁决一个命令：deny > allow > ask > 默认 ask。 */
    public static Decision check(String command) {
        String trimmed = command == null ? "" : command.trim();
        for (String pattern : denyPatterns) {
            if (!pattern.isEmpty() && trimmed.startsWith(pattern)) {
                return new Decision(Verdict.DENY, pattern);
            }
        }
        for (String pattern : allowPatterns) {
            if (!pattern.isEmpty() && trimmed.startsWith(pattern)) {
                return new Decision(Verdict.ALLOW, pattern);
            }
        }
        for (String pattern : askPatterns) {
            if (!pattern.isEmpty() && trimmed.startsWith(pattern)) {
                return new Decision(Verdict.ASK, pattern);
            }
        }
        return new Decision(Verdict.ASK, "默认");
    }
}

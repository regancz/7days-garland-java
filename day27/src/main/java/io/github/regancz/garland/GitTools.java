package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Git 工具组（Day 22）：把版本控制接进工具表——看（status / diff / log）
 * 免问，动手（commit）必须 ask 确认。命令在权限根目录下执行，
 * 输出统一截断防撑爆上下文。
 */
public final class GitTools {

    private static final ObjectMapper JSON = new ObjectMapper();

    private GitTools() {}

    static List<Tool> builtin() {
        return List.of(new GitStatusTool(), new GitDiffTool(), new GitLogTool(), new GitCommitTool());
    }

    /** 在权限根下跑 git，超时 10s，返回合并输出。 */
    private static String git(String... args) throws Exception {
        List<String> command = new java.util.ArrayList<>();
        command.add("git");
        command.add("-C");
        command.add(Permissions.permissionRoot().toString());
        command.addAll(List.of(args));
        java.nio.file.Path out = java.nio.file.Files.createTempFile("garland-git", ".out");
        try {
            Process process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(out.toFile())
                    .start();
            if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "git 执行超时（10s）";
            }
            return java.nio.file.Files.readString(out, StandardCharsets.UTF_8);
        } finally {
            java.nio.file.Files.deleteIfExists(out);
        }
    }

    private static final class GitStatusTool implements Tool {
        public String name() { return "git_status"; }
        public String description() { return "查看工作区状态（git status --short）：改了什么、有没有未跟踪文件。"; }
        public JsonNode parametersSchema() { return Tools.emptyObjectSchema(); }
        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize("git_status")) {
                return "已取消执行";
            }
            String output = git("status", "--short").trim();
            return output.isEmpty() ? "(工作区干净)" : Tools.truncate(output);
        }
    }

    private static final class GitDiffTool implements Tool {
        public String name() { return "git_diff"; }
        public String description() { return "查看改动 diff（默认未暂存；staged=true 看已暂存）。"; }
        public JsonNode parametersSchema() {
            ObjectNode staged = JSON.createObjectNode();
            staged.put("type", "boolean");
            staged.put("description", "true 看已暂存的改动，默认 false");
            ObjectNode props = JSON.createObjectNode();
            props.set("staged", staged);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            return schema;
        }
        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize("git_diff")) {
                return "已取消执行";
            }
            boolean staged = Boolean.parseBoolean(String.valueOf(args.getOrDefault("staged", "false")));
            String output = staged ? git("diff", "--staged").trim() : git("diff").trim();
            return output.isEmpty() ? "(无改动)" : Tools.truncate(output);
        }
    }

    private static final class GitLogTool implements Tool {
        public String name() { return "git_log"; }
        public String description() { return "查看最近的提交记录（git log --oneline）。"; }
        public JsonNode parametersSchema() {
            ObjectNode limit = JSON.createObjectNode();
            limit.put("type", "integer");
            limit.put("description", "最多显示几条，默认 10");
            ObjectNode props = JSON.createObjectNode();
            props.set("limit", limit);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            return schema;
        }
        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize("git_log")) {
                return "已取消执行";
            }
            int limit = 10;
            Object raw = args.get("limit");
            if (raw != null) {
                try {
                    limit = Math.max(1, Integer.parseInt(String.valueOf(raw)));
                } catch (NumberFormatException ignore) {
                    // 非法 limit 用默认值
                }
            }
            String output = git("log", "--oneline", "-" + limit).trim();
            return output.isEmpty() ? "(还没有提交)" : Tools.truncate(output);
        }
    }

    /** 提交（ask）：git add -A 后按消息提交；没有改动就不制造空提交。 */
    private static final class GitCommitTool implements Tool {
        public String name() { return "git_commit"; }
        public String description() { return "提交全部当前改动（git add -A && git commit -m）。会改变仓库历史，执行前需要确认。"; }
        public JsonNode parametersSchema() {
            ObjectNode message = JSON.createObjectNode();
            message.put("type", "string");
            message.put("description", "提交说明");
            ObjectNode props = JSON.createObjectNode();
            props.set("message", message);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("message");
            schema.put("additionalProperties", false);
            return schema;
        }
        public String run(Map<String, Object> args) throws Exception {
            String message = String.valueOf(args.getOrDefault("message", "")).trim();
            if (message.isEmpty()) {
                return "缺少参数 message";
            }
            if (!Permissions.authorize("git_commit", "即将提交全部改动：\n" + message + "\n确认提交？")) {
                return "已取消提交";
            }
            String status = git("status", "--short").trim();
            if (status.isEmpty()) {
                return "(没有可提交的改动)";
            }
            git("add", "-A");
            String output = git("commit", "-m", message).trim();
            return output.isEmpty() ? "提交失败：无输出" : Tools.truncate(output);
        }
    }
}

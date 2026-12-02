package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 文件工具五个：ls / read / glob 只读免确认；write / patch 写入前展示 diff + 确认。
 * Day 8 起全部路径过 {@link Permissions#safePath}（根目录隔离），写入前
 * {@link Undo#backup} 留快照，动手类授权走 {@link Permissions#authorize}。
 */
public final class FileTools {

    /** glob 最多返回的条数，防止一次性撑爆上下文。 */
    static final int MAX_GLOB_RESULTS = 200;
    /** 写入前 diff 预览最多展示的行数，避免整文件覆盖时刷屏。 */
    static final int MAX_DIFF_LINES = 100;

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final java.nio.charset.Charset UTF8 = StandardCharsets.UTF_8;

    private FileTools() {}

    /** 五个文件工具，交给 Tools 注册表收口。 */
    static List<Tool> builtin() {
        return List.of(new LsTool(), new ReadTool(), new GlobTool(), new WriteTool(), new PatchTool());
    }

    // ---------- 只读三件（策略 allow 时免确认） ----------

    /** 列目录条目，目录名带 / 后缀。 */
    private static final class LsTool implements Tool {
        public String name() { return "ls"; }
        public String description() { return "列出目录下的条目（只读）。默认当前目录，目录元素带 / 后缀，目录在前。"; }
        public JsonNode parametersSchema() { return schema("path", false); }
        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize("ls")) {
                return "已取消执行";
            }
            Path dir = Permissions.safePath(str(args, "path", "."));
            if (!Files.isDirectory(dir)) {
                return "不是目录：" + dir;
            }
            List<String> names = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                for (Path entry : stream) {
                    names.add(Files.isDirectory(entry) ? entry.getFileName() + "/" : entry.getFileName().toString());
                }
            }
            Collections.sort(names);
            return names.isEmpty() ? "(空目录)" : String.join("\n", names);
        }
    }

    /** 读文件内容：超过 2000 字符截断并给出续读 offset，防大文件灌爆上下文。 */
    private static final class ReadTool implements Tool {
        public String name() { return "read"; }
        public String description() { return "读取文本文件内容（只读）。文件过大时自动截断，可用 offset 从指定字符偏移处分段续读。"; }
        public JsonNode parametersSchema() {
            ObjectNode props = JSON.createObjectNode();
            props.set("path", stringProp("要读取的文件路径。"));
            ObjectNode offset = JSON.createObjectNode();
            offset.put("type", "integer");
            offset.put("description", "从第 offset 个字符开始读，默认 0；用于分段读大文件。");
            props.set("offset", offset);
            return objectSchema(props, "path");
        }
        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize("read")) {
                return "已取消执行";
            }
            String path = str(args, "path", null);
            if (path == null) {
                return "缺少参数 path";
            }
            Path file = Permissions.safePath(path);
            if (!Files.isRegularFile(file)) {
                return "文件不存在：" + path;
            }
            String content = Files.readString(file, UTF8);
            Object offsetRaw = args.get("offset");
            long offset = offsetRaw == null ? 0 : Long.parseLong(String.valueOf(offsetRaw));
            if (offset < 0 || offset >= content.length()) {
                return "（文件共 " + content.length() + " 字符，offset " + offset + " 已到末尾）";
            }
            String slice = content.substring((int) offset);
            boolean truncated = slice.length() > Tools.MAX_OUTPUT_CHARS;
            if (truncated) {
                slice = slice.substring(0, Tools.MAX_OUTPUT_CHARS);
            }
            return "（文件共 " + content.length() + " 字符，已读第 " + offset + "-" + (offset + slice.length()) + " 段"
                    + (truncated ? "，续读传 offset=" + (offset + slice.length()) : "") + "）\n" + slice;
        }
    }

    /** 按 glob 模式找文件（固定以根目录为起点）。 */
    private static final class GlobTool implements Tool {
        public String name() { return "glob"; }
        public String description() { return "按通配符查找文件路径（只读，不含内容）。* 匹配单层内任意串、? 匹配单个字符、** 匹配任意多层目录；默认从当前目录查找，跳过 node_modules 与隐藏路径。"; }
        public JsonNode parametersSchema() { return schema("pattern", true); }
        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize("glob")) {
                return "已取消执行";
            }
            String pattern = str(args, "pattern", null);
            if (pattern == null || pattern.isBlank()) {
                return "缺少参数 pattern";
            }
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + Permissions.safeGlob(pattern));
            Path root = Permissions.permissionRoot();
            List<String> hits = new ArrayList<>();
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                    if (!dir.equals(root) && (name.equals("node_modules") || name.equals("target") || name.startsWith("."))) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (matcher.matches(root.relativize(file)) && hits.size() < MAX_GLOB_RESULTS) {
                        hits.add(root.relativize(file).toString());
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
            if (hits.isEmpty()) {
                return "(无匹配)";
            }
            Collections.sort(hits);
            String result = "匹配到 " + hits.size() + " 个：\n" + String.join("\n", hits);
            if (hits.size() >= MAX_GLOB_RESULTS) {
                result += "\n…(已达 " + MAX_GLOB_RESULTS + " 条上限)";
            }
            return result;
        }
    }

    // ---------- 写入两件（diff + 授权 + 备份） ----------

    /** 整文件写入：先展示 diff 预览，授权后备份、落盘。 */
    private static final class WriteTool implements Tool {
        public String name() { return "write"; }
        public String description() { return "写入或整体覆盖一个文本文件。ask 策略下展示新旧内容的 diff 并请求确认；自动创建缺失的父目录；适合新建文件或整体重写，小幅修改请优先用 patch。"; }
        public JsonNode parametersSchema() {
            ObjectNode props = JSON.createObjectNode();
            props.set("path", stringProp("目标文件路径"));
            props.set("content", stringProp("要写入的全部内容"));
            return objectSchema(props, "path", "content");
        }
        public String run(Map<String, Object> args) throws Exception {
            String path = str(args, "path", null);
            String content = str(args, "content", null);
            if (path == null) {
                return "缺少参数 path";
            }
            if (content == null) {
                return "缺少参数 content";
            }
            Path file = Permissions.safePath(path);
            String old = Files.exists(file) ? Files.readString(file, UTF8) : null;
            if (!Permissions.authorize("write", "\n" + diffPreview(old, content, path) + "确认写入 " + path + "？")) {
                return "已取消写入";
            }
            Undo.backup(file, old);
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, content, UTF8);
            return "已写入 " + path + "（" + content.length() + " 字符）";
        }
    }

    /** 局部补丁：unique old → new，授权后备份、落盘。 */
    private static final class PatchTool implements Tool {
        public String name() { return "patch"; }
        public String description() { return "对已有文本文件做局部修改：hunks 里每个 { old, new } 把文件中唯一出现的 old 片段替换为 new。应用前展示 diff 并请求确认；old 须在文件中唯一匹配，否则该片段失败。"; }
        public JsonNode parametersSchema() {
            ObjectNode hunk = JSON.createObjectNode();
            hunk.put("type", "object");
            ObjectNode hunkProps = JSON.createObjectNode();
            hunkProps.set("old", stringProp("要替换的原文（须在文件中唯一出现）"));
            hunkProps.set("new", stringProp("替换后的内容"));
            hunk.set("properties", hunkProps);
            hunk.putArray("required").add("old").add("new");
            hunk.put("additionalProperties", false);
            ObjectNode props = JSON.createObjectNode();
            props.set("path", stringProp("目标文件路径"));
            ObjectNode hunks = JSON.createObjectNode();
            hunks.put("type", "array");
            hunks.set("items", hunk);
            props.set("hunks", hunks);
            return objectSchema(props, "path", "hunks");
        }
        public String run(Map<String, Object> args) throws Exception {
            String path = str(args, "path", null);
            if (path == null) {
                return "缺少参数 path";
            }
            Object hunksValue = args.get("hunks");
            if (!(hunksValue instanceof List<?> hunks) || hunks.isEmpty()) {
                return "缺少参数 hunks";
            }
            Path file = Permissions.safePath(path);
            if (!Files.isRegularFile(file)) {
                return "文件不存在：" + path;
            }
            String old = Files.readString(file, UTF8);
            StringBuilder updated = new StringBuilder(old);
            StringBuilder preview = new StringBuilder("--- " + path + "\n+++ " + path + "\n");
            for (Object hunkValue : hunks) {
                Map<?, ?> hunk = (Map<?, ?>) hunkValue;
                Object oldRaw = hunk.get("old");
                Object newRaw = hunk.get("new");
                String oldText = oldRaw == null ? "" : String.valueOf(oldRaw);
                String newText = newRaw == null ? "" : String.valueOf(newRaw);
                int count = countOccurrences(updated.toString(), oldText);
                if (count != 1) {
                    return "修改片段不唯一（出现 " + count + " 次）：" + abbreviate(oldText);
                }
                preview.append("-").append(oldText).append("\n+").append(newText).append("\n");
                int at = updated.indexOf(oldText);
                updated.replace(at, at + oldText.length(), newText);
            }
            if (!Permissions.authorize("patch", "\n" + capLines(preview.toString()) + "应用补丁到 " + path + "？")) {
                return "已取消修改";
            }
            Undo.backup(file, old);
            Files.writeString(file, updated.toString(), UTF8);
            return "已修改 " + path;
        }
    }

    // ---------- 共用小工具 ----------

    /** 取字符串参数。 */
    private static String str(Map<String, Object> args, String key, String defaultValue) {
        Object value = args.get(key);
        return value == null ? defaultValue : String.valueOf(value);
    }

    /** 单个字符串参数的 Schema：{name: string}，required 控制是否必填。 */
    private static JsonNode schema(String name, boolean required) {
        ObjectNode props = JSON.createObjectNode();
        props.set(name, stringProp(name.equals("path") ? "要列出的目录路径，默认当前目录。" : "glob 模式，如 \"day4/*.ts\" 或 \"**/tools.ts\"。"));
        return required ? objectSchema(props, name) : objectSchema(props);
    }

    /** 字符串属性的 Schema 片段。 */
    private static ObjectNode stringProp(String description) {
        ObjectNode node = JSON.createObjectNode();
        node.put("type", "string");
        node.put("description", description);
        return node;
    }

    /** {type:object, properties, required, additionalProperties:false}。 */
    private static JsonNode objectSchema(ObjectNode properties, String... required) {
        ObjectNode schema = JSON.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", properties);
        com.fasterxml.jackson.databind.node.ArrayNode req = schema.putArray("required");
        for (String name : required) {
            req.add(name);
        }
        schema.put("additionalProperties", false);
        return schema;
    }

    /** 整文件 diff 预览：旧文 - 行、新文 + 行，超长截断。 */
    static String diffPreview(String oldContent, String newContent, String path) {
        List<String> lines = new ArrayList<>();
        lines.add("--- " + path + (oldContent == null ? "（新文件）" : ""));
        lines.add("+++ " + path);
        if (oldContent != null) {
            for (String line : oldContent.split("\n", -1)) {
                lines.add("-" + line);
            }
        }
        for (String line : newContent.split("\n", -1)) {
            lines.add("+" + line);
        }
        return capLines(String.join("\n", lines) + "\n");
    }

    /** 超过 MAX_DIFF_LINES 行截断标注。 */
    private static String capLines(String text) {
        String[] lines = text.split("\n", -1);
        if (lines.length <= MAX_DIFF_LINES) {
            return text;
        }
        StringBuilder capped = new StringBuilder();
        for (int i = 0; i < MAX_DIFF_LINES; i++) {
            capped.append(lines[i]).append('\n');
        }
        return capped.append("…(diff 过长已截断)\n").toString();
    }

    /** 子串出现次数。 */
    private static int countOccurrences(String haystack, String needle) {
        if (needle.isEmpty()) {
            return 0;
        }
        int count = 0;
        int at = 0;
        while ((at = haystack.indexOf(needle, at)) != -1) {
            count++;
            at += needle.length();
        }
        return count;
    }

    /** 把长文本缩成一行预览。 */
    private static String abbreviate(String text) {
        String oneLine = text.replace('\n', ' ');
        return oneLine.length() <= 40 ? oneLine : oneLine.substring(0, 40) + "…";
    }
}

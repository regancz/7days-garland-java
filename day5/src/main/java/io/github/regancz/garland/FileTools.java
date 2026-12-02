package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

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
 * Agent 的「读 → 改 → 验证」闭环从这里开始。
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

    // ---------- 只读三件（免确认） ----------

    /** 列目录条目，目录名带 / 后缀。 */
    private static final class LsTool implements Tool {
        public String name() { return "ls"; }
        public String description() { return "列出目录下的文件与子目录（目录带 / 后缀），path 缺省为当前目录。"; }
        public JsonNode parametersSchema() { return schema("path", false); }
        public String run(Map<String, Object> args) throws Exception {
            Path dir = Path.of(str(args, "path", "."));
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
            return String.join("\n", names);
        }
    }

    /** 读文件全文。 */
    private static final class ReadTool implements Tool {
        public String name() { return "read"; }
        public String description() { return "读取文件的全部内容（UTF-8）。"; }
        public JsonNode parametersSchema() { return schema("path", true); }
        public String run(Map<String, Object> args) throws Exception {
            String path = str(args, "path", null);
            if (path == null) {
                return "缺少参数 path";
            }
            Path file = Path.of(path);
            if (!Files.isRegularFile(file)) {
                return "文件不存在：" + path;
            }
            return Files.readString(file, UTF8);
        }
    }

    /** 按 glob 模式找文件。 */
    private static final class GlobTool implements Tool {
        public String name() { return "glob"; }
        public String description() { return "按 glob 模式（如 **/*.java）在当前目录树下查找文件，最多返回 " + MAX_GLOB_RESULTS + " 条。"; }
        public JsonNode parametersSchema() { return schema("pattern", true); }
        public String run(Map<String, Object> args) throws Exception {
            String pattern = str(args, "pattern", null);
            if (pattern == null || pattern.isBlank()) {
                return "缺少参数 pattern";
            }
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + pattern);
            Path root = Path.of(".");
            List<String> hits = new ArrayList<>();
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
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
            String result = String.join("\n", hits);
            if (hits.size() >= MAX_GLOB_RESULTS) {
                result += "\n…(已达 " + MAX_GLOB_RESULTS + " 条上限)";
            }
            return result;
        }
    }

    // ---------- 写入两件（diff + 确认） ----------

    /** 整文件写入：先展示 diff 预览再确认。 */
    private static final class WriteTool implements Tool {
        public String name() { return "write"; }
        public String description() { return "把 content 整体写入文件（覆盖），写入前展示 diff 并向用户确认。"; }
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
            Path file = Path.of(path);
            String old = Files.exists(file) ? Files.readString(file, UTF8) : null;
            System.out.print(Color.paint("sys", diffPreview(old, content, path)));
            if (!Confirm.confirm("写入文件 " + path + " ?")) {
                return "已取消写入";
            }
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, content, UTF8);
            return "已写入 " + path + "（" + content.length() + " 字符）";
        }
    }

    /** 局部补丁：把每个 hunk 里唯一的 old 换成 new，写入前展示 diff 并确认。 */
    private static final class PatchTool implements Tool {
        public String name() { return "patch"; }
        public String description() { return "局部修改文件：把每个修改片段中唯一出现的 old 替换为 new，应用前展示 diff 并向用户确认。"; }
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
            Path file = Path.of(path);
            if (!Files.isRegularFile(file)) {
                return "文件不存在：" + path;
            }
            StringBuilder updated = new StringBuilder(Files.readString(file, UTF8));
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
            System.out.print(Color.paint("sys", capLines(preview.toString())));
            if (!Confirm.confirm("应用补丁到 " + path + " ?")) {
                return "已取消修改";
            }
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
        props.set(name, stringProp("参数 " + name));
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

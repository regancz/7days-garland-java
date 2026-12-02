package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 可检索的长期记忆（Day 10）：.garland/memory.json 存字符串数组，
 * memory_write 写入（去重）、memory_search 按关键词命中打分。
 */
public final class Memory {

    static final Path MEMORY_FILE = Path.of(".garland/memory.json");

    private static final ObjectMapper JSON = new ObjectMapper();

    private static List<String> items = new ArrayList<>();

    private Memory() {}

    /** 启动时从磁盘恢复长期记忆；文件不存在等同于还没有记忆。 */
    public static void loadMemory() {
        if (!Files.exists(MEMORY_FILE)) {
            items = new ArrayList<>();
            return;
        }
        try {
            List<String> value = JSON.readValue(MEMORY_FILE.toFile(), new TypeReference<List<String>>() {});
            if (value == null || value.stream().anyMatch(s -> s == null)) {
                throw new IllegalArgumentException("memory.json 必须是字符串数组");
            }
            items = new ArrayList<>();
            for (String item : value) {
                String trimmed = item.trim();
                if (!trimmed.isEmpty()) {
                    items.add(trimmed);
                }
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("memory.json 必须是字符串数组");
        }
    }

    /** 注册记忆工具；模型判断某条信息值得跨会话保留时主动调用。 */
    public static void setupMemory(Runnable changed) {
        Tools.registerTool(Tools.gated(new MemoryWriteTool(changed)));
        Tools.registerTool(Tools.gated(new MemorySearchTool()));
    }

    public static List<String> listMemories() {
        return items;
    }

    /** 写长期记忆：独立、简洁、脱离对话也能理解的事实；去重。 */
    private static final class MemoryWriteTool implements Tool {
        private final Runnable changed;

        MemoryWriteTool(Runnable changed) {
            this.changed = changed;
        }

        public String name() { return "memory_write"; }
        public String description() {
            return "把值得跨会话保留的用户偏好、项目事实或重要决定写入长期记忆。不要记录临时任务进度或可随时从文件读到的内容。";
        }
        public JsonNode parametersSchema() {
            ObjectNode content = JSON.createObjectNode();
            content.put("type", "string");
            content.put("description", "一条独立、简洁、脱离当前对话也能理解的事实");
            ObjectNode props = JSON.createObjectNode();
            props.set("content", content);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("content");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) throws Exception {
            Object raw = args.get("content");
            String content = raw == null ? "" : String.valueOf(raw).trim();
            if (content.isEmpty()) {
                return "缺少参数 content";
            }
            if (items.contains(content)) {
                return "这条记忆已经存在";
            }
            List<String> next = new ArrayList<>(items);
            next.add(content);
            Files.createDirectories(MEMORY_FILE.getParent());
            Files.writeString(MEMORY_FILE,
                    JSON.writerWithDefaultPrettyPrinter().writeValueAsString(next) + "\n",
                    StandardCharsets.UTF_8);
            items = next;
            changed.run();
            return "已记住：" + content;
        }
    }

    /** 关键词搜索长期记忆：命中关键词个数打分，取前 10。 */
    private static final class MemorySearchTool implements Tool {
        public String name() { return "memory_search"; }
        public String description() {
            return "按关键词搜索长期记忆。需要回忆用户偏好、项目事实或以前的决定时调用；query 使用一个或多个空格分隔的关键词。";
        }
        public JsonNode parametersSchema() {
            ObjectNode query = JSON.createObjectNode();
            query.put("type", "string");
            query.put("description", "搜索关键词，多个词用空格分隔，如“博客 人称”");
            ObjectNode props = JSON.createObjectNode();
            props.set("query", query);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("query");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) {
            Object raw = args.get("query");
            String query = raw == null ? "" : String.valueOf(raw).toLowerCase();
            List<String> keywords = new ArrayList<>();
            for (String word : query.split("\\s+")) {
                if (!word.isEmpty()) {
                    keywords.add(word);
                }
            }
            if (keywords.isEmpty()) {
                return "缺少参数 query";
            }
            List<Map.Entry<String, Integer>> matches = new ArrayList<>();
            for (String content : items) {
                String lower = content.toLowerCase();
                int score = 0;
                for (String word : keywords) {
                    if (lower.contains(word)) {
                        score++;
                    }
                }
                if (score > 0) {
                    matches.add(Map.entry(content, score));
                }
            }
            matches.sort((a, b) -> b.getValue() - a.getValue());
            if (matches.isEmpty()) {
                return "没有找到相关记忆";
            }
            List<Map.Entry<String, Integer>> top = matches.subList(0, Math.min(10, matches.size()));
            StringBuilder text = new StringBuilder("找到 " + top.size() + " 条记忆：");
            for (int i = 0; i < top.size(); i++) {
                text.append('\n').append(i + 1).append(". ").append(top.get(i).getKey());
            }
            return text.toString();
        }
    }
}

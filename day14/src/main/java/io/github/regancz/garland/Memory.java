package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 可检索的长期记忆（Day 10 建立，Day 13 升级 BM25）：写入仍是整条落盘，
 * 检索时按窗口切块打分，长条目也能精确命中段落；每轮提问自动唤起相关记忆。
 */
public final class Memory {

    static final Path MEMORY_FILE = Path.of(".garland/memory.json");
    /** 写入单条记忆的最大字符数。 */
    static final int MAX_ENTRY_CHARS = 4000;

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

    /** 按 BM25 打分检索记忆块（手动调用）：query 是空格分隔的关键词。 */
    public static String searchMemory(String query) {
        List<String> keywords = new ArrayList<>();
        for (String word : query.toLowerCase().split("\\s+")) {
            if (!word.isEmpty() && !Bm25.STOPWORDS.contains(word)) {
                keywords.add(word);
            }
        }
        if (keywords.isEmpty()) {
            return "没有找到相关记忆";
        }
        List<Bm25.Chunk> chunks = chunks();
        List<Bm25.Chunk> hits = Bm25.topHits(keywords, chunks);
        return hits.isEmpty() ? "没有找到相关记忆"
                : "找到 " + hits.size() + " 条相关记忆：\n" + Bm25.formatHits(hits);
    }

    /**
     * 每轮对话前的自动唤起：把用户原话切成 bigram token 再检索，命中就以
     * 「自动唤起记忆」的形式拼进 system prompt——模型不用自觉去查。
     */
    public static String recallMemory(String rawText) {
        List<String> keywords = new ArrayList<>();
        for (String token : Bm25.tokenize(rawText)) {
            if (!Bm25.STOPWORDS.contains(token)) {
                keywords.add(token);
            }
        }
        if (keywords.isEmpty()) {
            return "";
        }
        List<Bm25.Chunk> hits = Bm25.topHits(keywords, chunks());
        return hits.isEmpty() ? ""
                : "自动唤起 " + hits.size() + " 条相关记忆（供参考）：\n" + Bm25.formatHits(hits);
    }

    /** 全部条目切成检索块。 */
    private static List<Bm25.Chunk> chunks() {
        List<Bm25.Chunk> chunks = new ArrayList<>();
        for (int entry = 0; entry < items.size(); entry++) {
            chunks.addAll(Bm25.chunkEntry(items.get(entry), entry));
        }
        return chunks;
    }

    /** 写长期记忆：整条落盘（超长截短），去重。 */
    private static final class MemoryWriteTool implements Tool {
        private final Runnable changed;

        MemoryWriteTool(Runnable changed) {
            this.changed = changed;
        }

        public String name() { return "memory_write"; }
        public String description() {
            return "把值得跨会话保留的用户偏好、项目事实或重要决定写入长期记忆。支持存多段长文，检索时会按块命中、返回相关段落。不要记录临时任务进度或可随时从文件读到的内容。";
        }
        public JsonNode parametersSchema() {
            ObjectNode content = JSON.createObjectNode();
            content.put("type", "string");
            content.put("description", "一条脱离当前对话也能独立理解的事实，可以是一段长文");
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
            String entry = content.length() > MAX_ENTRY_CHARS ? content.substring(0, MAX_ENTRY_CHARS) : content;
            if (items.contains(entry)) {
                return "这条记忆已经存在";
            }
            List<String> next = new ArrayList<>(items);
            next.add(entry);
            Files.createDirectories(MEMORY_FILE.getParent());
            Files.writeString(MEMORY_FILE,
                    JSON.writerWithDefaultPrettyPrinter().writeValueAsString(next) + "\n",
                    StandardCharsets.UTF_8);
            items = next;
            changed.run();
            return entry.length() < content.length() ? "已记住（过长已截短）：" + entry : "已记住：" + entry;
        }
    }

    /** BM25 关键词检索记忆块。 */
    private static final class MemorySearchTool implements Tool {
        public String name() { return "memory_search"; }
        public String description() {
            return "按 BM25 打分检索记忆块，返回命中的记忆块（精确到段）。需要回忆用户偏好、项目事实或以前的决定时调用；关键词越聚焦命中越准。";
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
            String query = raw == null ? "" : String.valueOf(raw);
            return query.trim().isEmpty() ? "缺少参数 query" : searchMemory(query);
        }
    }
}

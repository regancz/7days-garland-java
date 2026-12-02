package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 轻 RAG 知识库（Day 14）：rag_add 采集网页/文件（全文走内部通道、不经模型
 * 上下文）→ 切块建索引落盘 → rag_search 按问检索带来源。打分复用 Day 13 的 BM25。
 */
public final class Rag {

    static final Path RAG_FILE = Path.of(".garland/rag/index.json");
    /** 文档切块窗口：比记忆条目大（整篇文档），知识库检索的块粒度更粗。 */
    static final int RAG_CHUNK_SIZE = 800;
    /** 网络抓取最长等待。 */
    static final long FETCH_TIMEOUT_MS = 15_000;
    /** 单篇文档入库上限，超出直接整篇弃掉，防失控。 */
    static final int MAX_DOC_CHARS = 2 * 1024 * 1024;
    /** 一次检索最多返回的命中块数。 */
    static final int MAX_RESULTS = 4;

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 知识库里的一个文档：标题、来源、切块后的段落。 */
    public record RagDoc(String title, String source, String addedAt, List<Block> chunks) {}

    /** 文档的一块：原文偏移 + 文本。 */
    public record Block(int start, String text) {}

    private static List<RagDoc> docs = new ArrayList<>();

    private Rag() {}

    /** 启动时从磁盘恢复知识库；文件不存在等同于空库。 */
    public static void loadRag() {
        if (!Files.exists(RAG_FILE)) {
            docs = new ArrayList<>();
            return;
        }
        try {
            Map<String, Object> value = JSON.readValue(RAG_FILE.toFile(), new TypeReference<Map<String, Object>>() {});
            Object raw = value.get("docs");
            docs = new ArrayList<>();
            if (raw instanceof List<?> list) {
                List<RagDoc> parsed = JSON.convertValue(raw, new TypeReference<List<RagDoc>>() {});
                for (RagDoc doc : parsed) {
                    if (doc != null && doc.title() != null && doc.chunks() != null) {
                        docs.add(doc);
                    }
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("读取知识库失败：" + e.getMessage(), e);
        }
    }

    private static void saveRag() throws Exception {
        Files.createDirectories(RAG_FILE.getParent());
        Files.writeString(RAG_FILE,
                JSON.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("docs", docs)) + "\n",
                StandardCharsets.UTF_8);
    }

    /**
     * 采集一个网页（http/https）或本地文件进知识库。全文走内部通道，不经模型
     * 上下文；切块后连同索引落盘。重复来源直接跳过。
     */
    public static String addToRag(String source) {
        String target = source == null ? "" : source.trim();
        if (target.isEmpty()) {
            return "缺少要采集的来源";
        }
        if (!Permissions.authorize("rag_add", "即将把以下内容加入知识库：\n" + target + "\n确认采集？")) {
            return "已取消采集";
        }
        if (docs.stream().anyMatch(d -> d.source().equals(target))) {
            return "已在知识库中，跳过（重复采集）";
        }
        String title;
        String text;
        try {
            if (target.toLowerCase().startsWith("http://") || target.toLowerCase().startsWith("https://")) {
                HttpClient client = HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofMillis(FETCH_TIMEOUT_MS))
                        .build();
                HttpRequest request = HttpRequest.newBuilder(URI.create(target))
                        .timeout(Duration.ofMillis(FETCH_TIMEOUT_MS))
                        .GET()
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 400) {
                    return "抓取失败：HTTP " + response.statusCode();
                }
                String body = response.body();
                boolean isHtml = response.headers().firstValue("content-type").orElse("").contains("html");
                text = isHtml ? WebTools.htmlToText(body) : body;
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(?i)<title[^>]*>([^<]+)</title>").matcher(body);
                title = isHtml && m.find() ? m.group(1).trim() : target;
            } else {
                Path file = Permissions.safePath(target);
                text = Files.readString(file, StandardCharsets.UTF_8);
                if (target.toLowerCase().matches(".*\\.html?$")) {
                    text = WebTools.htmlToText(text);
                }
                title = file.getFileName().toString();
            }
        } catch (Exception e) {
            return "采集失败：" + e.getMessage();
        }
        if (text.trim().isEmpty()) {
            return "内容为空，未入库";
        }
        if (text.length() > MAX_DOC_CHARS) {
            return "内容过大（" + text.length() + " 字符，上限 2MB），未入库";
        }
        List<Bm25.Chunk> chunks = Bm25.chunkEntry(text, 0, RAG_CHUNK_SIZE);
        List<Block> blocks = new ArrayList<>();
        for (Bm25.Chunk chunk : chunks) {
            blocks.add(new Block(chunk.start(), chunk.text()));
        }
        String safeTitle = title.length() > 120 ? title.substring(0, 120) : title;
        List<RagDoc> next = new ArrayList<>(docs);
        next.add(new RagDoc(safeTitle, target, Instant.now().toString(), blocks));
        docs = next;
        try {
            saveRag();
        } catch (Exception e) {
            return "采集失败：" + e.getMessage();
        }
        return "已加入知识库：《" + safeTitle + "》共 " + text.length() + " 字符 / " + blocks.size() + " 块";
    }

    /** 在知识库里按 BM25 检索相关段落：query 支持自然语言或空格分隔关键词。 */
    public static String ragSearch(String query) {
        List<String> keywords = new ArrayList<>();
        for (String token : Bm25.tokenize(query)) {
            if (!Bm25.STOPWORDS.contains(token)) {
                keywords.add(token);
            }
        }
        if (keywords.isEmpty()) {
            return "没有命中任何知识块";
        }
        List<Bm25.Chunk> all = new ArrayList<>();
        for (int di = 0; di < docs.size(); di++) {
            List<Block> blocks = docs.get(di).chunks();
            for (int ci = 0; ci < blocks.size(); ci++) {
                all.add(new Bm25.Chunk(di, ci, blocks.get(ci).start(), blocks.get(ci).text()));
            }
        }
        if (all.isEmpty()) {
            return "知识库还是空的，先用 rag_add 或 /rag add 采集";
        }
        List<Bm25.Chunk> hits = Bm25.topHits(keywords, all).stream()
                .limit(MAX_RESULTS)
                .toList();
        if (hits.isEmpty()) {
            return "没有命中任何知识块，换个更聚焦的说法再试";
        }
        StringBuilder text = new StringBuilder("命中 " + hits.size() + " 块：");
        for (int i = 0; i < hits.size(); i++) {
            Bm25.Chunk hit = hits.get(i);
            RagDoc doc = docs.get(hit.entry());
            text.append('\n').append(i + 1).append(". 《").append(doc.title()).append("》第 ")
                    .append(hit.index() + 1).append(" 段：").append(hit.text().trim());
        }
        return text.toString();
    }

    /** 知识库总览：文档数、块数、字符数与文档清单。 */
    public static String ragStats() {
        if (docs.isEmpty()) {
            return "知识库还是空的（用 /rag add 采集，或让模型调用 rag_add）";
        }
        int blocks = docs.stream().mapToInt(d -> d.chunks().size()).sum();
        int chars = docs.stream().mapToInt(d -> d.chunks().stream().mapToInt(b -> b.text().length()).sum()).sum();
        StringBuilder text = new StringBuilder("知识库共 " + docs.size() + " 个文档 / " + blocks + " 块 / " + chars + " 字符：");
        for (int i = 0; i < docs.size(); i++) {
            RagDoc doc = docs.get(i);
            text.append('\n').append(i + 1).append(". 《").append(doc.title()).append("》（")
                    .append(doc.chunks().size()).append(" 块，").append(doc.source()).append("）");
        }
        return text.toString();
    }

    /** 注册 rag 工具：采集（ask）与检索（allow）。 */
    public static void setupRag(Runnable changed) {
        Tools.registerTool(Tools.gated(new RagAddTool()));
        Tools.registerTool(Tools.gated(new RagSearchTool()));
    }

    private static final class RagAddTool implements Tool {
        public String name() { return "rag_add"; }
        public String description() {
            return "把一个网页（http/https）或本地文件采集进知识库：全文切块、建索引，之后用 rag_search 按问检索。"
                    + "采集经过内部通道，正文不进入当前上下文，适合批量灌文档。回答涉及教程、资料前，若发现相关文档没入库，可先采集。默认 ask 策略。";
        }
        public com.fasterxml.jackson.databind.JsonNode parametersSchema() {
            com.fasterxml.jackson.databind.node.ObjectNode source = JSON.createObjectNode();
            source.put("type", "string");
            source.put("description", "网页完整 URL（http/https）或仓库内文件路径");
            com.fasterxml.jackson.databind.node.ObjectNode props = JSON.createObjectNode();
            props.set("source", source);
            com.fasterxml.jackson.databind.node.ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("source");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) {
            return addToRag(String.valueOf(args.getOrDefault("source", "")));
        }
    }

    private static final class RagSearchTool implements Tool {
        public String name() { return "rag_search"; }
        public String description() {
            return "按问题在知识库中检索相关段落（BM25 打分，带来源），回答涉及教程、资料、文档内容前先查它。";
        }
        public com.fasterxml.jackson.databind.JsonNode parametersSchema() {
            com.fasterxml.jackson.databind.node.ObjectNode query = JSON.createObjectNode();
            query.put("type", "string");
            query.put("description", "自然语言问题或关键词，如“历史压缩怎么触发”");
            com.fasterxml.jackson.databind.node.ObjectNode props = JSON.createObjectNode();
            props.set("query", query);
            com.fasterxml.jackson.databind.node.ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("query");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) {
            String query = String.valueOf(args.getOrDefault("query", "")).trim();
            return query.isEmpty() ? "缺少参数 query" : ragSearch(query);
        }
    }
}

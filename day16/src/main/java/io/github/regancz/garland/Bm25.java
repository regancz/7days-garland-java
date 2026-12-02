package io.github.regancz.garland;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * BM25-lite 检索（Day 13）：零依赖分词（中文 bigram + 英文整词）+ 固定窗口切块
 * + 平滑 idf 打分。记忆检索用它，Day 14 的知识库也复用同一套。
 */
public final class Bm25 {

    /** 条目按这个字符窗口切块；检索、返回都以块为单位，长条目也能精确定位到段。 */
    static final int CHUNK_SIZE = 320;
    /** 相邻块的字符重叠，避免一句结论恰好被切在块边界上。 */
    static final int CHUNK_OVERLAP = 80;
    /** 一次检索最多返回的命中块数，够用又不至于撑爆上下文。 */
    static final int MAX_RESULTS = 5;
    /** BM25 平滑参数。 */
    static final double K1 = 1.2;
    static final double B = 0.75;
    /** 查询里的虚词 / 常用字：命中再多也没有区分度，直接忽略。 */
    public static final Set<String> STOPWORDS = Set.of(
            "的", "了", "在", "是", "和", "一", "个", "也", "就", "都", "把", "被", "从", "到", "给",
            "与", "及", "这", "那", "并", "而", "等", "有", "没", "不", "我们", "一个", "可以");

    private Bm25() {}

    /** 条目的一块：属于哪条、条内第几段、原文偏移。 */
    public record Chunk(int entry, int index, int start, String text) {}

    /**
     * 按固定窗口 + 重叠把条目切成块；短条目（不超过窗口）就是一块。
     * size 参数供知识库按更大窗口切文档，省略时沿用记忆的默认窗口。
     */
    public static List<Chunk> chunkEntry(String text, int entry, int size) {
        List<Chunk> chunks = new ArrayList<>();
        if (text.length() <= size) {
            chunks.add(new Chunk(entry, 0, 0, text));
            return chunks;
        }
        int step = size - CHUNK_OVERLAP;
        for (int start = 0; ; start += step) {
            chunks.add(new Chunk(entry, chunks.size(), start, text.substring(start, Math.min(start + size, text.length()))));
            if (start + size >= text.length()) {
                break;
            }
        }
        return chunks;
    }

    /** 默认窗口的切块。 */
    public static List<Chunk> chunkEntry(String text, int entry) {
        return chunkEntry(text, entry, CHUNK_SIZE);
    }

    /** 归一化：转小写、空白压成一个空格。 */
    static String norm(String s) {
        return s.toLowerCase().replaceAll("\\s+", " ");
    }

    /**
     * 零依赖分词：中文连续段切成字符二元组（bigram），英文 / 数字保留整词。
     * 自然语言提问没有词边界，bigram 是换掉「必须空格分隔关键词」的最小代价。
     */
    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("[\\u4e00-\\u9fa5]+|[a-z0-9]+")
                .matcher(norm(text));
        while (m.find()) {
            String run = m.group();
            if (run.charAt(0) < 0x4e00 || run.charAt(0) > 0x9fa5 || run.length() == 1) {
                tokens.add(run);
            } else {
                for (int i = 0; i + 2 <= run.length(); i++) {
                    tokens.add(run.substring(i, i + 2));
                }
            }
        }
        return tokens;
    }

    /** 统计 term 在 text 中连续出现的次数（不重叠计数）。 */
    static int termCount(String text, String term) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(term, i)) >= 0) {
            n++;
            i += term.length();
        }
        return n;
    }

    /**
     * BM25-lite：每个查询词按「tf × 平滑 idf」贡献分数，再用文档长度做归一。
     * df 越大（出现越广的词）idf 越小，长块因为词频被摊薄也不会白白占优。
     */
    public static double bm25(String chunk, List<String> query, List<Chunk> all) {
        int n = all.size();
        double avgdl = 0;
        for (Chunk c : all) {
            avgdl += norm(c.text()).length();
        }
        avgdl /= n;
        String doc = norm(chunk);
        int dl = doc.length();
        double score = 0;
        for (String t : query) {
            int df = 0;
            for (Chunk c : all) {
                if (norm(c.text()).contains(t)) {
                    df++;
                }
            }
            double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
            int tf = termCount(doc, t);
            double normed = (tf * (K1 + 1)) / (tf + K1 * (1 - B + B * (dl / avgdl)));
            score += idf * normed;
        }
        return score;
    }

    /** 对 query tokens 做 BM25 检索，返回命中的 top-k 块。 */
    public static List<Chunk> topHits(List<String> query, List<Chunk> chunks) {
        List<Chunk> hits = new ArrayList<>();
        List<Double> scores = new ArrayList<>();
        for (Chunk chunk : chunks) {
            double score = bm25(chunk.text(), query, chunks);
            if (score > 0) {
                hits.add(chunk);
                scores.add(score);
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            order.add(i);
        }
        order.sort((a, b) -> Double.compare(scores.get(b), scores.get(a)));
        List<Chunk> result = new ArrayList<>();
        for (int i = 0; i < order.size() && result.size() < MAX_RESULTS; i++) {
            result.add(hits.get(order.get(i)));
        }
        return result;
    }

    /** 把命中块排成「条目 #N，第 M 段：内容」的可读列表，模型和用户看同一份。 */
    public static String formatHits(List<Chunk> hits) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            Chunk c = hits.get(i);
            if (i > 0) {
                text.append('\n');
            }
            text.append(i + 1).append(". （条目 #").append(c.entry() + 1)
                    .append("，第 ").append(c.index() + 1).append(" 段）").append(c.text().trim());
        }
        return text.toString();
    }
}

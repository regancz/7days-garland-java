package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 走出仓库的两个工具（Day 12）：search 在根目录内按内容检索（ripgrep 风格），
 * fetch 抓网页转纯文本（限 http/https，默认 ask 策略）。
 */
public final class WebTools {

    /** search 最多返回的命中行数，命中太多说明关键词不够聚焦。 */
    static final int MAX_SEARCH_RESULTS = 50;
    /** search 只扫不超过这个字节数的文本文件，跳过体积可疑的大文件。 */
    static final long MAX_SEARCH_FILE_SIZE = 1024 * 1024;
    /** fetch 最长的等待时间，超时按失败处理。 */
    static final long FETCH_TIMEOUT_MS = 15_000;

    private static final ObjectMapper JSON = new ObjectMapper();

    private WebTools() {}

    static List<Tool> builtin() {
        return List.of(new SearchTool(), new FetchTool());
    }

    /** 内容检索：返回「相对路径:行号: 内容」，格式照搬 ripgrep。 */
    private static final class SearchTool implements Tool {
        public String name() { return "search"; }
        public String description() {
            return "在根目录内按内容检索代码（忽略大小写）。返回 相对路径:行号: 内容，适合找「哪个文件里出现了某段文字/某个调用」。"
                    + "默认跳过 node_modules / target、隐藏路径、二进制与大于 1MB 的文件。";
        }
        public JsonNode parametersSchema() {
            ObjectNode pattern = JSON.createObjectNode();
            pattern.put("type", "string");
            pattern.put("description", "要检索的关键词，如 \"safePath\"、一个函数名或一行报错文案。");
            ObjectNode path = JSON.createObjectNode();
            path.put("type", "string");
            path.put("description", "要检索的相对目录，默认整个根目录；传子目录可加快速度。");
            ObjectNode props = JSON.createObjectNode();
            props.set("pattern", pattern);
            props.set("path", path);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("pattern");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize("search")) {
                return "已取消执行";
            }
            String pattern = String.valueOf(args.getOrDefault("pattern", "")).trim();
            if (pattern.isEmpty()) {
                return "缺少参数 pattern";
            }
            String sub = String.valueOf(args.getOrDefault("path", "")).trim();
            try {
                Path dir = sub.isEmpty() ? Permissions.permissionRoot() : Permissions.safePath(sub);
                List<String> hits = searchTree(dir, pattern.toLowerCase());
                if (hits.isEmpty()) {
                    return "没有匹配 \"" + pattern + "\"" + (sub.isEmpty() ? "" : "（在 " + sub + " 下）");
                }
                String hint = hits.size() >= MAX_SEARCH_RESULTS
                        ? "\n...(已达上限 " + MAX_SEARCH_RESULTS + " 行，换更聚焦的关键词再搜)" : "";
                return "匹配 \"" + pattern + "\" " + hits.size() + " 行：\n" + String.join("\n", hits) + hint;
            } catch (Exception e) {
                return "search 失败：" + e.getMessage();
            }
        }
    }

    /** 在 dir 目录内逐文件逐行做忽略大小写的包含匹配，凑满上限即停。 */
    private static List<String> searchTree(Path dir, String patternLower) throws Exception {
        Path root = Permissions.permissionRoot();
        String prefix = root.relativize(dir).toString().replace('\\', '/');
        List<String> hits = new ArrayList<>();
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                String name = d.getFileName() == null ? "" : d.getFileName().toString();
                if (!d.equals(dir) && (name.equals("node_modules") || name.equals("target") || name.startsWith("."))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (hits.size() >= MAX_SEARCH_RESULTS) {
                    return FileVisitResult.TERMINATE;
                }
                if (attrs.size() > MAX_SEARCH_FILE_SIZE) {
                    return FileVisitResult.CONTINUE;
                }
                byte[] bytes;
                try {
                    bytes = Files.readAllBytes(file);
                } catch (Exception e) {
                    return FileVisitResult.CONTINUE; // 文件可能在被遍历时被删除
                }
                // 跳过二进制（含空字节）
                for (byte b : bytes) {
                    if (b == 0) {
                        return FileVisitResult.CONTINUE;
                    }
                }
                String text = new String(bytes, StandardCharsets.UTF_8);
                String rel = (prefix.isEmpty() ? "" : prefix + "/")
                        + dir.relativize(file).toString().replace('\\', '/');
                String[] lines = text.split("\n", -1);
                for (int i = 0; i < lines.length && hits.size() < MAX_SEARCH_RESULTS; i++) {
                    if (lines[i].toLowerCase().contains(patternLower)) {
                        hits.add(rel + ":" + (i + 1) + ": " + lines[i]);
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return hits;
    }

    /** 网页抓取：http/https 限定、ask 确认、超时保护、HTML 转纯文本。 */
    private static final class FetchTool implements Tool {
        public String name() { return "fetch"; }
        public String description() {
            return "抓取一个网页并转成纯文本，让模型看到仓库之外的信息（文档、博文、报错页等）。默认 ask 策略，执行前需要确认；只支持 http/https。";
        }
        public JsonNode parametersSchema() {
            ObjectNode url = JSON.createObjectNode();
            url.put("type", "string");
            url.put("description", "要访问的完整网址，以 http:// 或 https:// 开头。");
            ObjectNode props = JSON.createObjectNode();
            props.set("url", url);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("url");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) {
            String input = String.valueOf(args.getOrDefault("url", "")).trim();
            if (input.isEmpty()) {
                return "缺少参数 url";
            }
            URI target;
            try {
                target = URI.create(input);
            } catch (Exception e) {
                return "URL 不合法：" + input;
            }
            if (!target.getScheme().equals("http") && !target.getScheme().equals("https")) {
                return "只支持 http/https 链接";
            }
            if (!Permissions.authorize("fetch", "即将访问网页：\n" + input + "\n确认抓取？")) {
                return "已取消抓取";
            }
            try {
                HttpClient client = HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofMillis(FETCH_TIMEOUT_MS))
                        .build();
                HttpRequest request = HttpRequest.newBuilder(target)
                        .timeout(Duration.ofMillis(FETCH_TIMEOUT_MS))
                        .GET()
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 400) {
                    return "请求失败：HTTP " + response.statusCode();
                }
                String contentType = response.headers().firstValue("content-type").orElse("");
                String body = contentType.contains("html") ? htmlToText(response.body()) : response.body();
                return truncateOutput(body);
            } catch (java.net.http.HttpTimeoutException e) {
                return "抓取超时（" + FETCH_TIMEOUT_MS / 1000 + "s），可稍后重试";
            } catch (Exception e) {
                return "抓取失败：" + e.getMessage();
            }
        }
    }

    /**
     * HTML 转纯文本：去 script/style/注释，块级标签收尾换行，去其余标签与实体。
     * 不追求完整解析，够把文档、博文读成模型能用的文本。
     */
    static String htmlToText(String html) {
        return html
                .replaceAll("(?is)<script.*?</script>", "")
                .replaceAll("(?is)<style.*?</style>", "")
                .replaceAll("(?s)<!--.*?-->", "")
                .replaceAll("(?i)</(?:p|div|h[1-6]|li|ul|ol|tr|td|th|table|pre|blockquote|section|article|header|footer)>", "\n")
                .replaceAll("(?i)<(?:br|hr)[^>]*>", "\n")
                .replaceAll("<[^>]+>", "")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .reduce((a, b) -> a + "\n" + b)
                .orElse("");
    }

    /** 超出阈值就截断输出，并附上原长度提示。 */
    static String truncateOutput(String text) {
        if (text.length() <= Tools.MAX_OUTPUT_CHARS) {
            return text;
        }
        return text.substring(0, Tools.MAX_OUTPUT_CHARS) + "\n...(输出已截断，原共 " + text.length() + " 字符)";
    }
}

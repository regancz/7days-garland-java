package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Garland 的薄 SDK（Day 19）：把 JSON-RPC 调用封装成方法，
 * 供嵌入方（脚本 / 服务）在自己的程序里驱动对话。
 */
public final class GarlandClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newHttpClient();
    private final String endpoint;

    public GarlandClient(String baseURL) {
        this.endpoint = baseURL.endsWith("/") ? baseURL + "rpc" : baseURL + "/rpc";
    }

    /** 一问一答：返回事件文本列表（done / 元事件不计）。 */
    public List<String> chat(String message) throws Exception {
        JsonNode result = call("chat", JSON.createObjectNode().put("message", message));
        List<String> events = new ArrayList<>();
        for (JsonNode event : result.path("events")) {
            if ("text".equals(event.path("type").asText())) {
                events.add(event.path("data").asText());
            }
        }
        return events;
    }

    /** 服务状态。 */
    public JsonNode status() throws Exception {
        return call("status", JSON.createObjectNode());
    }

    private JsonNode call(String method, JsonNode params) throws Exception {
        ObjectNodeHolder holder = new ObjectNodeHolder();
        holder.node.put("jsonrpc", "2.0");
        holder.node.put("id", 1);
        holder.node.put("method", method);
        holder.node.set("params", params);
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(holder.node.toString()))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        JsonNode envelope = JSON.readTree(response.body());
        if (envelope.has("error")) {
            throw new IllegalStateException("RPC 错误 " + envelope.path("error").path("code").asInt()
                    + "：" + envelope.path("error").path("message").asText());
        }
        return envelope.path("result");
    }

    /** 便捷的 ObjectNode 载体。 */
    private static final class ObjectNodeHolder {
        final com.fasterxml.jackson.databind.node.ObjectNode node = JSON.createObjectNode();
    }
}

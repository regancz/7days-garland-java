package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * JSON-RPC 服务（Day 19）：把 Agent 暴露给别的程序——POST /rpc，
 * 方法 chat（一问一答，事件数组返回）与 status（健康信息）。
 * 单聊防重入：忙时返回 busy 错误码，不让调用方无限排队。
 */
public final class RpcServer {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** JSON-RPC 2.0 错误码。 */
    static final int CODE_PARSE = -32700;
    static final int CODE_METHOD = -32601;
    static final int CODE_BUSY = -32000;

    private final Chat chat;
    private final String model;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private HttpServer server;
    private java.util.concurrent.ExecutorService executor;

    public RpcServer(Chat chat, String model) {
        this.chat = chat;
        this.model = model;
    }

    /** 绑定端口并开始服务；返回实际端口。 */
    public int start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        // 线程池让并发请求真正同时到达：否则单调度线程会把第二个请求排队，busy 守卫形同虚设
        executor = java.util.concurrent.Executors.newFixedThreadPool(4);
        server.setExecutor(executor);
        server.createContext("/rpc", this::handle);
        server.createContext("/status", ex -> respond(ex, 200,
                "{\"ok\":true,\"model\":\"" + model + "\"}"));
        server.start();
        return server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow(); // 不留非守护线程，JVM 能干净退出
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        if (!ex.getRequestMethod().equals("POST")) {
            respond(ex, 405, "{\"error\":\"method not allowed\"}");
            return;
        }
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonNode request;
        try {
            request = JSON.readTree(body);
        } catch (Exception e) {
            respond(ex, 200, error(null, CODE_PARSE, "parse error"));
            return;
        }
        JsonNode id = request.get("id");
        String method = request.path("method").asText("");
        switch (method) {
            case "chat" -> {
                if (!busy.compareAndSet(false, true)) {
                    respond(ex, 200, error(id, CODE_BUSY, "chat is busy"));
                    return;
                }
                try {
                    String message = request.path("params").path("message").asText("");
                    ArrayNode events = JSON.createArrayNode();
                    chat.setRecall(Memory.recallMemory(message));
                    chat.streamReply(message, event -> {
                        if (event instanceof StreamEvent.TextDelta text) {
                            events.addObject().put("type", "text").put("data", text.text());
                        } else if (event instanceof StreamEvent.TurnDone) {
                            events.addObject().put("type", "done");
                        }
                    });
                    ObjectNode result = JSON.createObjectNode();
                    result.set("events", events);
                    respond(ex, 200, ok(id, result));
                } catch (RuntimeException e) {
                    respond(ex, 200, error(id, -32001, e.getMessage()));
                } finally {
                    busy.set(false);
                }
            }
            case "status" -> {
                ObjectNode result = JSON.createObjectNode();
                result.put("model", model);
                result.put("busy", busy.get());
                respond(ex, 200, ok(id, result));
            }
            default -> respond(ex, 200, error(id, CODE_METHOD, "unknown method: " + method));
        }
    }

    private String ok(JsonNode id, ObjectNode result) {
        ObjectNode envelope = JSON.createObjectNode();
        envelope.put("jsonrpc", "2.0");
        envelope.set("id", id == null ? JSON.createObjectNode().put("null", true) : id);
        envelope.set("result", result);
        return envelope.toString();
    }

    private String error(JsonNode id, int code, String message) {
        ObjectNode envelope = JSON.createObjectNode();
        envelope.put("jsonrpc", "2.0");
        envelope.set("id", id == null ? JSON.createObjectNode().put("null", true) : id);
        ObjectNode error = envelope.putObject("error");
        error.put("code", code);
        error.put("message", message == null ? "error" : message);
        return envelope.toString();
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}

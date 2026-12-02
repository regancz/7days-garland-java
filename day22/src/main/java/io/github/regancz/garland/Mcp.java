package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * MCP 接入（Day 15）：.garland/mcp.json 声明 server，启动时 spawn 子进程，
 * 在 stdio 上按行收发 JSON-RPC：initialize 握手 → tools/list 拉工具 →
 * 以 mcp_&lt;服务&gt;_&lt;工具&gt; 注册进工具表；调用转发 tools/call，默认 ask 确认。
 */
public final class Mcp {

    /** MCP 协议版本：握手时报出我们支持的版本，实际以 server 回应的版本继续。 */
    static final String PROTOCOL_VERSION = "2025-06-18";
    /** 单个请求的等待上限：外部进程不回应时按失败处理，不让 Agent 一直挂着。 */
    static final long REQUEST_TIMEOUT_MS = 10_000;

    private static final ObjectMapper JSON = new ObjectMapper();

    /** .garland/mcp.json 里一个 server 的启动配置：stdio 模式下就是一个本地子进程。 */
    public record McpServerConfig(String command, List<String> args, Map<String, String> env) {}

    /** 一个 server 的接入状态，供 /mcp 展示。 */
    public record McpStatus(String server, List<String> tools, String error) {}

    private static final List<McpClient> clients = new ArrayList<>();
    private static List<McpStatus> statuses = new ArrayList<>();

    private Mcp() {}

    public static List<McpStatus> mcpStatuses() {
        return statuses;
    }

    /**
     * 读取 .garland/mcp.json（mcpServers: { 名字: { command, args?, env? } }），
     * 逐个启动 server 并注册它们的工具。文件不存在 = 没有 MCP server；
     * 某个 server 失败只记录状态，不影响其他 server 与 Agent 本体。
     */
    public static void connectMcpServers() {
        connectMcpServers(Path.of(".garland/mcp.json"));
    }

    public static void connectMcpServers(Path file) {
        statuses = new ArrayList<>();
        clients.clear();
        if (!Files.exists(file)) {
            return;
        }
        try {
            JsonNode config = JSON.readTree(file.toFile());
            JsonNode servers = config.path("mcpServers");
            var fields = servers.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String name = entry.getKey();
                McpServerConfig cfg = JSON.treeToValue(entry.getValue(), McpServerConfig.class);
                McpClient client = new McpClient(name, cfg);
                try {
                    List<JsonNode> tools = client.start();
                    List<String> registered = new ArrayList<>();
                    for (JsonNode info : tools) {
                        Tool tool = asRegistryTool(name, client, info);
                        Permissions.ensureToolPolicy(tool.name(), Permissions.Policy.ask);
                        Tools.registerTool(tool);
                        registered.add(tool.name());
                    }
                    clients.add(client);
                    statuses.add(new McpStatus(name, registered, null));
                } catch (Exception e) {
                    client.stop();
                    statuses.add(new McpStatus(name, List.of(), e.getMessage()));
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("读取 mcp.json 失败：" + e.getMessage(), e);
        }
    }

    /** 退出前关掉所有 server 子进程，不留孤儿进程。 */
    public static void stopMcpServers() {
        for (McpClient client : clients) {
            client.stop();
        }
        clients.clear();
    }

    /** 把 server 上的一个工具包装成注册表 Tool：name 加 mcp 前缀，run 就是一次 JSON-RPC 调用。 */
    private static Tool asRegistryTool(String server, McpClient client, JsonNode info) {
        String rawName = info.path("name").asText("");
        String name = ("mcp_" + server + "_" + rawName).replaceAll("[^a-zA-Z0-9_-]", "_");
        String description = "[MCP:" + server + "] " + (info.path("description").asText("").isEmpty()
                ? rawName : info.path("description").asText(""));
        JsonNode schema = info.path("inputSchema");
        JsonNode schemaOrDefault = schema.isObject() ? schema : Tools.emptyObjectSchema();
        return new McpTool(name, description, schemaOrDefault, server, client, rawName);
    }

    private static final class McpTool implements Tool {
        private final String name;
        private final String description;
        private final JsonNode schema;
        private final String server;
        private final McpClient client;
        private final String remoteName;

        McpTool(String name, String description, JsonNode schema, String server, McpClient client, String remoteName) {
            this.name = name;
            this.description = description;
            this.schema = schema;
            this.server = server;
            this.client = client;
            this.remoteName = remoteName;
        }

        public String name() { return name; }
        public String description() { return description; }
        public JsonNode parametersSchema() { return schema; }

        public String run(Map<String, Object> args) throws Exception {
            if (!Permissions.authorize(name,
                    "即将调用 MCP 工具：" + name + "（来自 server " + server + "）\n确认执行？")) {
                return "已取消调用";
            }
            return client.callTool(remoteName, args);
        }
    }

    /** 与一个 MCP server 的连接：子进程 + 按行收包的 JSON-RPC 客户端。 */
    static final class McpClient {
        private final String name;
        private final McpServerConfig cfg;
        private Process process;
        private PrintWriter stdin;
        private int nextId = 1;
        private final Map<Integer, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
        private StringBuilder buffer = new StringBuilder();
        /** server 无法启动或已退出后的失败说明；此后所有新请求直接失败，不再干等超时。 */
        private volatile String dead;

        McpClient(String name, McpServerConfig cfg) {
            this.name = name;
            this.cfg = cfg;
        }

        /** 启动子进程并完成 initialize 握手，返回 server 声明的工具清单。 */
        List<JsonNode> start() throws Exception {
            List<String> command = new ArrayList<>();
            command.add(cfg.command());
            if (cfg.args() != null) {
                command.addAll(cfg.args());
            }
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.environment().putAll(cfg.env() == null ? Map.of() : cfg.env());
            process = builder.start();
            stdin = new PrintWriter(process.getOutputStream(), true, StandardCharsets.UTF_8);

            Thread reader = new Thread(this::readLoop, "mcp-reader-" + name);
            reader.setDaemon(true);
            reader.start();
            Thread reaper = new Thread(() -> {
                try {
                    int code = process.waitFor();
                    markDead("server 进程已退出（code " + code + "）");
                } catch (InterruptedException ignore) {
                    // 停机时被打断属正常
                }
            }, "mcp-reaper-" + name);
            reaper.setDaemon(true);
            reaper.start();

            ObjectNode initParams = JSON.createObjectNode();
            initParams.put("protocolVersion", PROTOCOL_VERSION);
            initParams.set("capabilities", JSON.createObjectNode());
            initParams.set("clientInfo", JSON.createObjectNode().put("name", "garland").put("version", "0.1.0"));
            request("initialize", initParams);
            notify("notifications/initialized");
            JsonNode list = request("tools/list", JSON.createObjectNode());
            List<JsonNode> tools = new ArrayList<>();
            for (JsonNode tool : list.path("tools")) {
                tools.add(tool);
            }
            return tools;
        }

        /** 调用 server 上的工具，把返回内容里的 text 片段拼成一段文本。 */
        String callTool(String tool, Map<String, Object> args) throws Exception {
            ObjectNode params = JSON.createObjectNode();
            params.put("name", tool);
            params.set("arguments", JSON.valueToTree(args));
            JsonNode result = request("tools/call", params);
            StringBuilder text = new StringBuilder();
            for (JsonNode item : result.path("content")) {
                if ("text".equals(item.path("type").asText())) {
                    if (text.length() > 0) {
                        text.append('\n');
                    }
                    text.append(item.path("text").asText());
                }
            }
            if (result.path("isError").asBoolean(false)) {
                throw new IllegalStateException(text.length() == 0 ? "MCP 工具返回错误" : text.toString());
            }
            return text.length() == 0 ? "(无内容)" : text.toString();
        }

        void stop() {
            if (process != null) {
                process.destroy();
            }
        }

        /** stdout 按行切包：stdio 传输约定一行一个 JSON。 */
        private void readLoop() {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    accept(line.trim());
                }
            } catch (Exception e) {
                // 读循环结束即结束；失败由 markDead / 超时兜底
            }
            try (BufferedReader err = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = err.readLine()) != null) {
                    System.err.println("[mcp:" + name + "] " + line);
                }
            } catch (Exception ignore) {
                // stderr 尽力转发
            }
        }

        private void accept(String line) {
            if (line.isEmpty()) {
                return;
            }
            JsonNode msg;
            try {
                msg = JSON.readTree(line);
            } catch (Exception e) {
                return; // 不是合法 JSON 的行直接忽略
            }
            int id = msg.path("id").asInt(-1);
            CompletableFuture<JsonNode> future = pending.remove(id);
            if (future == null) {
                return; // 配不上请求的是 server 发的通知，demo 不处理
            }
            if (msg.has("error")) {
                future.completeExceptionally(new IllegalStateException(msg.path("error").path("message").asText("MCP 错误")));
            } else {
                future.complete(msg.path("result"));
            }
        }

        /** 发出请求并等待同 id 的回应；超时按失败处理。 */
        private JsonNode request(String method, JsonNode params) throws Exception {
            if (dead != null) {
                throw new IllegalStateException(dead);
            }
            int id = nextId++;
            CompletableFuture<JsonNode> future = new CompletableFuture<>();
            pending.put(id, future);
            ObjectNode message = JSON.createObjectNode();
            message.put("jsonrpc", "2.0");
            message.put("id", id);
            message.put("method", method);
            message.set("params", params);
            stdin.println(message.toString());
            try {
                return future.get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                pending.remove(id);
                throw new IllegalStateException("请求 " + method + " 超时（" + REQUEST_TIMEOUT_MS / 1000 + "s 无回应）");
            } catch (Exception e) {
                pending.remove(id);
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                throw new IllegalStateException(cause.getMessage());
            }
        }

        /** 通知没有 id，也不等待回应。 */
        private void notify(String method) {
            ObjectNode message = JSON.createObjectNode();
            message.put("jsonrpc", "2.0");
            message.put("method", method);
            stdin.println(message.toString());
        }

        /** server 启动失败或崩溃时，记下原因并拒绝所有挂起的请求。 */
        private void markDead(String reason) {
            dead = reason;
            for (CompletableFuture<JsonNode> future : pending.values()) {
                future.completeExceptionally(new IllegalStateException(reason));
            }
            pending.clear();
        }
    }
}

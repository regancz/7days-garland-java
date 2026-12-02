package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 最简 MCP server（demo）：stdin/stdout 上讲 JSON-RPC，一行一个消息，
 * 对外提供两个演示工具。对位原作 demo-server.mjs。
 * 启动：java -cp <classpath> io.github.regancz.garland.DemoServer
 */
public final class DemoServer {

    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        PrintWriter out = new PrintWriter(System.out, true, StandardCharsets.UTF_8);
        String line;
        while ((line = in.readLine()) != null) {
            JsonNode msg;
            try {
                msg = JSON.readTree(line);
            } catch (Exception e) {
                continue;
            }
            if (!msg.has("id")) {
                continue; // 通知（如 initialized）：不需要回应
            }
            JsonNode result = handle(msg.path("method").asText(""), msg.path("params"));
            if (result != null) {
                ObjectNode reply = JSON.createObjectNode();
                reply.put("jsonrpc", "2.0");
                reply.set("id", msg.get("id"));
                reply.set("result", result);
                out.println(JSON.writeValueAsString(reply));
            }
        }
    }

    private static JsonNode handle(String method, JsonNode params) {
        return switch (method) {
            case "initialize" -> {
                ObjectNode result = JSON.createObjectNode();
                result.put("protocolVersion", params.path("protocolVersion").asText(Mcp.PROTOCOL_VERSION));
                result.set("capabilities", JSON.createObjectNode());
                result.set("serverInfo", JSON.createObjectNode().put("name", "garland-demo").put("version", "1.0.0"));
                yield result;
            }
            case "tools/list" -> {
                ObjectNode result = JSON.createObjectNode();
                ArrayNode tools = result.putArray("tools");
                tools.add(toolInfo("word_count", "统计一段文字的字符数与词数（词数按空白切分计算）。",
                        schemaWithText()));
                tools.add(toolInfo("dice", "掷一个六面骰子，返回随机点数。", emptySchema()));
                yield result;
            }
            case "tools/call" -> {
                ObjectNode result = JSON.createObjectNode();
                ArrayNode content = result.putArray("content");
                String name = params.path("name").asText("");
                String text = switch (name) {
                    case "word_count" -> {
                        String t = params.path("arguments").path("text").asText("");
                        int words = t.trim().isEmpty() ? 0 : t.trim().split("\\s+").length;
                        yield "字符数 " + t.length() + "，词数 " + words;
                    }
                    case "dice" -> "点数：" + (1 + (int) (Math.random() * 6));
                    default -> {
                        result.put("isError", true);
                        yield "未知工具：" + name;
                    }
                };
                content.addObject().put("type", "text").put("text", text);
                yield result;
            }
            default -> null;
        };
    }

    private static ObjectNode toolInfo(String name, String description, ObjectNode schema) {
        ObjectNode tool = JSON.createObjectNode();
        tool.put("name", name);
        tool.put("description", description);
        tool.set("inputSchema", schema);
        return tool;
    }

    private static ObjectNode schemaWithText() {
        ObjectNode schema = emptySchema();
        schema.putObject("properties").putObject("text").put("type", "string").put("description", "要统计的文字");
        schema.putArray("required").add("text");
        return schema;
    }

    private static ObjectNode emptySchema() {
        ObjectNode schema = JSON.createObjectNode();
        schema.put("type", "object");
        return schema;
    }

    private DemoServer() {}
}

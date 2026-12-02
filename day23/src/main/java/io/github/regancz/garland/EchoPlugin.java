package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;

/** echo 插件：回显命令 + 工具注册演示（对位原作 plugins/echo/plugin.ts）。 */
public final class EchoPlugin implements Plugin {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public String name() {
        return "echo";
    }

    @Override
    public String description() {
        return "回显与工具注册演示";
    }

    @Override
    public List<Command> commands() {
        return List.of(new Command("echo", "回显文本（/echo <内容>）",
                args -> "回声：" + (args == null || args.isEmpty() ? "（空）" : args)));
    }

    @Override
    public void onStart(PluginContext ctx) {
        ctx.registerTool(new EchoRepeatTool());
    }

    /** 重复输入文本，用于测试工具调用。 */
    private static final class EchoRepeatTool implements Tool {
        public String name() { return "echo_repeat"; }
        public String description() { return "重复输入文本，用于测试工具调用"; }
        public JsonNode parametersSchema() {
            ObjectNode text = JSON.createObjectNode();
            text.put("type", "string");
            ObjectNode props = JSON.createObjectNode();
            props.set("text", text);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("text");
            return schema;
        }
        public String run(Map<String, Object> args) {
            return "重复：" + args.getOrDefault("text", "");
        }
    }
}

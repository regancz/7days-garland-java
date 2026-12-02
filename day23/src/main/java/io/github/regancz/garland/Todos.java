package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * TODO 规划与子任务委派（Day 9）：todo_write 维护任务清单，
 * delegate_task 把边界清楚的子任务交给隔离上下文的子 Agent 串行执行。
 * 状态变化经监听器立即同步到 TUI 面板。
 */
public final class Todos {

    /** 一条 TODO：内容 + 状态（pending / in_progress / completed）。 */
    public record TodoItem(String content, String status) {}

    private static final ObjectMapper JSON = new ObjectMapper();

    private static List<TodoItem> items = new ArrayList<>();
    private static Function<String, String> delegate = task -> "子 Agent 未返回结果";
    private static Runnable onChange = () -> {};

    private Todos() {}

    /** 注册规划与委派工具（含子 Agent 接线与状态变化回调）。 */
    public static void setupPlanning(Function<String, String> delegateFn, Runnable changed) {
        delegate = delegateFn;
        onChange = changed;
        Tools.registerTool(Tools.gated(new TodoWriteTool()));
        Tools.registerTool(Tools.gated(new DelegateTaskTool()));
    }

    public static List<TodoItem> listTodos() {
        return items;
    }

    /** 面板 / 命令里的任务清单行。 */
    public static List<String> formatTodos() {
        List<String> lines = new ArrayList<>();
        for (TodoItem todo : items) {
            String mark = switch (todo.status()) {
                case "in_progress" -> "[>]";
                case "completed" -> "[x]";
                default -> "[ ]";
            };
            lines.add(mark + " " + todo.content());
        }
        return lines;
    }

    /** 写入完整 TODO 列表：开始标 in_progress、完成标 completed，同一时间只留一个进行中。 */
    private static final class TodoWriteTool implements Tool {
        public String name() { return "todo_write"; }
        public String description() {
            return "写入完整 TODO 列表，用于规划和更新任务进度。开始一项时标为 in_progress，完成后标为 completed；同一时间只保留一个 in_progress。";
        }
        public JsonNode parametersSchema() {
            ObjectNode item = JSON.createObjectNode();
            item.put("type", "object");
            ObjectNode itemProps = JSON.createObjectNode();
            ObjectNode content = JSON.createObjectNode();
            content.put("type", "string");
            content.put("description", "简短、可执行的任务描述");
            itemProps.set("content", content);
            ObjectNode status = JSON.createObjectNode();
            status.put("type", "string");
            status.putArray("enum").add("pending").add("in_progress").add("completed");
            itemProps.set("status", status);
            item.set("properties", itemProps);
            item.putArray("required").add("content").add("status");
            item.put("additionalProperties", false);
            ObjectNode props = JSON.createObjectNode();
            ObjectNode todos = JSON.createObjectNode();
            todos.put("type", "array");
            todos.set("items", item);
            props.set("todos", todos);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("todos");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) {
            Object raw = args.get("todos");
            if (!(raw instanceof List<?> list)) {
                return "TODO 格式无效";
            }
            List<TodoItem> next = new ArrayList<>();
            int inProgress = 0;
            for (Object entry : list) {
                if (!(entry instanceof Map<?, ?> map)) {
                    return "TODO 格式无效";
                }
                Object content = map.get("content");
                Object status = map.get("status");
                if (!(content instanceof String text) || text.isBlank() || !(status instanceof String state)
                        || (!state.equals("pending") && !state.equals("in_progress") && !state.equals("completed"))) {
                    return "TODO 格式无效";
                }
                if (state.equals("in_progress")) {
                    inProgress++;
                }
                next.add(new TodoItem(text.trim(), state));
            }
            if (inProgress > 1) {
                return "同一时间只能有一个进行中的 TODO";
            }
            items = next;
            onChange.run();
            return "已更新 " + items.size() + " 项 TODO";
        }
    }

    /** 子任务委派：一次性子 Agent（独立上下文），多个子任务由模型逐个串行调用。 */
    private static final class DelegateTaskTool implements Tool {
        public String name() { return "delegate_task"; }
        public String description() {
            return "把一个边界清楚的子任务交给隔离上下文的子 Agent，等待它完成后返回结果。适合分析、设计和审查；多个子任务应逐个调用。";
        }
        public JsonNode parametersSchema() {
            ObjectNode task = JSON.createObjectNode();
            task.put("type", "string");
            task.put("description", "完整、自包含的子任务说明");
            ObjectNode props = JSON.createObjectNode();
            props.set("task", task);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("task");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) {
            Object task = args.get("task");
            String text = task == null ? "" : String.valueOf(task).trim();
            return text.isEmpty() ? "缺少参数 task" : delegate.apply(text);
        }
    }
}

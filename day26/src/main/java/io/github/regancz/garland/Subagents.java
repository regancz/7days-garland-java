package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 并行子代理（Day 21）：delegate_parallel 把互不依赖的子任务一次性铺开——
 * 固定线程池并行执行，结果按输入顺序汇总；单个任务失败只标注不拖垮整批。
 */
public final class Subagents {

    private static final ObjectMapper JSON = new ObjectMapper();
    /** 并行度：够用就好，子 Agent 是模型调用，不是本地算力。 */
    static final int PARALLELISM = 4;

    private Subagents() {}

    /** 注册并行委派工具。 */
    public static void setup(Chat chat, Runnable changed) {
        Tools.registerTool(Tools.gated(new DelegateParallelTool(chat)));
    }

    private static final class DelegateParallelTool implements Tool {
        private final Chat chat;

        DelegateParallelTool(Chat chat) {
            this.chat = chat;
        }

        public String name() { return "delegate_parallel"; }
        public String description() {
            return "把多个边界清楚的子任务并行交给隔离上下文的子 Agent，按顺序返回结果列表。"
                    + "适合互不依赖的分析、设计或审查任务；有依赖的任务仍用 delegate_task 串行。";
        }
        public JsonNode parametersSchema() {
            ObjectNode task = JSON.createObjectNode();
            task.put("type", "string");
            task.put("description", "完整、自包含的子任务说明");
            ObjectNode tasks = JSON.createObjectNode();
            tasks.put("type", "array");
            tasks.set("items", task);
            ObjectNode props = JSON.createObjectNode();
            props.set("tasks", tasks);
            ObjectNode schema = JSON.createObjectNode();
            schema.put("type", "object");
            schema.set("properties", props);
            schema.putArray("required").add("tasks");
            schema.put("additionalProperties", false);
            return schema;
        }

        public String run(Map<String, Object> args) throws Exception {
            Object raw = args.get("tasks");
            if (!(raw instanceof List<?> tasks) || tasks.isEmpty()) {
                return "缺少参数 tasks";
            }
            List<String> inputs = new ArrayList<>();
            for (Object task : tasks) {
                inputs.add(String.valueOf(task));
            }
            ExecutorService pool = Executors.newFixedThreadPool(Math.min(PARALLELISM, inputs.size()));
            try {
                List<Future<String>> futures = new ArrayList<>();
                for (String input : inputs) {
                    futures.add(pool.submit(() -> chat.delegate(input)));
                }
                StringBuilder text = new StringBuilder(inputs.size() + " 个子任务结果：");
                for (int i = 0; i < futures.size(); i++) {
                    String result;
                    try {
                        result = Tools.truncate(futures.get(i).get().trim());
                    } catch (Exception e) {
                        Throwable cause = e.getCause() != null ? e.getCause() : e;
                        result = "[任务失败：" + cause.getMessage() + "]";
                    }
                    text.append('\n').append(i + 1).append(". ").append(result);
                }
                return text.toString();
            } finally {
                pool.shutdownNow();
            }
        }
    }
}

package io.github.regancz.garland;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 对话会话：持有上下文记忆（history），经 Provider 流式请求。
 * Day 2 起具备工具调用能力：模型要求 → 执行工具 → 结果回传 → 继续，
 * 直到模型给出最终回答。
 */
public class Chat {

    /** 工具调用循环的最多轮数，防止模型陷入「调用工具 → 再调用」的死循环。 */
    static final int MAX_TOOL_TURNS = 5;

    private final ChatProvider provider;
    private final List<Message> history = new ArrayList<>();

    public Chat(ChatProvider provider) {
        this.provider = provider;
    }

    /**
     * 携带 history 发送用户输入，事件经 out 转发；结束后把完整回答写入 history。
     * 进度行（[调用工具 …]）仅作展示、不入 history。
     * 出错就回滚到调用前的状态，保持 history 只有「有来有回」的对话。
     */
    public void streamReply(String userInput, Consumer<StreamEvent> out) {
        int mark = history.size();
        history.add(new Message.UserMsg(userInput));
        try {
            for (int turn = 0; turn < MAX_TOOL_TURNS; turn++) {
                StringBuilder answer = new StringBuilder();
                // 流式边攒内容边聚拢工具调用（delta 按 index 碎片下发）
                Map<Integer, Agg> aggs = new LinkedHashMap<>();
                Iterator<StreamEvent> events = provider.stream(history, Tools.toProviderTools());
                while (events.hasNext()) {
                    StreamEvent event = events.next();
                    if (event instanceof StreamEvent.TurnDone) {
                        out.accept(event); // 回合结束事件照常转发（Day 2 重写时曾弄丢）
                    } else if (event instanceof StreamEvent.TextDelta text) {
                        answer.append(text.text());
                        out.accept(event);
                    } else if (event instanceof StreamEvent.ToolCallDelta delta) {
                        Agg agg = aggs.computeIfAbsent(delta.index(), i -> new Agg());
                        if (delta.id() != null) {
                            agg.id = delta.id();
                        }
                        if (delta.name() != null) {
                            agg.name.append(delta.name());
                        }
                        if (delta.argsFragment() != null) {
                            agg.args.append(delta.argsFragment());
                        }
                    }
                }

                List<ToolCall> toolCalls = new ArrayList<>();
                aggs.forEach((index, agg) -> {
                    if (!agg.name.isEmpty()) {
                        // 个别模型不返回 id，补一个稳定值
                        String id = (agg.id == null || agg.id.isEmpty()) ? "call_" + index : agg.id;
                        toolCalls.add(new ToolCall(id, agg.name.toString(), agg.args.toString()));
                    }
                });

                if (!toolCalls.isEmpty() && toolCalls.stream().allMatch(c -> !c.name().isEmpty())) {
                    // 模型要动手：先把这条 assistant 消息（含 tool_calls）记入 history
                    history.add(new Message.AssistantMsg(answer.toString(), toolCalls));
                    // 逐个执行并把结果回传，然后进入下一轮
                    for (ToolCall call : toolCalls) {
                        String result = Tools.execTool(call.name(), call.argumentsJson());
                        out.accept(new StreamEvent.TextDelta("\n[调用工具 " + call.name() + " → " + result + "]\n"));
                        history.add(new Message.ToolResultMsg(call.id(), call.name(), result));
                    }
                    continue;
                }

                // 没有工具调用，就是最终回答
                history.add(new Message.AssistantMsg(answer.toString(), List.of()));
                return;
            }
            // 轮次用尽仍未停下：兜底收尾，保持 history 有来有回
            out.accept(new StreamEvent.TextDelta("\n[工具调用轮次过多，已停止]"));
            history.add(new Message.AssistantMsg("[工具调用轮次过多，已停止]", List.of()));
        } catch (RuntimeException e) {
            while (history.size() > mark) {
                history.remove(history.size() - 1);
            }
            throw e;
        }
    }

    /** 清空上下文记忆。 */
    public void reset() {
        history.clear();
    }

    /** 一个工具调用的碎片聚合容器。 */
    private static final class Agg {
        String id;
        final StringBuilder name = new StringBuilder();
        final StringBuilder args = new StringBuilder();
    }
}

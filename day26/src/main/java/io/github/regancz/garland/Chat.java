package io.github.regancz.garland;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 对话会话：持有上下文记忆（history），经 Provider 流式请求。
 * Day 2 起具备工具调用能力：模型要求 → 执行工具 → 结果回传 → 继续。
 * Day 5 起具备历史压缩：history 超长时先让模型摘要旧消息，腾出上下文。
 */
public class Chat {

    /** 工具调用循环的最多轮数（Day 9 起任务变长，放大到 30）。 */
    static final int MAX_TOOL_TURNS = 30;

    /** 主 Agent 的系统提示：多步任务先列 TODO、逐项执行；子任务串行委派；长期记忆择要写读。 */
    static final String AGENT_SYSTEM = """
            你是一个本地编码 Agent。遇到需要多个步骤的任务时，先调用 todo_write 制定简短计划，再逐项执行并更新状态；用户明确要求 TODO 或任务清单时，必须先调用 todo_write。简单任务直接完成，不要为了形式创建 TODO。可把边界清楚的分析、设计或审查任务交给 delegate_task 串行委派，互不依赖的多个子任务可用 delegate_parallel 并行委派。改动落地后调用 verify 跑构建或测试自验，通过再收工；失败就继续修。用户偏好、项目事实或重要决定值得跨会话保留时，调用 memory_write；需要回忆这些信息时调用 memory_search，不要假设记忆内容。不要记录临时任务进度或可随时从文件读到的内容。""";

    /** 子 Agent 的系统提示：只完成给定子任务，结果直接回主 Agent。 */
    static final String SUB_AGENT_SYSTEM = "你是子 Agent。只完成给定子任务，返回简洁、可直接交给主 Agent 使用的结果；不要寒暄。";

    /** 触发历史压缩的字符阈值：history 序列化总长超过即把旧消息压成摘要。可用 GARLAND_MAX_HISTORY 调小以便观察触发过程。 */
    static final long MAX_HISTORY_CHARS = parseMaxHistory();
    /** 压缩时保留最近几条完整消息，只摘要更早的——刚发生的对话需要原样细节，久远的才值得变薄。 */
    static final int KEEP_RECENT = 6;

    /** 历史压缩的指令：把旧对话压成要点，浓缩关键事实、决定与未完成事项。 */
    static final String COMPRESS_SYSTEM = """
            你是对话压缩器。把用户贴出的历史对话压缩成简洁的中文要点，尽量保留以下信息：
            - 用户的目标、需求、做过的决定与偏好；
            - 出现过的文件路径、shell 命令、工具调用与关键结论；
            - 尚未完成、仍在推进中的事项。
            只输出压缩后的要点，不要解释、不要寒暄、不要保留逐字对话。""";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ChatProvider provider;
    /** 项目指令（AGENTS.md）：Day 10 起每次请求注入 system prompt。 */
    private final String instructions;
    /** 技能指令（Day 11）：/use 挂上、/unuse 清空。 */
    private String skillInstructions = "";
    /** 每轮用户输入触发的自动唤起记忆（Day 13），拼进本轮 system prompt。 */
    private String recalled = "";
    /** 规划模式纪律（Day 20）：/plan 挂上、退出清空。 */
    private String planInstructions = "";
    private final List<Message> history = new ArrayList<>();
    /** Day 7：每次请求拿到用量就回调出去，供 TUI 面板累计显示。 */
    private Consumer<StreamEvent.UsageUpdate> onUsage;

    public Chat(ChatProvider provider, String instructions) {
        this.provider = provider;
        this.instructions = instructions == null ? "" : instructions;
    }

    /** 注册用量回调（含压缩问答在内，每次请求的 usage 都会送达）。 */
    public void setUsageListener(Consumer<StreamEvent.UsageUpdate> listener) {
        this.onUsage = listener;
    }

    /** usage 事件统一出口：只给监听者，不入 history、不参与工具聚合。 */
    private void reportUsage(StreamEvent.UsageUpdate usage) {
        if (onUsage != null) {
            onUsage.accept(usage);
        }
    }

    /** history 的粗略体积：按消息序列化后的字符数估算，超出 MAX_HISTORY_CHARS 即需压缩。 */
    private long historySize() {
        long size = 0;
        for (Message message : history) {
            try {
                size += JSON.writeValueAsString(message).length();
            } catch (Exception e) {
                throw new RuntimeException("序列化 history 失败：" + e.getMessage(), e);
            }
        }
        return size;
    }

    /**
     * 历史压缩：把除最近 KEEP_RECENT 条以外的旧消息交给模型摘要，
     * 用一条 system 摘要消息替换它们，让上下文变薄。
     * 返回被合并掉的旧消息条数；模型没产出摘要时返回 0，本次不做替换。
     */
    private int compactOldMessages() throws Exception {
        int split = history.size() - KEEP_RECENT;
        if (split <= 0) {
            return 0; // 历史还不够长，无旧消息可压
        }
        List<Message> old = List.copyOf(history.subList(0, split));
        List<Message> recent = List.copyOf(history.subList(split, history.size()));
        // 复用 Provider SPI 做一次普通问答（不用工具），拿到的文本就是摘要
        StringBuilder summary = new StringBuilder();
        Iterator<StreamEvent> events = provider.stream(List.of(
                new Message.SystemMsg(COMPRESS_SYSTEM),
                new Message.UserMsg(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(old))),
                List.of(), ChatProvider.Purpose.SUMMARIZE);
        while (events.hasNext()) {
            StreamEvent event = events.next();
            if (event instanceof StreamEvent.TextDelta text) {
                summary.append(text.text());
            } else if (event instanceof StreamEvent.UsageUpdate usage) {
                reportUsage(usage);
            }
        }
        String text = summary.toString().trim();
        if (text.isEmpty()) {
            return 0;
        }
        List<Message> compacted = new ArrayList<>();
        compacted.add(new Message.SystemMsg("【此前对话摘要】\n" + text));
        compacted.addAll(recent);
        history.clear();
        history.addAll(compacted);
        return old.size();
    }

    /**
     * 主动压缩：随时把旧消息摘成一条摘要，不等历史超阈值（/compact 命令调用）。
     * 返回给用户看的提示文案；压缩失败不抛错，返回失败说明。
     */
    public String compact() {
        if (history.size() <= KEEP_RECENT) {
            return "历史压缩：没有可压缩的旧消息";
        }
        try {
            int dropped = compactOldMessages();
            return dropped > 0
                    ? "历史压缩：" + dropped + " 条旧消息合并为 1 条摘要"
                    : "历史压缩：模型未产出摘要，保留原历史";
        } catch (Exception e) {
            return "历史压缩失败：保留原历史";
        }
    }

    /**
     * 携带 history 发送用户输入，事件经 out 转发；结束后把完整回答写入 history。
     * 进度行（[调用工具 …]、[历史压缩：…]）仅作展示、不入 history。
     * 出错就回滚到调用前的状态，保持 history 只有「有来有回」的对话。
     */
    public void streamReply(String userInput, Consumer<StreamEvent> out) {
        history.add(new Message.UserMsg(userInput));
        // 历史超长时先把旧消息压成摘要，腾出上下文给本轮；压缩失败也不打断对话
        if (historySize() > MAX_HISTORY_CHARS) {
            try {
                int dropped = compactOldMessages();
                out.accept(new StreamEvent.TextDelta(dropped > 0
                        ? "\n[历史压缩：" + dropped + " 条旧消息合并为 1 条摘要]\n"
                        : "\n[历史压缩：模型未产出摘要，保留原历史]\n"));
            } catch (Exception e) {
                out.accept(new StreamEvent.TextDelta("\n[历史压缩失败：保留原历史]\n"));
            }
        }
        // 压缩可能改写过历史：user 消息此刻必在末尾。出错就摘掉它与本轮的半截往返，
        // 保住「history 只有有来有回」的契约（摘要保留，同原作 pop 语义）。
        int userIndex = history.size() - 1;
        try {
            for (int turn = 0; turn < MAX_TOOL_TURNS; turn++) {
                StringBuilder answer = new StringBuilder();
                // 流式边攒内容边聚拢工具调用（delta 按 index 碎片下发）
                Map<Integer, Agg> aggs = new LinkedHashMap<>();
                Iterator<StreamEvent> events = provider.stream(request(), Tools.toProviderTools(), ChatProvider.Purpose.MAIN);
                while (events.hasNext()) {
                    StreamEvent event = events.next();
                    if (event instanceof StreamEvent.TurnDone) {
                        out.accept(event); // 回合结束事件照常转发（Day 2 重写时曾弄丢）
                    } else if (event instanceof StreamEvent.TextDelta text) {
                        answer.append(text.text());
                        out.accept(event);
                    } else if (event instanceof StreamEvent.UsageUpdate usage) {
                        reportUsage(usage);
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
            history.subList(userIndex, history.size()).clear();
            throw e;
        }
    }

    /** 清空上下文记忆。 */
    public void reset() {
        history.clear();
    }

    /** 导出 history（Day 6：供会话管理器保存 / 切换）。 */
    public List<Message> exportHistory() {
        return new ArrayList<>(history);
    }

    /** 子 Agent：独立上下文一次问答完成聚焦子任务，结果回主流程（串行 pipeline）。 */
    public String delegate(String task) {
        StringBuilder answer = new StringBuilder();
        Iterator<StreamEvent> events = provider.stream(List.of(
                new Message.SystemMsg(SUB_AGENT_SYSTEM),
                new Message.UserMsg(task)), List.of(), ChatProvider.Purpose.SUBAGENT);
        while (events.hasNext()) {
            StreamEvent event = events.next();
            if (event instanceof StreamEvent.TextDelta text) {
                answer.append(text.text());
            } else if (event instanceof StreamEvent.UsageUpdate usage) {
                reportUsage(usage);
            }
        }
        String text = answer.toString().trim();
        return text.isEmpty() ? "子 Agent 未返回结果" : text;
    }

    /** 挂上当前技能的指令，拼接进每次请求的 system prompt；传空串表示无技能。 */
    public void setSkillInstructions(String text) {
        this.skillInstructions = text == null ? "" : text;
    }

    /** 挂上规划模式纪律；空串表示不在规划模式。 */
    public void setPlanInstructions(String text) {
        this.planInstructions = text == null ? "" : text;
    }

    /** 挂上本轮自动唤起的记忆文本；主程序在每次用户提问前调用，空串表示无唤起。 */
    public void setRecall(String text) {
        this.recalled = text == null ? "" : text;
    }

    /** 组装 system prompt：任务基石 + 项目指令 + 技能指令 + 自动唤起记忆。 */
    private String systemPrompt() {
        String skill = skillInstructions.trim();
        String recall = recalled.trim();
        String plan = planInstructions.trim();
        return AGENT_SYSTEM + "\n\n项目指令（AGENTS.md）：\n" + (instructions.isEmpty() ? "暂无" : instructions)
                + (skill.isEmpty() ? "" : "\n\n技能指令：\n" + skill)
                + (recall.isEmpty() ? "" : "\n\n自动唤起长期记忆（仅供本轮参考，可能有噪声，涉及重要事实请与用户确认）：\n" + recall)
                + (plan.isEmpty() ? "" : "\n\n" + plan);
    }

    /** 请求消息：system prompt 每次前置（不入 history），再带全量历史。 */
    private List<Message> request() {
        List<Message> messages = new ArrayList<>();
        messages.add(new Message.SystemMsg(systemPrompt()));
        messages.addAll(history);
        return messages;
    }

    /** 灌入 history（Day 6：切换或恢复会话后接管对话）。 */
    public void importHistory(List<Message> messages) {
        history.clear();
        history.addAll(messages);
    }

    private static long parseMaxHistory() {
        String value = System.getenv("GARLAND_MAX_HISTORY");
        if (value == null || value.isBlank()) {
            return 4000;
        }
        return Long.parseLong(value.trim());
    }

    /** 一个工具调用的碎片聚合容器。 */
    private static final class Agg {
        String id;
        final StringBuilder name = new StringBuilder();
        final StringBuilder args = new StringBuilder();
    }
}

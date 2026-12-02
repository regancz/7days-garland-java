package io.github.regancz.garland;

import java.util.List;

/**
 * 统一消息模型：所有 Provider 共用的对话历史形态。
 * Day 2 起带上工具调用与工具结果两类消息。
 */
public sealed interface Message
        permits Message.SystemMsg, Message.UserMsg, Message.AssistantMsg, Message.ToolResultMsg {

    /** 系统提示。 */
    record SystemMsg(String text) implements Message {}

    /** 用户输入。 */
    record UserMsg(String text) implements Message {}

    /** 模型回答：文本 + 可能要求执行的工具调用。 */
    record AssistantMsg(String text, List<ToolCall> calls) implements Message {}

    /** 工具执行结果：与 AssistantMsg 里的调用按 id 配对回传。 */
    record ToolResultMsg(String callId, String name, String result) implements Message {}
}

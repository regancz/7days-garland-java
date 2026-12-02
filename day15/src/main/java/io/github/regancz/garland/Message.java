package io.github.regancz.garland;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.List;

/**
 * 统一消息模型：所有 Provider 共用的对话历史形态。
 * Day 6 起带 Jackson 多态标注——会话存档（sessions.json）要把四种消息
 * 原样落盘再读回，缺了 type 字段就分不清 SystemMsg 和 UserMsg。
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Message.SystemMsg.class, name = "system"),
        @JsonSubTypes.Type(value = Message.UserMsg.class, name = "user"),
        @JsonSubTypes.Type(value = Message.AssistantMsg.class, name = "assistant"),
        @JsonSubTypes.Type(value = Message.ToolResultMsg.class, name = "tool_result"),
})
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

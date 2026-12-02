package io.github.regancz.garland;

/**
 * 统一消息模型：所有 Provider 共用的对话历史形态。
 * Day 2 起加入工具调用与工具结果消息。
 */
public sealed interface Message permits Message.SystemMsg, Message.UserMsg, Message.AssistantMsg {

    /** 系统提示。 */
    record SystemMsg(String text) implements Message {}

    /** 用户输入。 */
    record UserMsg(String text) implements Message {}

    /** 模型回答。 */
    record AssistantMsg(String text) implements Message {}
}

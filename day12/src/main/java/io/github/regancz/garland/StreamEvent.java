package io.github.regancz.garland;

/**
 * 流式事件：把各家 SDK 的流式增量归一成一套事件。
 * Day 7 起带用量回报（UsageUpdate），供 TUI 面板实时累计。
 */
public sealed interface StreamEvent
        permits StreamEvent.TextDelta, StreamEvent.ToolCallDelta, StreamEvent.UsageUpdate, StreamEvent.TurnDone {

    /** 一段文本增量。 */
    record TextDelta(String text) implements StreamEvent {}

    /**
     * 工具调用的一个增量碎片（各家协议都可能把一次调用拆碎下发）。
     * id / name 为 null 表示本次碎片不含该字段；argsFragment 是参数 JSON 的一段。
     */
    record ToolCallDelta(int index, String id, String name, String argsFragment) implements StreamEvent {}

    /** 一次请求的用量回报（同各家 usage 字段），面板据此累计本轮 / 累计 tokens。 */
    record UsageUpdate(long prompt, long completion, long total) implements StreamEvent {}

    /** 本轮回复结束。 */
    record TurnDone() implements StreamEvent {}
}

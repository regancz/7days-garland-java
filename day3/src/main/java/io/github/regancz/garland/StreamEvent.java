package io.github.regancz.garland;

/**
 * 流式事件：把各家 SDK 的流式增量归一成一套事件。
 */
public sealed interface StreamEvent
        permits StreamEvent.TextDelta, StreamEvent.ToolCallDelta, StreamEvent.TurnDone {

    /** 一段文本增量。 */
    record TextDelta(String text) implements StreamEvent {}

    /**
     * 工具调用的一个增量碎片（各家协议都可能把一次调用拆碎下发）。
     * id / name 为 null 表示本次碎片不含该字段；argsFragment 是参数 JSON 的一段。
     */
    record ToolCallDelta(int index, String id, String name, String argsFragment) implements StreamEvent {}

    /** 本轮回复结束。 */
    record TurnDone() implements StreamEvent {}
}

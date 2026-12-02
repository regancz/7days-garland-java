package io.github.regancz.garland;

/**
 * 流式事件：把各家 SDK 的流式增量归一成一套事件。
 * Day 2 起加入工具调用增量。
 */
public sealed interface StreamEvent permits StreamEvent.TextDelta, StreamEvent.TurnDone {

    /** 一段文本增量。 */
    record TextDelta(String text) implements StreamEvent {}

    /** 本轮回复结束。 */
    record TurnDone() implements StreamEvent {}
}

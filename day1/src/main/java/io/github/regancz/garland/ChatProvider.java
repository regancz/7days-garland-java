package io.github.regancz.garland;

import java.util.Iterator;
import java.util.List;

/**
 * Provider SPI：模型接入的最小抽象。
 * 实现方负责「内部消息模型 ↔ 各家协议」的映射，Chat 不感知厂商。
 * Day 2 起 stream 增加工具定义参数。
 */
public interface ChatProvider {

    /** 当前模型名（展示用）。 */
    String model();

    /** 携带 history 请求一轮回复，以流式事件产出增量。 */
    Iterator<StreamEvent> stream(List<Message> history);
}

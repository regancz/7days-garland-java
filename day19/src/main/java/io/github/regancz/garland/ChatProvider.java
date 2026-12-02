package io.github.regancz.garland;

import java.util.Iterator;
import java.util.List;

/**
 * Provider SPI：模型接入的最小抽象。
 * 实现方负责「内部消息模型 ↔ 各家协议」的映射，Chat 不感知厂商。
 * Day 17 起请求带用途（Purpose），路由层按用途选模型。
 */
public interface ChatProvider {

    /** 请求用途：主对话 / 摘要压缩 / 子 Agent。 */
    enum Purpose {
        MAIN,
        SUMMARIZE,
        SUBAGENT
    }

    /** 当前模型名（展示用）。 */
    String model();

    /** 携带 history 与工具定义请求一轮回复（默认走主用途）。 */
    default Iterator<StreamEvent> stream(List<Message> history, List<ToolSpec> tools) {
        return stream(history, tools, Purpose.MAIN);
    }

    /** 同上，但声明请求用途，供路由层选择模型。 */
    Iterator<StreamEvent> stream(List<Message> history, List<ToolSpec> tools, Purpose purpose);
}

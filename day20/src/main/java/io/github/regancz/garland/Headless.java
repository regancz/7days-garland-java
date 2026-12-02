package io.github.regancz.garland;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Headless 运行（Day 18）：脱离终端的两种启动形态——
 * print（纯文本一问一答，供脚本管道）与 json（一行一个事件，供程序解析）。
 * 进度行走 stderr，stdout 保持机器可读。退出码：0 成功 / 1 出错。
 */
public final class Headless {

    private static final ObjectMapper JSON = new ObjectMapper();

    private Headless() {}

    /** print 模式：跑一问，把回答打到 stdout；进度与错误走 stderr。 */
    public static int print(Chat chat, String question) {
        try {
            chat.setRecall(Memory.recallMemory(question));
            chat.streamReply(question, event -> {
                if (event instanceof StreamEvent.TextDelta text) {
                    if (isProgress(text.text())) {
                        System.err.print(text.text());
                    } else {
                        System.out.print(text.text());
                    }
                }
            });
            System.out.println();
            return 0;
        } catch (RuntimeException e) {
            System.err.println("[出错：" + e.getMessage() + "]");
            return 1;
        }
    }

    /** json 模式：一行一个事件（text / tool / usage / done / error）。 */
    public static int json(Chat chat, String question, UsageSink usage) {
        chat.setUsageListener(usage == null ? null : u -> usage.accept(u));
        try {
            chat.setRecall(Memory.recallMemory(question));
            chat.streamReply(question, event -> {
                if (event instanceof StreamEvent.TextDelta text) {
                    emit(isProgress(text.text()) ? "tool" : "text", text.text());
                } else if (event instanceof StreamEvent.TurnDone) {
                    emit("done", "");
                }
            });
            return 0;
        } catch (RuntimeException e) {
            emit("error", e.getMessage());
            return 1;
        }
    }

    /** usage 事件出口（json 模式由 Main 接线）。 */
    public interface UsageSink {
        void accept(StreamEvent.UsageUpdate usage);
    }

    /** 一行一个 JSON 事件。 */
    static void emit(String type, String data) {
        ObjectNode node = JSON.createObjectNode();
        node.put("type", type);
        node.put("data", data);
        System.out.println(node);
    }

    private static boolean isProgress(String text) {
        return text.startsWith("\n[调用工具") || text.startsWith("\n[历史压缩");
    }
}

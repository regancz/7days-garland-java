package io.github.regancz.garland;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

/**
 * 对话会话：持有上下文记忆（history），经 Provider 流式请求。
 * Day 2 起具备工具调用能力。
 */
public class Chat {

    private final ChatProvider provider;
    private final List<Message> history = new ArrayList<>();

    public Chat(ChatProvider provider) {
        this.provider = provider;
    }

    /**
     * 携带 history 发送用户输入，事件经 out 转发；结束后把完整回答写入 history。
     * 出错就回滚刚入队的用户消息，保持 history 只有「有来有回」的对话。
     */
    public void streamReply(String userInput, Consumer<StreamEvent> out) {
        history.add(new Message.UserMsg(userInput));
        try {
            StringBuilder answer = new StringBuilder();
            Iterator<StreamEvent> events = provider.stream(history);
            while (events.hasNext()) {
                StreamEvent event = events.next();
                if (event instanceof StreamEvent.TextDelta text) {
                    answer.append(text.text());
                }
                out.accept(event);
            }
            history.add(new Message.AssistantMsg(answer.toString()));
        } catch (RuntimeException e) {
            history.remove(history.size() - 1);
            throw e;
        }
    }

    /** 清空上下文记忆。 */
    public void reset() {
        history.clear();
    }
}

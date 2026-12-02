package io.github.regancz.garland;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * 多模型路由（Day 17）：按用途选模型——主对话、摘要压缩、子 Agent 各走各的；
 * 未配置的用途回落主模型。路由模型一开腔就失败时**降级主模型重试一次**
 * （已产出过输出则不重试，避免半截重复）。
 */
public class Router implements ChatProvider {

    private final ChatProvider main;
    private final ChatProvider summary;
    private final ChatProvider sub;

    /** summary / sub 可为 null：未配置即回落主模型。 */
    public Router(ChatProvider main, ChatProvider summary, ChatProvider sub) {
        this.main = main;
        this.summary = summary;
        this.sub = sub;
    }

    @Override
    public String model() {
        return main.model();
    }

    @Override
    public Iterator<StreamEvent> stream(List<Message> history, List<ToolSpec> tools, ChatProvider.Purpose purpose) {
        ChatProvider primary = switch (purpose) {
            case SUMMARIZE -> summary != null ? summary : main;
            case SUBAGENT -> sub != null ? sub : main;
            case MAIN -> main;
        };
        if (primary == main) {
            return main.stream(history, tools, purpose);
        }
        return new FallbackIterator(primary, main, history, tools, purpose);
    }

    /**
     * 降级迭代器：主选模型完全没产出就失败时，换主模型再来一次；
     * 已经吐过输出就不再换——半截重试会让对话出现两段开头。
     */
    private static final class FallbackIterator implements Iterator<StreamEvent> {

        private final ChatProvider main;
        private final List<Message> history;
        private final List<ToolSpec> tools;
        private final ChatProvider.Purpose purpose;
        private Iterator<StreamEvent> current;
        private boolean emitted;
        private boolean fellBack;

        FallbackIterator(ChatProvider primary, ChatProvider main,
                         List<Message> history, List<ToolSpec> tools, ChatProvider.Purpose purpose) {
            this.main = main;
            this.history = history;
            this.tools = tools;
            this.purpose = purpose;
            this.current = open(primary);
        }

        private Iterator<StreamEvent> open(ChatProvider provider) {
            try {
                return provider.stream(history, tools, purpose);
            } catch (RuntimeException e) {
                return null; // 构造即失败：留给 hasNext 的降级逻辑处理
            }
        }

        @Override
        public boolean hasNext() {
            while (true) {
                if (current == null) {
                    // 主选连流都没开出来：降级主模型再来一次
                    if (emitted || fellBack) {
                        return false;
                    }
                    fellBack = true;
                    current = main.stream(history, tools, purpose);
                    continue;
                }
                try {
                    return current.hasNext();
                } catch (RuntimeException e) {
                    if (emitted || fellBack) {
                        throw e;
                    }
                    fellBack = true;
                    current = main.stream(history, tools, purpose);
                }
            }
        }

        @Override
        public StreamEvent next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            StreamEvent event = current.next();
            emitted = true;
            return event;
        }
    }
}

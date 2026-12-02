package io.github.regancz.garland;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.http.StreamResponse;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * OpenAI 兼容适配器（DeepSeek / Kimi / Ollama / Grok / OpenAI 都吃它）。
 * 借官方 openai-java SDK 收发流式响应，把 chunk delta 归一成 StreamEvent。
 */
public class OpenAICompatProvider implements ChatProvider {

    private final OpenAIClient client;
    private final String model;

    public OpenAICompatProvider(String baseURL, String apiKey, String model) {
        this.client = OpenAIOkHttpClient.builder()
                .baseUrl(baseURL)
                .apiKey(apiKey)
                .build();
        this.model = model;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public Iterator<StreamEvent> stream(List<Message> history) {
        ChatCompletionCreateParams.Builder builder = ChatCompletionCreateParams.builder().model(model);
        for (Message message : history) {
            if (message instanceof Message.SystemMsg system) {
                builder.addSystemMessage(system.text());
            } else if (message instanceof Message.UserMsg user) {
                builder.addUserMessage(user.text());
            } else if (message instanceof Message.AssistantMsg assistant) {
                builder.addAssistantMessage(assistant.text());
            }
        }
        StreamResponse<ChatCompletionChunk> response = client.chat().completions().createStreaming(builder.build());
        return new EventIterator(response);
    }

    /** 把 SDK 的 chunk 流适配成 StreamEvent 迭代器：文本增量 → TextDelta，流尽 → TurnDone。 */
    private static final class EventIterator implements Iterator<StreamEvent> {

        private final Iterator<ChatCompletionChunk> chunks;
        private final StreamResponse<ChatCompletionChunk> response;
        private StreamEvent pending;
        private boolean finished;

        EventIterator(StreamResponse<ChatCompletionChunk> response) {
            this.response = response;
            this.chunks = response.stream().iterator();
        }

        @Override
        public boolean hasNext() {
            if (pending != null) {
                return true;
            }
            if (finished) {
                return false;
            }
            try {
                while (chunks.hasNext()) {
                    ChatCompletionChunk chunk = chunks.next();
                    for (ChatCompletionChunk.Choice choice : chunk.choices()) {
                        String delta = choice.delta().content().orElse("");
                        if (!delta.isEmpty()) {
                            pending = new StreamEvent.TextDelta(delta);
                            return true;
                        }
                    }
                }
            } catch (RuntimeException e) {
                response.close();
                throw e;
            }
            finished = true;
            pending = new StreamEvent.TurnDone();
            return true;
        }

        @Override
        public StreamEvent next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            StreamEvent event = pending;
            pending = null;
            if (event instanceof StreamEvent.TurnDone) {
                response.close();
            }
            return event;
        }
    }
}

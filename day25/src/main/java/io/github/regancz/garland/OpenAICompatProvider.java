package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.JsonValue;
import com.openai.core.http.StreamResponse;
import com.openai.models.FunctionDefinition;
import com.openai.models.FunctionParameters;
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionFunctionTool;
import com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall;
import com.openai.models.chat.completions.ChatCompletionMessageParam;
import com.openai.models.chat.completions.ChatCompletionStreamOptions;
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam;
import com.openai.models.chat.completions.ChatCompletionTool;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.models.chat.completions.ChatCompletionUserMessageParam;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * OpenAI 兼容适配器（DeepSeek / Kimi / Ollama / Grok / OpenAI 都吃它）。
 * 借官方 openai-java SDK 收发流式响应，把 chunk delta 归一成 StreamEvent，
 * 并负责内部消息模型 ↔ OpenAI 消息形态的双向映射。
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
    public Iterator<StreamEvent> stream(List<Message> history, List<ToolSpec> tools, ChatProvider.Purpose purpose) {
        ChatCompletionCreateParams.Builder builder = ChatCompletionCreateParams.builder()
                .model(model)
                // Day 7：请求末尾的 chunk 里带上本次用量
                .streamOptions(ChatCompletionStreamOptions.builder().includeUsage(true).build());
        for (Message message : history) {
            builder.addMessage(toOpenAIMessage(message));
        }
        if (!tools.isEmpty()) {
            builder.tools(toOpenAITools(tools));
        }
        StreamResponse<ChatCompletionChunk> response = client.chat().completions().createStreaming(builder.build());
        return new EventIterator(response.stream().iterator(), response::close);
    }

    /** 内部消息 → OpenAI 消息形态。 */
    private static ChatCompletionMessageParam toOpenAIMessage(Message message) {
        if (message instanceof Message.SystemMsg system) {
            return ChatCompletionMessageParam.ofSystem(ChatCompletionSystemMessageParam.builder()
                    .content(system.text())
                    .build());
        }
        if (message instanceof Message.UserMsg user) {
            return ChatCompletionMessageParam.ofUser(ChatCompletionUserMessageParam.builder()
                    .content(user.text())
                    .build());
        }
        if (message instanceof Message.AssistantMsg assistant) {
            if (assistant.calls().isEmpty()) {
                return ChatCompletionMessageParam.ofAssistant(ChatCompletionAssistantMessageParam.builder()
                        .content(assistant.text())
                        .build());
            }
            ChatCompletionAssistantMessageParam.Builder param =
                    ChatCompletionAssistantMessageParam.builder();
            if (!assistant.text().isEmpty()) {
                param.content(assistant.text());
            }
            for (ToolCall call : assistant.calls()) {
                param.addToolCall(ChatCompletionMessageFunctionToolCall.builder()
                        .id(call.id())
                        .function(ChatCompletionMessageFunctionToolCall.Function.builder()
                                .name(call.name())
                                .arguments(call.argumentsJson())
                                .build())
                        .build());
            }
            return ChatCompletionMessageParam.ofAssistant(param.build());
        }
        if (message instanceof Message.ToolResultMsg result) {
            return ChatCompletionMessageParam.ofTool(ChatCompletionToolMessageParam.builder()
                    .toolCallId(result.callId())
                    .content(result.result())
                    .build());
        }
        throw new IllegalStateException("未知消息类型：" + message);
    }

    /** 工具定义 → OpenAI function tool。 */
    private static List<ChatCompletionTool> toOpenAITools(List<ToolSpec> tools) {
        List<ChatCompletionTool> result = new ArrayList<>();
        for (ToolSpec spec : tools) {
            FunctionParameters.Builder params = FunctionParameters.builder();
            JsonNode schema = spec.parametersSchema();
            if (schema != null && schema.isObject()) {
                schema.fields().forEachRemaining(entry ->
                        params.putAdditionalProperty(entry.getKey(), JsonValue.fromJsonNode(entry.getValue())));
            }
            FunctionDefinition fn = FunctionDefinition.builder()
                    .name(spec.name())
                    .description(spec.description())
                    .parameters(params.build())
                    .build();
            result.add(ChatCompletionTool.ofFunction(ChatCompletionFunctionTool.builder().function(fn).build()));
        }
        return result;
    }

    /** 把 SDK 的 chunk 流适配成 StreamEvent 迭代器：文本增量 → TextDelta，工具碎片 → ToolCallDelta，流尽 → TurnDone。 */
    static final class EventIterator implements Iterator<StreamEvent> {

        private final Iterator<ChatCompletionChunk> chunks;
        private final Runnable onClose;
        private final Deque<StreamEvent> pending = new ArrayDeque<>();
        private boolean finished;

        EventIterator(Iterator<ChatCompletionChunk> chunks, Runnable onClose) {
            this.chunks = chunks;
            this.onClose = onClose;
        }

        @Override
        public boolean hasNext() {
            if (!pending.isEmpty()) {
                return true;
            }
            if (finished) {
                return false;
            }
            try {
                while (pending.isEmpty() && chunks.hasNext()) {
                    pending.addAll(chunkToEvents(chunks.next()));
                }
            } catch (RuntimeException e) {
                onClose.run();
                throw e;
            }
            if (!pending.isEmpty()) {
                return true;
            }
            finished = true;
            pending.add(new StreamEvent.TurnDone());
            return true;
        }

        @Override
        public StreamEvent next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            StreamEvent event = pending.poll();
            if (event instanceof StreamEvent.TurnDone) {
                onClose.run();
            }
            return event;
        }
    }

    /**
     * 一个 chunk 展开成事件列表：文本与全部工具调用碎片逐个透传，一个都不能丢。
     * （一个 chunk 完全可以同时带文本和多个 tool_calls 碎片。）
     */
    static List<StreamEvent> chunkToEvents(ChatCompletionChunk chunk) {
        List<StreamEvent> events = new ArrayList<>();
        for (ChatCompletionChunk.Choice choice : chunk.choices()) {
            ChatCompletionChunk.Choice.Delta delta = choice.delta();
            delta.content().filter(text -> !text.isEmpty()).ifPresent(text -> events.add(new StreamEvent.TextDelta(text)));
            for (ChatCompletionChunk.Choice.Delta.ToolCall call : delta.toolCalls().orElse(List.of())) {
                String id = call.id().orElse(null);
                String name = call.function().flatMap(f -> f.name()).orElse(null);
                String args = call.function().flatMap(f -> f.arguments()).orElse(null);
                events.add(new StreamEvent.ToolCallDelta((int) call.index(), id, name, args));
            }
        }
        // 只有最后一个 chunk 才带 usage
        chunk.usage().ifPresent(usage -> events.add(new StreamEvent.UsageUpdate(
                usage.promptTokens(), usage.completionTokens(), usage.totalTokens())));
        return events;
    }
}

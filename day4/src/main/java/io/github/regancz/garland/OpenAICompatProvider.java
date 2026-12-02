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
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam;
import com.openai.models.chat.completions.ChatCompletionTool;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.models.chat.completions.ChatCompletionUserMessageParam;

import java.util.ArrayList;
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
    public Iterator<StreamEvent> stream(List<Message> history, List<ToolSpec> tools) {
        ChatCompletionCreateParams.Builder builder = ChatCompletionCreateParams.builder().model(model);
        for (Message message : history) {
            builder.addMessage(toOpenAIMessage(message));
        }
        if (!tools.isEmpty()) {
            builder.tools(toOpenAITools(tools));
        }
        StreamResponse<ChatCompletionChunk> response = client.chat().completions().createStreaming(builder.build());
        return new EventIterator(response);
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
                        ChatCompletionChunk.Choice.Delta delta = choice.delta();
                        String content = delta.content().orElse("");
                        if (!content.isEmpty()) {
                            pending = new StreamEvent.TextDelta(content);
                            return true;
                        }
                        for (ChatCompletionChunk.Choice.Delta.ToolCall call : delta.toolCalls().orElse(List.of())) {
                            String id = call.id().orElse(null);
                            String name = call.function().flatMap(f -> f.name()).orElse(null);
                            String args = call.function().flatMap(f -> f.arguments()).orElse(null);
                            pending = new StreamEvent.ToolCallDelta((int) call.index(), id, name, args);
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

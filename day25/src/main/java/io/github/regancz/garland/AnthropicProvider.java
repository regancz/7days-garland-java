package io.github.regancz.garland;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageDeltaUsage;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.RawContentBlockDeltaEvent;
import com.anthropic.models.messages.RawContentBlockStartEvent;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlockParam;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Anthropic 原生适配器：tool_use / tool_result 与统一消息模型互映射。
 * 与 OpenAICompatProvider 的差异（消息分块形态、工具配对方式）正是
 * Provider SPI 的价值所在：Chat 一行不改。thinking 不启用（教程聚焦工具循环）。
 */
public class AnthropicProvider implements ChatProvider {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AnthropicClient client;
    private final String model;

    public AnthropicProvider(String apiKey, String model) {
        AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder().apiKey(apiKey);
        // 网关 / 企业代理场景：跟随 ANTHROPIC_BASE_URL
        String baseURL = System.getenv("ANTHROPIC_BASE_URL");
        if (baseURL != null && !baseURL.isBlank()) {
            builder.baseUrl(baseURL);
        }
        this.client = builder.build();
        this.model = model;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public Iterator<StreamEvent> stream(List<Message> history, List<ToolSpec> tools, ChatProvider.Purpose purpose) {
        MessageCreateParams.Builder builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(64000L);
        for (ToolSpec spec : tools) {
            builder.addTool(toAnthropicTool(spec));
        }
        List<String> systemTexts = new ArrayList<>();
        for (MessageParam message : toAnthropicMessages(history, systemTexts)) {
            builder.addMessage(message);
        }
        if (!systemTexts.isEmpty()) {
            builder.system(String.join("\n\n", systemTexts));
        }
        StreamResponse<RawMessageStreamEvent> response = client.messages().createStreaming(builder.build());
        return new EventIterator(response);
    }

    /** 工具定义 → Anthropic tool（input_schema）。 */
    private static Tool toAnthropicTool(ToolSpec spec) {
        Tool.InputSchema.Properties.Builder props = Tool.InputSchema.Properties.builder();
        JsonNode properties = spec.parametersSchema().path("properties");
        if (properties.isObject()) {
            properties.fields().forEachRemaining(entry ->
                    props.putAdditionalProperty(entry.getKey(),
                            JsonValue.from(JSON.convertValue(entry.getValue(), Object.class))));
        }
        Tool.InputSchema.Builder schema = Tool.InputSchema.builder().properties(props.build());
        List<String> required = new ArrayList<>();
        for (JsonNode name : spec.parametersSchema().path("required")) {
            required.add(name.asText());
        }
        if (!required.isEmpty()) {
            schema.required(required);
        }
        return Tool.builder()
                .name(spec.name())
                .description(spec.description())
                .inputSchema(schema.build())
                .build();
    }

    /**
     * 内部消息 → Anthropic 消息形态。
     * Anthropic 要求 tool_result 放在紧随其后的 user 消息里（可多个块），
     * 所以连续的 ToolResultMsg 合并进同一条。
     */
    private static List<MessageParam> toAnthropicMessages(List<Message> history, List<String> systemTexts) {
        List<MessageParam> result = new ArrayList<>();
        List<ContentBlockParam> pendingToolResults = new ArrayList<>();
        for (Message message : history) {
            if (message instanceof Message.ToolResultMsg toolResult) {
                pendingToolResults.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                        .toolUseId(toolResult.callId())
                        .content(toolResult.result())
                        .build()));
                continue;
            }
            flushToolResults(result, pendingToolResults);
            if (message instanceof Message.SystemMsg system) {
                systemTexts.add(system.text());
            } else if (message instanceof Message.UserMsg user) {
                result.add(MessageParam.ofUserOfContentBlockParams(List.of(
                        ContentBlockParam.ofText(TextBlockParam.builder().text(user.text()).build()))));
            } else if (message instanceof Message.AssistantMsg assistant) {
                List<ContentBlockParam> blocks = new ArrayList<>();
                if (!assistant.text().isEmpty()) {
                    blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text(assistant.text()).build()));
                }
                for (ToolCall call : assistant.calls()) {
                    blocks.add(ContentBlockParam.ofToolUse(ToolUseBlockParam.builder()
                            .id(call.id())
                            .name(call.name())
                            .input(toInput(call.argumentsJson()))
                            .build()));
                }
                if (blocks.isEmpty()) {
                    blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text("").build()));
                }
                result.add(MessageParam.ofAssistantOfContentBlockParams(blocks));
            }
        }
        flushToolResults(result, pendingToolResults);
        return result;
    }

    /** 把攒着的 tool_result 块刷成一条 user 消息。 */
    private static void flushToolResults(List<MessageParam> result, List<ContentBlockParam> pending) {
        if (!pending.isEmpty()) {
            result.add(MessageParam.ofUserOfContentBlockParams(List.copyOf(pending)));
            pending.clear();
        }
    }

    /** 工具参数 JSON 字符串 → Anthropic tool_use 的 input 对象。 */
    private static ToolUseBlockParam.Input toInput(String argumentsJson) {
        ToolUseBlockParam.Input.Builder input = ToolUseBlockParam.Input.builder();
        if (argumentsJson != null && !argumentsJson.isBlank()) {
            try {
                JsonNode node = JSON.readTree(argumentsJson);
                if (node.isObject()) {
                    Map<String, Object> plain = JSON.convertValue(node, new TypeReference<Map<String, Object>>() {});
                    plain.forEach((key, value) -> input.putAdditionalProperty(key, JsonValue.from(value)));
                }
            } catch (Exception e) {
                // 模型给了非法 JSON：给空 input，让模型在下一轮自己纠正
            }
        }
        return input.build();
    }

    /** 把 SDK 的流式事件适配成 StreamEvent：文本增量 → TextDelta，tool_use 碎片 → ToolCallDelta。 */
    private static final class EventIterator implements Iterator<StreamEvent> {

        private final Iterator<RawMessageStreamEvent> events;
        private final StreamResponse<RawMessageStreamEvent> response;
        private StreamEvent pending;
        private boolean finished;
        private long inputTokens;
        private boolean usageEmitted;

        EventIterator(StreamResponse<RawMessageStreamEvent> response) {
            this.response = response;
            this.events = response.stream().iterator();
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
                while (events.hasNext()) {
                    RawMessageStreamEvent event = events.next();
                    if (event.messageStart().isPresent()) {
                        // 用量的输入侧在开篇消息里
                        inputTokens = event.messageStart().get().message().usage().inputTokens();
                        continue;
                    }
                    if (event.messageDelta().isPresent() && !usageEmitted) {
                        MessageDeltaUsage usage = event.messageDelta().get().usage();
                        if (usage != null) {
                            usageEmitted = true;
                            long input = usage.inputTokens().orElse(inputTokens);
                            long output = usage.outputTokens();
                            pending = new StreamEvent.UsageUpdate(input, output, input + output);
                            return true;
                        }
                        continue;
                    }
                    if (event.contentBlockStart().isPresent()) {
                        // 块级开始：tool_use 的 id + name 先到，参数 JSON 随后碎片化到达
                        RawContentBlockStartEvent start = event.contentBlockStart().get();
                        var toolUse = start.contentBlock().toolUse();
                        if (toolUse.isPresent()) {
                            pending = new StreamEvent.ToolCallDelta(
                                    (int) start.index(), toolUse.get().id(), toolUse.get().name(), null);
                            return true;
                        }
                        continue;
                    }
                    if (event.contentBlockDelta().isPresent()) {
                        RawContentBlockDeltaEvent deltaEvent = event.contentBlockDelta().get();
                        int index = (int) deltaEvent.index();
                        var text = deltaEvent.delta().text();
                        if (text.isPresent()) {
                            pending = new StreamEvent.TextDelta(text.get().text());
                            return true;
                        }
                        var json = deltaEvent.delta().inputJson();
                        if (json.isPresent()) {
                            pending = new StreamEvent.ToolCallDelta(index, null, null, json.get().partialJson());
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

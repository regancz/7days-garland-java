package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * 工具的最小抽象：一个名字 + 描述 + 参数 JSON Schema + 一个 run 函数。
 * 所有工具统一走注册表收口，外部只通过 {@link Tools} 的两个出口访问。
 */
public interface Tool {

    /** 工具名（模型按它调用）。 */
    String name();

    /** 给模型看的用途描述。 */
    String description();

    /** 参数 JSON Schema（OpenAI parameters 层 / Anthropic input_schema 层共用）。 */
    JsonNode parametersSchema();

    /** 执行工具：args 是按 Schema 解析后的参数对象。 */
    String run(Map<String, Object> args) throws Exception;
}

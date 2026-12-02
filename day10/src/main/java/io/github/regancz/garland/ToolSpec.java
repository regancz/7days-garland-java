package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 工具定义：模型看到的「名字 + 描述 + 参数 JSON Schema」。
 * 执行入口在 {@link Tools}（Day 4 起收口为 Tool 接口 + 注册表）。
 */
public record ToolSpec(String name, String description, JsonNode parametersSchema) {}

package io.github.regancz.garland;

/**
 * 一次完整的工具调用：id 用于和 {@link Message.ToolResultMsg} 配对，
 * argumentsJson 是参数 JSON 字符串（原样传递，不在映射层解析）。
 */
public record ToolCall(String id, String name, String argumentsJson) {}

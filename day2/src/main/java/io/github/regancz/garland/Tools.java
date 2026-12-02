package io.github.regancz.garland;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;

/**
 * 内置工具的两个出口：模型看到的工具表（toProviderTools）与执行入口（execTool）。
 * Day 2 只有 get_current_time 一个工具；Day 4 起收口为 Tool 接口 + 注册表。
 */
public final class Tools {

    private static final ObjectMapper JSON = new ObjectMapper();

    private Tools() {}

    /** 获取当前本地时间（Asia/Shanghai）。 */
    private static final ToolSpec CURRENT_TIME = new ToolSpec(
            "get_current_time",
            "获取当前本地时间（Asia/Shanghai）。",
            emptyObjectSchema());

    /** 工具表：请求里带给模型的全部工具定义。 */
    public static List<ToolSpec> toProviderTools() {
        return List.of(CURRENT_TIME);
    }

    /** 按名字执行工具，返回文本结果；不认识的工具返回错误文本（不让对话崩掉）。 */
    public static String execTool(String name, String argsJson) {
        return switch (name) {
            case "get_current_time" -> ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.CHINA));
            default -> "不认识的工具：" + name;
        };
    }

    /** 无参数工具的空对象 Schema（type=object, properties={}, additionalProperties=false）。 */
    static JsonNode emptyObjectSchema() {
        ObjectNode schema = JSON.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", JSON.createObjectNode());
        schema.put("additionalProperties", false);
        return schema;
    }
}

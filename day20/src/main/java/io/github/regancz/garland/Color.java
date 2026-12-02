package io.github.regancz.garland;

/** 终端着色：user / model / tool / sys 四类文本的 ANSI 上色。 */
public final class Color {

    /** ASCII 转义符 ESC（27）。 */
    private static final char ESC = 27;
    private static final String RESET = ESC + "[0m";
    private static final String USER = ESC + "[36m";   // 青
    private static final String MODEL = ESC + "[32m";  // 绿
    private static final String TOOL = ESC + "[33m";   // 黄
    private static final String SYS = ESC + "[90m";    // 灰

    private Color() {}

    /** 给文本上色；未知 kind 原样返回。 */
    public static String paint(String kind, String text) {
        String color = switch (kind) {
            case "user" -> USER;
            case "model" -> MODEL;
            case "tool" -> TOOL;
            case "sys" -> SYS;
            default -> "";
        };
        return color.isEmpty() ? text : color + text + RESET;
    }
}

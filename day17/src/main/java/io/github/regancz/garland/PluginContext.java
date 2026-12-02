package io.github.regancz.garland;

import java.util.function.Consumer;

/**
 * 插件运行时上下文：注册入口 + 对话入口。
 * 插件通过它把工具 / 命令挂进 Agent，或复用完整的对话与工具循环。
 */
public interface PluginContext {

    /** 注册工具（默认 ask 策略，与 MCP 外部工具同等对待）。 */
    void registerTool(Tool tool);

    /** 注册命令。 */
    void registerCommand(Plugin.Command command);

    /** 运行模式：tui 或 web。 */
    String mode();

    /**
     * 复用完整对话循环跑一句用户输入；onText 收到渲染后的输出行
     * （TUI 正常显示之外，web 插件把它接到 SSE 流上）。
     */
    void reply(String line, Consumer<String> onText);

    /** 复用命令分发（/xxx），返回 true 表示退出。 */
    boolean handleCommand(String command);
}

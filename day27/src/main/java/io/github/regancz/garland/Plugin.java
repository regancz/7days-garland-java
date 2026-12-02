package io.github.regancz.garland;

import java.util.List;
import java.util.function.Function;

/**
 * 插件 SPI（Day 16）：一个插件 = 名字 + 描述 + 若干命令 + 生命周期钩子。
 * 内置插件（echo / web）直接注册；外部插件以 jar 放进 plugins/，
 * 通过 ServiceLoader（{@link Plugins}）drop-in 加载。
 */
public interface Plugin {

    String name();

    String description();

    /** 插件自带命令（/命令名 触发）。 */
    default List<Command> commands() {
        return List.of();
    }

    /** 启动钩子：注册工具 / 命令、启动服务。抛错只影响本插件。 */
    default void onStart(PluginContext ctx) throws Exception {}

    /** 退出钩子：关服务、清资源。 */
    default void onExit(PluginContext ctx) throws Exception {}

    /** 一条插件命令：名字 + 说明 + 处理函数。 */
    record Command(String name, String description, Function<String, String> handler) {}
}

package io.github.regancz.garland;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * 插件装载与生命周期（Day 16）：内置插件（echo / web）直接注册；
 * plugins/ 下的 *.jar 用 URLClassLoader + ServiceLoader drop-in 加载。
 * 单个插件启动失败只记录，不拖死 Agent。
 */
public final class Plugins {

    /** 外部插件目录：里面的 *.jar 各自声明 Plugin 实现。 */
    static final Path PLUGINS_DIR = Path.of("plugins");

    private static final List<Plugin> plugins = new ArrayList<>();
    private static final Map<String, Plugin.Command> commands = new LinkedHashMap<>();

    private Plugins() {}

    /** 加载全部插件：内置两个 + plugins/*.jar 里的服务实现。 */
    public static List<Plugin> loadPlugins() {
        plugins.clear();
        commands.clear();
        plugins.add(new EchoPlugin());
        plugins.add(new WebPlugin());
        if (Files.isDirectory(PLUGINS_DIR)) {
            try (DirectoryStream<Path> jars = Files.newDirectoryStream(PLUGINS_DIR, "*.jar")) {
                for (Path jar : jars) {
                    try {
                        URLClassLoader loader = new URLClassLoader(
                                new URL[] {jar.toUri().toURL()}, Plugins.class.getClassLoader());
                        for (Plugin plugin : ServiceLoader.load(Plugin.class, loader)) {
                            if (plugins.stream().anyMatch(p2 -> p2.name().equals(plugin.name()))) {
                                System.err.println("插件 " + plugin.name() + " 重名，已跳过");
                                continue;
                            }
                            plugins.add(plugin);
                        }
                    } catch (Exception e) {
                        System.err.println("插件 " + jar.getFileName() + " 加载失败：" + e.getMessage());
                    }
                }
            } catch (Exception e) {
                System.err.println("plugins/ 目录读取失败：" + e.getMessage());
            }
        }
        return plugins;
    }

    /** 逐个跑 onStart；单个失败回滚其注册项并记「插件 X 启动失败」，返回失败名单。 */
    public static List<String> runPluginStart(PluginContext ctx) {
        List<String> failed = new ArrayList<>();
        for (Plugin plugin : plugins) {
            java.util.Set<String> toolsBefore = new java.util.LinkedHashSet<>(Tools.registeredNames());
            java.util.Set<String> cmdsBefore = new java.util.LinkedHashSet<>(commands.keySet());
            try {
                for (Plugin.Command command : plugin.commands()) {
                    registerCommand(command);
                }
                plugin.onStart(ctx);
            } catch (Exception e) {
                // 半装载即回滚：摘掉本插件注册的工具与命令，不留死引用
                for (String name : Tools.registeredNames()) {
                    if (!toolsBefore.contains(name)) {
                        Tools.unregisterTool(name);
                    }
                }
                commands.keySet().removeIf(name -> !cmdsBefore.contains(name));
                failed.add(plugin.name());
                System.err.println("插件 " + plugin.name() + " 启动失败（已回滚注册项）：" + e.getMessage());
            }
        }
        return failed;
    }

    /** 逐个跑 onExit；异常吞掉（退出路径不再抛）。 */
    public static void runPluginExit(PluginContext ctx) {
        for (Plugin plugin : plugins) {
            try {
                plugin.onExit(ctx);
            } catch (Exception e) {
                System.err.println("插件 " + plugin.name() + " 退出清理失败：" + e.getMessage());
            }
        }
    }

    /** 注册插件命令；重名报错。 */
    public static void registerCommand(Plugin.Command command) {
        if (commands.containsKey(command.name())) {
            throw new IllegalArgumentException("命令 /" + command.name() + " 已存在");
        }
        commands.put(command.name(), command);
    }

    /** 分发插件命令，返回输出文本；不认识返回 null；命令抛错不炸 REPL。 */
    public static String execPluginCommand(String name, String args) {
        Plugin.Command command = commands.get(name);
        if (command == null) {
            return null;
        }
        try {
            return command.handler().apply(args);
        } catch (Exception e) {
            return "插件命令执行失败：" + e.getMessage();
        }
    }

    public static List<Plugin> listPlugins() {
        return plugins;
    }

    public static Map<String, Plugin.Command> listPluginCommands() {
        return commands;
    }
}

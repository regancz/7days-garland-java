# Day 16：插件框架 + Web 对话界面

> 本目录是第 16 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day16
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

今天做「外接能力」的最后一块：**插件**。命令、工具、生命周期钩子
都能由外部模块提供；顺手用它做出 **Web 对话界面**——网页上说一句话，
走的是同一套对话与工具循环。

## 最简实现

| 部件 | 干什么 |
|---|---|
| `Plugin` SPI | 名字 + 描述 + 命令 + onStart / onExit 钩子 |
| `PluginContext` | 插件注册工具/命令、复用对话（`reply`）与命令分发 |
| `Plugins` | 内置插件 + `plugins/*.jar`（URLClassLoader + ServiceLoader）drop-in |
| `WebPlugin` | JDK HttpServer + SSE：`POST /api/chat` 进循环，流式推回页面 |

## 代码走读

### 插件 = 一个接口 + 一个上下文

```java
public interface Plugin {
    String name();
    String description();
    default List<Command> commands() { return List.of(); }
    default void onStart(PluginContext ctx) throws Exception {}
    default void onExit(PluginContext ctx) throws Exception {}
}
```

echo 插件演示两件事：`commands()` 声明 `/echo`（加载器自动注册），
`onStart` 里 `ctx.registerTool(echo_repeat)`——注册路径和 MCP 外部工具
一样**强制过权限闸门**（`Tools.gated`），插件代码没有任何旁路。

### Web 对话：复用，不是重写

```java
ctx.reply(line, onText -> out.write("data: " + line + "\n\n"));  // SSE
```

web 插件一行对话逻辑都没写：`ctx.reply` 就是 TUI 用的那个完整循环
（记忆唤起、工具调用、权限确认、用量统计全在内），它只把输出旁路到
SSE 流。`chatting` 原子标记防重入（忙时 `{"error":"chat is busy"}`），
浏览器断连就丢弃本轮输出。`java ... Main web` 进入无 TUI 模式
（`Tui` 的 headless 形态：直打控制台、不进 alt-screen）。

### Drop-in：jar 放进 plugins/ 就是插件

内置插件（echo / web）编译在快照里；外部插件把实现了 `Plugin` 的 jar
丢进 `plugins/`，`ServiceLoader` 扫出来即用——这就是 Day 11 留下的
「drop-in 加载」，在收官日补齐。

## 小结

- 插件 SPI + 上下文注入 = 可扩展性的全部秘密；
- web 界面是插件而不是特例——复用循环胜过重写循环；
- 外部代码（MCP、插件）一律过闸门：信任以「问过人」为界。

——全系列完——

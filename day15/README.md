# Day 15：MCP 工具接入

> 本目录是第 15 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

> MCP 接入示例配置见 [`.garland/mcp.json.example`](.garland/mcp.json.example)。

## 运行

```bash
cd day15
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

工具不该全都自己写——MCP（Model Context Protocol）生态里现成的 server
有的是。今天接上它：`.garland/mcp.json` 声明 server，启动时 spawn 子
进程、stdio 上讲 JSON-RPC，拉回来的工具以 `mcp_<服务>_<工具>` 注册进
工具表，默认 ask 确认。

## 最简实现

```json
{ "mcpServers": { "demo": { "command": "java", "args": ["-cp", "...", "io.github.regancz.garland.DemoServer"] } } }
```

一次接入的完整链路：

```
spawn 子进程 → initialize 握手 → notifications/initialized
→ tools/list 拉工具 → 注册 mcp_demo_word_count / mcp_demo_dice
→ 工具调用 = tools/call 一次往返
```

## 代码走读

### 按行收发：一行一个 JSON

stdio 传输约定每个 JSON 消息占一行——读端攒 buffer 按 `\n` 切包，写端
`println(json)`。请求带自增 id，回应按 id 配对：

```java
private final Map<Integer, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
// request: 发送 → future.get(10s) 等同 id 回应；超时按失败处理
```

三个防御缺一不可：**超时**（外部进程不回应不能挂着 Agent）、**死亡标记**
（进程退出后所有请求立即失败，不再干等超时）、**乱行忽略**（不是合法
JSON 的行直接丢）。

### 外部工具 = 默认不信任

```java
Permissions.ensureToolPolicy(tool.name(), Policy.ask);   // 外部进程的工具默认 ask
```

server 是别人写的进程——它的工具和本地工具同等权限是危险的。注册进表、
但每次调用都要人点头；用户可以在 Garland.json 里自行放宽到 allow。

### DemoServer：百行讲清协议

仓库自带一个 Java 版 demo server（`word_count` / `dice` 两个工具），既是
冒烟的靶子也是写自己 server 的模板——initialize 回版本、tools/list 列
工具、tools/call 出结果，就这三板斧。

## 小结

- MCP = spawn + 按行 JSON-RPC + 工具表注册，三步接入外部生态；
- 超时、死亡标记、乱行忽略——和外部进程打交道的三件套；
- 外部工具默认 ask：信任以「问过人」为界。

明天（Day 16，收官）：插件框架 + Web 对话界面。

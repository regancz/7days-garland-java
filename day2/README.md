# Day 2：工具调用循环

> 本目录是第 2 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day2
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

能聊的模型只是「嘴」；让它**动手**才是 Agent。今天打通最小闭环：
模型说「我要调工具」→ 我们执行 → 结果喂回去 → 模型继续说。第一个工具
故意选了最无害的「当前时间」——重点不在工具本身，而在那圈循环。

## 最简实现

三块新东西：

| 部件 | 干什么 |
|---|---|
| `ToolSpec` / `ToolCall` | 工具定义、一次调用（统一模型，Day 1 SPI 长出来的） |
| `StreamEvent.ToolCallDelta` | 工具调用的流式碎片（各家协议都拆碎下发） |
| `Tools` | 工具表出口 `toProviderTools()` + 执行出口 `execTool()` |

`Chat.streamReply` 从「一问一答」变成一圈循环（`MAX_TOOL_TURNS = 5` 防死循环）。

## 代码走读

### 碎片聚合：流式最难的一小段

流式响应里，一次工具调用会被拆成碎片按 `index` 陆续到达，`id`、`name`、
`arguments` 各自可能缺席、可能再拆：

```
delta 1: {index:0, id:"call_0",        name:"get_cur"}
delta 2: {index:0,                      name:"rent_time", arguments:"{\""}
delta 3: {index:0,                                     arguments:"\"x\":1}"}
```

所以先按 index 聚合，再组装成完整 `ToolCall`：

```java
Map<Integer, Agg> aggs = new LinkedHashMap<>();
// ……流式循环里：
if (event instanceof StreamEvent.ToolCallDelta delta) {
    Agg agg = aggs.computeIfAbsent(delta.index(), i -> new Agg());
    if (delta.id() != null) agg.id = delta.id();
    if (delta.name() != null) agg.name.append(delta.name());
    if (delta.argsFragment() != null) agg.args.append(delta.argsFragment());
}
```

个别模型不返回 `id`，补一个稳定值 `call_<index>`——后面工具结果要靠这个
id 配对回传，缺不得。这一段是所有 Provider 都要面对的现实，Java 版把它
放在 `Chat` 里聚合、在适配器里只做碎片透传（`ToolCallDelta`），
映射层的职责边界就一条：**协议怎么拆我不管，我只归一**。

### history 的四类消息

Day 1 只有三类消息，今天加上工具的两类，历史变成：

```
UserMsg("现在几点")
AssistantMsg("让我看看时间", [ToolCall(call_0, get_current_time, {})])
ToolResultMsg(call_0, get_current_time, "2026/12/2 15:04:05")
AssistantMsg("现在是下午三点。", [])
```

注意顺序纪律：先记 assistant（含调用），**逐个**执行并记工具结果，然后
才发起下一轮请求。OpenAI 协议要求 tool 消息用 `tool_call_id` 和 assistant
的调用配对——统一模型里的 `ToolCall.id` 就是干这个的，各家适配器翻译
回自己的形态（Day 4 的 Anthropic `tool_use` 会再演示一遍）。

### 进度行与兜底

执行工具时给用户一行反馈：

```java
out.accept(new StreamEvent.TextDelta("\n[调用工具 " + call.name() + " → " + result + "]\n"));
```

它只走展示、**不入 history**——模型不需要看见自己干活的旁白。另外两处
防御：`MAX_TOOL_TURNS = 5` 轮尽后强制收尾（模型陷入「调工具→再调」时
能退出来）；请求出错整体回滚到调用前（history 永远「有来有回」）。

## 小结

- 工具循环 = 请求 → 聚合碎片 → 执行 → 回传 → 再请求；
- `ToolCall.id` 是 assistant 调用与工具结果的配对键；
- 碎片聚合、轮次兜底、错误回滚三处防御，缺一个都会在真实模型上翻车。

明天（Day 3）：给它一个真正的工具——Shell。

# Day 4：文件工具 + Tool 收口 + 多 Provider 兼容

> 本文是 [七天从零实现 Garland](https://github.com/garland/7days-garland)（MIT）
> Day 4 的 Java 复刻版教程。代码在 [`day4/`](../day4/)，可独立运行。

## 当日动机

手上工具攒到七个了（时间、shell、ls、read、glob、write、patch），散装
注册的代码开始互相踩。今天两件事：一是给工具立**统一接口 + 注册表**，
让「加一个工具」变成一行注册；二是补上 `AnthropicProvider`——Day 1 埋的
SPI 到今天第一次收账：Chat 一行不改，第二家协议直接开张。Agent 也首次
闭环「读 → 改 → 验证」。

## 最简实现

### Tool 接口 + 注册表

```java
public interface Tool {
    String name();
    String description();
    JsonNode parametersSchema();          // 参数 JSON Schema，两家协议共用
    String run(Map<String, Object> args) throws Exception;
}
```

`Tools` 收口成注册表：`registerTool`（重名报错）+ 两个出口
`toProviderTools()` / `execTool()`。文件工具五个实现住在 `FileTools`，
静态初始化时一次性注册。加第八个工具 = 写一个 `Tool` 实现 + 一行注册。

### 文件工具的确认策略

- `ls` / `read` / `glob`：只读，免确认——模型「看」世界的成本要低；
- `write` / `patch`：动手，展示 **diff 预览**后 `Confirm.confirm` 放行。

`patch` 的参数是 `hunks: [{old, new}]`：把每个片段中**唯一出现**的 old
替换成 new；出现 0 次或 2 次都直接报错让模型重试——宁可拒绝，不做猜测
性替换。

## 代码走读

### 两家协议，一套循环

看 `AnthropicProvider.toAnthropicMessages` 里两处与 OpenAI 适配器的
差异，体会 SPI 切面的价值：

1. **消息形态**：OpenAI 的工具结果是独立的 `role=tool` 消息（按
   `tool_call_id` 配对）；Anthropic 的 `tool_result` 是 user 消息里的
   content block——所以连续的工具结果要**合并进同一条 user 消息**；
2. **调用形态**：OpenAI 的 `tool_calls` 碎片按 index 聚合；Anthropic 的
   `tool_use` 是 content block，`id/name` 在 `content_block_start` 一次
   给全，参数 JSON 走 `input_json_delta` 碎片——两边碎片方式不同，但都
   被归一成同一种 `ToolCallDelta`，`Chat` 的聚合代码完全复用。

```java
// Anthropic：块级开始给 id + name，参数随后碎片化
if (toolUse.isPresent()) {
    pending = new StreamEvent.ToolCallDelta((int) start.index(),
            toolUse.get().id(), toolUse.get().name(), null);
}
// 参数碎片
var json = deltaEvent.delta().inputJson();
if (json.isPresent()) {
    pending = new StreamEvent.ToolCallDelta(index, null, null, json.get().partialJson());
}
```

`Providers.from(config)` 按 `PROVIDER` 分派（`openai-compat` | `anthropic`），
`Config` 缺谁的 key 提示谁。切一家模型 = 改 `.env` 一行，代码零改动。

### diff 预览：动手前先「演」一遍

write 是整文件覆盖，patch 是局部替换——两者落盘前都先把
`-` 旧文 / `+` 新文打给用户看（超 `MAX_DIFF_LINES = 100` 行截断），
确认后才写。这是「敢动手也兜得住」的最低配：用户永远先看见将要发生什么。

## 小结

- 七个工具收口成 `Tool` 接口 + 注册表，加工具成本降到一行；
- 只读免确认、动手先看 diff——工具按风险分级的雏形（Day 8 权限模型接棒）；
- AnthropicProvider 零改动 Chat 上线：tool_use / tool_result 的协议差异
  全部消化在适配器里，这就是 Day 1 立 SPI 的回报。

明天（Day 5）：历史超长怎么办——用模型摘要旧文，腾出上下文。

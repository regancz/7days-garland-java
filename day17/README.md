# Day 17：多模型路由

> 本目录是第 17 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day17
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

一个模型打天下不划算：压缩历史这种杂活用小模型就够，子 Agent 的分析用
中档模型，主对话才值得上旗舰。今天给 SPI 装**用途路由**——主对话 / 摘要 /
子 Agent 各走各的模型，没配的自动回落，路由模型掉链子时降级主模型。

## 最简实现

| 部件 | 干什么 |
|---|---|
| `ChatProvider.Purpose` | 请求用途三态：MAIN / SUMMARIZE / SUBAGENT |
| `Router` | 按用途选模型 + 未配置回落 + 零产出降级一次 |

## 代码走读

### 路由：用途从哪来

Chat 比谁都清楚自己在干嘛——压缩时传 `SUMMARIZE`、委派子任务时传
`SUBAGENT`、其余传 `MAIN`：

```java
Iterator<StreamEvent> events = provider.stream(history, tools, ChatProvider.Purpose.SUMMARIZE);
```

`Router` 拿用途换模型：SUMMARIZE→摘要模型、SUBAGENT→子模型、MAIN→主模型；
`GARLAND_MODEL_SUMMARY` / `GARLAND_MODEL_SUB` 没配就回落主模型。
底层适配器（OpenAICompat / Anthropic）完全不关心用途——路由是 SPI 上的一
层薄壳。

### 降级：只在「一个字都没吐」时重试

```java
if (current == null) {                 // 主选连流都没开出来
    fellBack = true;
    current = main.stream(...);        // 换主模型再来一次
}
```

关键约束是 `emitted` 标记：**已经产出过输出就绝不换模型重试**——半截重试
会让对话出现两段开头。失败越早越值得重试，已经开始说话就让它说完（或
把错误抛给上层）。

## 小结

- 用途是请求的元数据：SPI 带上它，路由才有依据；
- 回落与降级都发生在看不见的地方，Chat 与适配器零改动；
- 重试的前提是「没有输出」——幂等性决定容错边界。

明天（Day 18）：脱离终端——print / JSON 启动模式。

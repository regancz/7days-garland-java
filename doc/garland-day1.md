# Day 1：REPL + 流式多轮对话

> 本文是 [七天从零实现 Garland](https://github.com/garland/7days-garland)（MIT）
> Day 1 的 Java 复刻版教程。代码在 [`day1/`](../day1/)，可独立运行。

## 当日动机

Agent 的地基不是工具、不是规划，而是**能聊**：一行行读用户输入，把整段
对话历史带上请求，让模型的回答一段段流式吐出来——用户边看边等，而不是
盯着空白屏幕。今天只做这一件事，但把「怎么接模型」的口子留好，后面
每天的功能都从这个口子里长出来。

## 最简实现

四个部件，一百来行：

| 部件 | 干什么 |
|---|---|
| `Main` | REPL：读一行、发一句、流式打印、`exit` 退出 |
| `Chat` | 持有 history，维护「有来有回」的上下文 |
| `ChatProvider` + `OpenAICompatProvider` | 模型接入 SPI + 首个适配器 |
| `Config` | 读 `.env` / 环境变量，缺 key 友好退出 |

运行：

```bash
cd day1
cp ../.env.example .env   # 填 OPENAI_API_KEY（.env 读自运行目录，放 day1/ 下）
mvn -q compile exec:java
```

## 代码走读

### history：一切的中心

`Chat` 的全部状态就是一个消息列表：

```java
private final List<Message> history = new ArrayList<>();
```

`Message` 是本仓库自定义的统一消息模型（sealed interface + record），
Day 1 只有三种：`SystemMsg` / `UserMsg` / `AssistantMsg`。每轮对话把
用户输入和模型回答各追加一条，下一轮请求把整个列表带上——这就是「多轮」。

```java
public void streamReply(String userInput, Consumer<StreamEvent> out) {
    history.add(new Message.UserMsg(userInput));
    try {
        StringBuilder answer = new StringBuilder();
        Iterator<StreamEvent> events = provider.stream(history);
        while (events.hasNext()) {
            StreamEvent event = events.next();
            if (event instanceof StreamEvent.TextDelta text) {
                answer.append(text.text());
            }
            out.accept(event);
        }
        history.add(new Message.AssistantMsg(answer.toString()));
    } catch (RuntimeException e) {
        history.remove(history.size() - 1); // 回滚刚入队的用户消息
        throw e;
    }
}
```

注意 catch 里的**回滚**：请求失败时把刚入队的用户消息弹掉。这样
history 永远只有「有来有回」的完整对话，不会留下一条没有回答的提问
把后续轮次搅乱。错误向上抛，由 REPL 打印后继续下一轮。

### 流式：把增量搬上屏幕

模型的回答不是一次到达的，而是一段段 `TextDelta`。`Chat` 不关心增量
长什么样，把事件转发给 `out`（REPL 里负责着色打印），自己只负责把增量
攒成完整回答入 history。一轮结束时迭代器产出 `TurnDone`，REPL 换行收尾。

### SPI：为什么第一天就抽象

原作 Day 1 直接把 OpenAI 的消息类型当 history 用（「零转换」），代价是
之后想接别家协议就得动大手术。Java 版做了一处优化——**多 Provider 兼容**
——所以第一天就立下最小 SPI：

```java
public interface ChatProvider {
    String model();
    Iterator<StreamEvent> stream(List<Message> history);
}
```

- `Message` / `StreamEvent` 是内部统一模型，各家协议 ↔ 内部模型的映射
  收在适配器里；
- `OpenAICompatProvider` 是第一个适配器，借官方 openai-java SDK 打
  OpenAI 兼容接口——DeepSeek / Kimi / Ollama / Grok / OpenAI 都吃它；
- `Providers.from(config)` 按 `PROVIDER` 环境变量分派，`Chat` 全程
  不感知厂商。

Day 2 加工具调用时 SPI 只长两个增量（`ToolSpec` 参数、`ToolCallDelta`
事件）；Day 4 接入 Anthropic 原生协议时 `Chat` 一行不改——抽象的账
到那时一起算。

## 小结

- REPL + history + 流式输出 = 一个能聊的最小 agent；
- 失败回滚保证 history「有来有回」；
- Provider SPI 第一天就位：多兼容的成本摊在适配器里，而不是重写 `Chat`。

明天（Day 2）：让模型**动手**——工具调用循环。

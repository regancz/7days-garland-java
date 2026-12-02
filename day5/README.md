# Day 5：历史压缩

> 本目录是第 5 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day5
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

聊得久了 history 会无限膨胀：上下文窗口被旧对话塞满，模型开始「失忆」，
账单也越来越厚。今天给它装一条**自动瘦身**机制——历史太长时让模型把旧
对话摘要成一条要点，最近的几条原样保留。

## 最简实现

三个常量 + 一个方法：

```java
static final long MAX_HISTORY_CHARS = 4000;  // GARLAND_MAX_HISTORY 可调小
static final int KEEP_RECENT = 6;            // 最近 6 条不压
static final String COMPRESS_SYSTEM = "你是对话压缩器。…";
```

触发在 `streamReply` 入口：history 序列化总长超过阈值，就先压缩再干活：

```java
if (historySize() > MAX_HISTORY_CHARS) {
    try {
        int dropped = compactOldMessages();
        out.accept(new StreamEvent.TextDelta(dropped > 0
                ? "\n[历史压缩：" + dropped + " 条旧消息合并为 1 条摘要]\n"
                : "\n[历史压缩：模型未产出摘要，保留原历史]\n"));
    } catch (Exception e) {
        out.accept(new StreamEvent.TextDelta("\n[历史压缩失败：保留原历史]\n"));
    }
}
```

## 代码走读

### 压缩：一次「摘要问答」

```java
private int compactOldMessages() throws Exception {
    int split = history.size() - KEEP_RECENT;
    if (split <= 0) return 0;
    List<Message> old = List.copyOf(history.subList(0, split));
    List<Message> recent = List.copyOf(history.subList(split, history.size()));
    // 复用 Provider SPI 做一次普通问答（不用工具），拿到的文本就是摘要
    Iterator<StreamEvent> events = provider.stream(List.of(
            new Message.SystemMsg(COMPRESS_SYSTEM),
            new Message.UserMsg(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(old))),
            List.of());
    …
    history = [SystemMsg("【此前对话摘要】\n" + text)] + recent;
}
```

两个值得注意的点：

1. **SPI 零改动**——压缩就是一次不带工具的普通问答，`ChatProvider.stream`
   原样复用。Day 1 立抽象时没想着压缩，但「一次问答」的切面天然覆盖它；
2. **为什么保留最近 6 条**——刚发生的对话需要原样细节（文件路径、刚下的
   决定），久远的才值得变薄。摘要本身以 system 开头标注
   `【此前对话摘要】`，模型知道这是回忆而非现场。

### 三态降级：压缩永远不能弄坏对话

压缩是「用模型省上下文」，但模型可能不听话（不产出摘要）或直接失败
（网络抖动）。三条路都有明确出口：

| 情况 | 行为 | 提示 |
|---|---|---|
| 正常 | 旧消息 → 1 条摘要 | `[历史压缩：N 条旧消息合并为 1 条摘要]` |
| 模型没产出摘要 | **保留原历史** | `[历史压缩：模型未产出摘要，保留原历史]` |
| 异常 | **保留原历史** | `[历史压缩失败：保留原历史]` |

对话绝不能因为「省上下文」这个优化而中断——优化失败就放弃优化。

### /compact：手动挡

自动阈值之外留了手动命令 `/compact`（输出进 `tool` 色，一眼看出是系统
动作）：不等超长，随时把旧消息摘薄。历史不够长时会告诉你
「没有可压缩的旧消息」。

## 小结

- 压缩 = 触发阈值 + 保留近期 + 摘要问答 + 三态降级；
- 优化永远可放弃：任何一步失败都退回原历史，对话不中断；
- 复用 SPI 做摘要问答——好的抽象让新功能几乎免费。

明天（Day 6）：一个对话不够用——多会话与持久化。

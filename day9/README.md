# Day 9：任务规划器 + 子 Agent 拆分

> 本目录是第 9 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day9
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

一句话需求背后往往是五六步活：改代码、跑验证、补文档……模型一竿子
做到底容易丢三落四。今天给它装**规划与委派**：`todo_write` 维护任务
清单、逐项推进；`delegate_task` 把边界清楚的子任务丢给隔离上下文的
子 Agent，串行取回结果。

## 最简实现

| 部件 | 干什么 |
|---|---|
| `Todos` | TODO 状态机 + `todo_write` / `delegate_task` 两个工具 |
| `Chat.delegate(task)` | 子 Agent：独立上下文一次问答 |
| `Chat.AGENT_SYSTEM` | 每次请求前置的规划纪律（不入 history） |

## 代码走读

### 子 Agent = 一次隔离的问答

```java
public String delegate(String task) {
    Iterator<StreamEvent> events = provider.stream(List.of(
            new Message.SystemMsg(SUB_AGENT_SYSTEM),   // "你是子 Agent。只完成给定子任务…"
            new Message.UserMsg(task)), List.of());    // 不带主历史、不带工具
    …
}
```

「隔离」的全部含义就在这个消息列表里：子 Agent 看不见主对话的上下文，
也拿不到工具——它只做一件事：把子任务想清楚，返回一段可直接使用的结果。
多个子任务**串行**委派（模型逐个调用 `delegate_task`），简单 pipeline
不上并发。

### TODO 的三条纪律

`todo_write` 每次写入**完整清单**（不做增量补丁），校验三条：

1. 内容非空、状态 ∈ pending / in_progress / completed；
2. 同一时间**只允许一个 in_progress**——强迫聚焦；
3. 写入成功立刻 `onChange()` 刷 TUI 面板，进度实时可见。

面板加了「──── TODO ────」区（和「根目录」行——哪个根目录里干活，
一望即知），`/todos` 命令随时查看 `[>]` 进行中 / `[ ]` 待办 / `[x]` 完成。

### AGENT_SYSTEM：每请求前置，不进 history

规划纪律写进 system 提示，**每次请求临时前置**而不是塞进 history——
压缩摘要里不会混入指令文本，切换会话也不会把指令存进 sessions.json。
（有的实现会在委派后用 `tool_choice` 强制模型更新 TODO；我们不强推
——SPI 无 tool_choice 且新模型拒绝强制调用，靠系统提示约束。）

## 小结

- 规划 = 全量清单 + 单一 in_progress + 实时刷面板；
- 委派 = 隔离上下文的一次问答，串行就是最简单的 pipeline；
- 系统提示前置而不入 history——指令和记忆要分家。

明天（Day 10）：项目指令与长期记忆——AGENTS.md 注入 + 可检索 memory。

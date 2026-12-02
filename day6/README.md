# Day 6：多会话 + 会话持久化

> 本目录是第 6 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day6
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

一个聊天窗口只能聊一件事：改代码的对话和问问题的对话搅在一起，history
互相污染；退出进程，全部对话烟消云散。今天两件事：**多会话**（内存里开
多个对话、随时切换）与**持久化**（落盘 `.garland/sessions.json`，退出
自动保存，回来一键恢复）。

## 最简实现

| 部件 | 干什么 |
|---|---|
| `Sessions` | 会话集合：`create / open / list / dump / restore` |
| `Storage` | 落盘/读档 `.garland/sessions.json` |
| `Chat.exportHistory()/importHistory()` | 切换时把对话引出 / 灌回 |
| `Main` 命令 | `/new /sessions /open /save /load`，退出自动保存 |

## 代码走读

### 切换的本质：换掉 history

`Chat` 从始至终只有一份 `history`，多会话不是让 Chat 变多，而是把
history **寄存**到会话集合里：

```java
case "/open" -> {
    List<Message> messages = sessions.open(id, chat.exportHistory()); // 交出旧的
    chat.importHistory(messages);                                     // 接管新的
    …
}
```

`Sessions.open` 的纪律：先把当前对话写回集合，再取出目标会话——任何时刻
集合里存的都是「最近一次离开时」的状态，切换不丢字。

### 持久化：一个 JSON 文件

```json
{
  "current": "a1b2c3d4",
  "sessions": {
    "a1b2c3d4": [ {"type": "user", "text": "…"}, {"type": "assistant", …} ],
    "bugfix":   [ … ]
  }
}
```

两个实现细节值得说：

1. **消息多态标注**——`Message` 是 sealed 接口的四个 record，落盘后都是
   `{"text": …}` 形态，`SystemMsg` 和 `UserMsg` 根本分不清。所以
   `Message` 上加了 Jackson 多态标注（`type` 字段），读档才能还原成
   正确的类型。序列化这件事，第一天就该想到；
2. **`default` 会话的告别**——初始会话叫 `default`，退出存档前
   `nameDefault` 给它取个随机 8 位名再落盘：存档里不留占位名，还会贴心
   提示「重启后可用 /open <id> 打开」。

### 损坏的存档不能崩程序

`/load` 的错误面分三档：文件不存在（「会话存档不存在」）、JSON 损坏
（「会话存档损坏」）、结构不对（`restore` 报「存档不是有效的多会话数据」）。
全部走 `读取失败：…` 提示，REPL 继续跑——存档只是优化，永远不能让对话
本身崩掉（和 Day 5 压缩的三态降级同一个哲学）。

## 小结

- 多会话 = history 的寄存与换入换出，`export/import` 一对方法就够；
- 持久化 = 一个 JSON 文件 + 消息多态标注 + 退出自动保存；
- 错误分档提示、绝不崩——保护性降级贯穿每一天。

明天（Day 7）：告别「黑底白字」——轻量 TUI 与用量显示。

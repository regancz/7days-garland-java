# Day 23：Checkpoints——会话时间旅行

> 本目录是第 23 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day23
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

Day 8 的 `/undo` 管文件（一次写入的后悔药），但对话历史走错了方向没有
回头路。今天给会话拍照：`/checkpoint` 随时存快照，`/restore` 回到任意
一拍——实验性操作前先存档，试错的成本就归零了。

## 最简实现

```java
Checkpoint(String id, String name, String savedAt, List<Message> messages)
// .garland/checkpoints.json：快照列表，最多留 20 份
/checkpoint [名字]   → Checkpoints.save(chat.exportHistory(), …)
/restore <id>        → chat.importHistory(Checkpoints.restore(id))
```

## 代码走读

### 拍照 = 整份历史进 JSON

快照就是 `exportHistory()` 的深拷贝落盘——Message 早在 Day 6 就有 Jackson
多态标注，序列化一路绿灯。恢复用 `importHistory` 整体灌回，**先整体验收
再换状态**（和 Sessions.restore 同一个纪律）：坏档报错、一毫秒都不污染
当前对话。

### 两种后悔药的分工

| | /undo（Day 8） | /restore（Day 23） |
|---|---|---|
| 管什么 | 文件内容 | 对话历史 |
| 粒度 | 最近一次写入 | 任意快照点 |
| 语义 | 即时反悔 | 时间旅行 |

快照上限 20 份、超限丢最旧——回滚能力要有，磁盘不能被历史吃胖。

## 小结

- 快照 = 历史的深拷贝 + 按 id 寻回；
- 恢复先验收后切换——坏档永远伤不到当前状态；
- undo 管文件、restore 管会话，两种后悔药各司其职。

明天（Day 24）：改完就验——验证回路。

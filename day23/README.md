# Day 23：Checkpoints 会话快照

> 本目录是第 23 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day23.md`](../doc/garland-day23.md)。

## 运行

```bash
cd day23
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- /checkpoint [名字] 随时给对话拍照
- /restore <id> 时间旅行回到任意快照
- 坏档报错不崩；快照上限 20 份

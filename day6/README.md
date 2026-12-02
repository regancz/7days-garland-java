# Day 6：多会话 + 会话持久化

> 本目录是第 6 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day6.md`](../doc/garland-day6.md)。

## 运行

```bash
cd day6
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- /new /sessions /open 内存多会话
- /save /load 持久化到 .garland/sessions.json，退出自动保存
- Message 加 Jackson 多态标注（存得下、读得回）

# Day 25：评测回路

> 本目录是第 25 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day25.md`](../doc/garland-day25.md)。

## 运行

```bash
cd day25
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- evals/*.json 用例（prompt + 期望关键词）
- /eval 跑批出 n/m 通过率，改动有数字背书
- 无痕跑批：结束恢复原对话

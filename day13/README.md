# Day 13：记忆升级（BM25 + 自动唤起）

> 本目录是第 13 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day13.md`](../doc/garland-day13.md)。

## 运行

```bash
cd day13
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 记忆按窗口切块 + BM25 打分（长条目精确到段）
- 中文 bigram 分词，零依赖
- 每轮提问自动唤起相关记忆（标注「可能有噪声」）

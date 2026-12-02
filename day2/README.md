# Day 2：工具调用循环

> 本目录是第 2 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day2.md`](../doc/garland-day2.md)。

## 运行

```bash
cd day2
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 工具调用循环：模型要调 → 执行 → 结果回传 → 继续
- tool_calls 流式碎片聚合（缺 id 补位、名增量拼接）
- MAX_TOOL_TURNS=5 兜底 + 出错回滚 history

# Day 9：任务规划器 + 子 Agent 拆分

> 本目录是第 9 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day9.md`](../doc/garland-day9.md)。

## 运行

```bash
cd day9
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- todo_write 维护任务清单（单一 in_progress 纪律）
- delegate_task：隔离上下文的子 Agent 串行委派
- AGENT_SYSTEM 规划纪律每请求前置

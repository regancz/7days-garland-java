# Day 10：项目指令 + 可检索长期记忆

> 本目录是第 10 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day10.md`](../doc/garland-day10.md)。

## 运行

```bash
cd day10
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 项目根 AGENTS.md 全量注入 system prompt
- 长期记忆 memory_write / memory_search（.garland/memory.json）
- 面板记忆计数 + /memory 查看

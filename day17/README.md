# Day 17：多模型路由

> 本目录是第 17 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day17.md`](../doc/garland-day17.md)。

## 运行

```bash
cd day17
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 请求带 Purpose（主对话 / 摘要 / 子 Agent），按用途选模型
- GARLAND_MODEL_SUMMARY / GARLAND_MODEL_SUB 缺省回落主模型
- 路由模型零产出失败时降级主模型一次

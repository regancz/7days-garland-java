# Day 21：并行子代理

> 本目录是第 21 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day21.md`](../doc/garland-day21.md)。

## 运行

```bash
cd day21
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- delegate_parallel：互不依赖子任务并行铺开
- 结果按输入顺序汇总，单任务失败只标注
- 并行度 4——并行的是等待，不是算力

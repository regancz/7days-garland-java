# Day 26：命令沙箱

> 本目录是第 26 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day26.md`](../doc/garland-day26.md)。

## 运行

```bash
cd day26
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- run_shell 命令前缀三层策略：deny / ask / allow
- 危险前缀（rm -rf、sudo…）连问都不问直接拒
- .garland/sandbox.json 可覆盖规则；deny 优先于 allow

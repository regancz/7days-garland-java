# Day 22：Git 工具组

> 本目录是第 22 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day22.md`](../doc/garland-day22.md)。

## 运行

```bash
cd day22
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- git_status / git_diff / git_log（免问）、git_commit（ask）
- git -C 权限根执行，输出截断
- 空改动不制造提交

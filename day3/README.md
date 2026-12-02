# Day 3：Shell 执行工具

> 本目录是第 3 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day3.md`](../doc/garland-day3.md)。

## 运行

```bash
cd day3
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- run_shell：bash -c 执行命令
- 三件套防御：执行前确认 / 10s 超时杀进程 / 2000 字符截断
- 确认逻辑独立成函数（Day 8 权限模型的替换点）

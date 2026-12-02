# Day 16：插件框架 + Web 对话

> 本目录是第 16 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day16.md`](../doc/garland-day16.md)。

## 运行

```bash
cd day16
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- Plugin SPI：命令 + 工具 + 生命周期钩子（ServiceLoader drop-in）
- web 插件：HTTP + SSE 复用完整对话循环
- echo 插件演示；插件异常隔离不连坐

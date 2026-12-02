# Day 18：Headless——print / json 模式

> 本目录是第 18 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day18.md`](../doc/garland-day18.md)。

## 运行

```bash
cd day18
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- print：管道一问一答（stdout 纯回答，进度走 stderr）
- json：一行一个事件（text/tool/usage/done/error）
- 非交互 ask=拒绝；退出码 0/1 给脚本

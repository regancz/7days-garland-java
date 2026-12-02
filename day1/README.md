# Day 1：REPL + 流式多轮对话

> 本目录是第 1 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day1.md`](../doc/garland-day1.md)。

## 运行

```bash
cd day1
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 多轮对话 REPL（流式输出、exit 退出）
- Provider SPI 雏形：内部消息模型（Message/StreamEvent）+ OpenAICompat 适配器
- Config 读 .env / 环境变量，缺 key 友好退出

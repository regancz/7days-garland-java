# Day 7：轻量 TUI + 用量显示

> 本目录是第 7 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day7.md`](../doc/garland-day7.md)。
> ⚠️ 本目录需要真实终端（TTY）运行。

## 运行

```bash
cd day7
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 双栏 TUI：消息流 + 用量面板（alt-screen 整帧重绘）
- SPI 新事件 UsageUpdate：本轮 / 累计 tokens 实时显示
- 中文宽度对齐 + 转录封顶；需真实终端

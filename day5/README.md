# Day 5：历史压缩

> 本目录是第 5 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day5.md`](../doc/garland-day5.md)。

## 运行

```bash
cd day5
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- history 超 4000 字符自动摘要旧消息（保留最近 6 条）
- 压缩复用 SPI 做一次问答，零改动
- 三态降级：压成 / 没摘要 / 异常都保留原历史

# Day 12：代码搜索 + Web 抓取

> 本目录是第 12 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day12.md`](../doc/garland-day12.md)。

## 运行

```bash
cd day12
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- search：ripgrep 风格内容检索（跳过构建产物/隐藏/二进制）
- fetch：网页转纯文本（限 http/https、ask 确认、15s 超时）
- HTML→文本的最小实现

# Day 8：权限模型 + 目录隔离 + 敏感信息 + /undo

> 本目录是第 8 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day8.md`](../doc/garland-day8.md)。

## 运行

```bash
cd day8
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 工具级策略 ask / allow / deny（.garland/Garland.json）
- safePath 目录隔离（挡 ..、绝对路径、符号链接）+ KEY 类敏感值脱敏
- /undo 单步撤销最近一次写入

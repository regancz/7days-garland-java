# Day 4：文件工具 + Tool 收口

> 本目录是第 4 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day4.md`](../doc/garland-day4.md)。

## 运行

```bash
cd day4
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- 文件五件：ls / read / glob（免确认）、write / patch（diff 预览 + 确认）
- 统一 Tool 接口 + 注册表，加工具成本一行
- AnthropicProvider 落地——多 Provider 兼容首次收账

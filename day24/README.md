# Day 24：验证回路

> 本目录是第 24 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day24.md`](../doc/garland-day24.md)。

## 运行

```bash
cd day24
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- verify 工具：跑构建/测试，结构化「通过/失败 + 错误尾部」
- 60s 超时、尾部 1500 字符——错误都在最后
- AGENT_SYSTEM 加「改完自验」纪律

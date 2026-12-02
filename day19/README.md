# Day 19：RPC 与薄 SDK

> 本目录是第 19 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day19.md`](../doc/garland-day19.md)。

## 运行

```bash
cd day19
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- POST /rpc JSON-RPC 2.0：chat / status
- busy 守卫防重入 + 线程池生命周期
- GarlandClient 薄 SDK：拼信封、发 HTTP、拆结果

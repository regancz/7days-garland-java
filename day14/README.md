# Day 14：轻 RAG 知识库

> 本目录是第 14 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day14.md`](../doc/garland-day14.md)。

## 运行

```bash
cd day14
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- rag_add 采集网页/文件：全文走内部通道、不占上下文
- 800 字符切块 + BM25 检索带《标题》第 N 段来源
- /rag 离线建库与总览

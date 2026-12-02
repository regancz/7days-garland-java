# Day 27：打包分发

> 本目录是第 27 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day27.md`](../doc/garland-day27.md)。

## 运行

```bash
cd day27
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- packages/<名>/garlandpack.json：提示词模板 + 技能目录
- /prompt <键> 展开模板发进对话，/packages 查看
- 坏包隔离；包内技能走同一注册路径

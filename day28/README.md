# Day 28：统一启动器与能力总览

> 本目录是第 28 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day28.md`](../doc/garland-day28.md)。

## 运行

```bash
cd day28
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- geekagent→garland 统一入口：tui / web / print / json / rpc / eval
- --help / --version；eval 模式退出码给 CI
- /capabilities 能力总览；收官全景表见教程

`mvn -q compile exec:java -Dexec.args="--help"` 查看全部启动形态。

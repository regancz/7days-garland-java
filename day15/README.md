# Day 15：MCP 接入

> 本目录是第 15 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day15.md`](../doc/garland-day15.md)。

## 运行

```bash
cd day15
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- .garland/mcp.json 声明 server，spawn 子进程 stdio JSON-RPC
- initialize 握手 → tools/list → mcp_<服务>_<工具> 注册
- 外部工具默认 ask；10s 超时 + 死亡标记；附 DemoServer

MCP 接入示例配置见 [`.garland/mcp.json.example`](.garland/mcp.json.example)。

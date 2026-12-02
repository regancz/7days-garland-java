# Day 20：Plan 模式

> 本目录是第 20 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day20.md`](../doc/garland-day20.md)。

## 运行

```bash
cd day20
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- /plan 进入规划模式：工具收敛为只读白名单
- system prompt 挂规划纪律：产出计划待确认
- 退出恢复原可见性快照（可逆切换）

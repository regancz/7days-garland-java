# Day 11：技能系统

> 本目录是第 11 天的可运行快照（前一日全量 + 当日增量，可单独拷走运行）。
> 完整教程见 [`doc/garland-day11.md`](../doc/garland-day11.md)。

## 运行

```bash
cd day11
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 今日新增

- skills/<名>/SKILL.md：场景指令 + 工具白名单
- /use /unuse 按需挂载，工具可见性收敛
- 技能自带工具预编译注册 + Tools.gated 闸门

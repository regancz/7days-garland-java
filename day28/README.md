# Day 28：收官——统一启动器与能力总览

> 本目录是第 28 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

> `mvn -q compile exec:java -Dexec.args="--help"` 查看全部启动形态。

## 运行

```bash
cd day28
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

28 天攒下一个五脏俱全的 Agent，但入口散在各处：TUI 一个跑法、web 一个
参数、eval 又是一套。今天收口成**一个启动器**：`garland [模式]`，
`--help` 一张用法表，`/capabilities` 一张能力清单——收官之作不加新能力，
只让已有能力变得好找、好用。

## 最简实现

```bash
garland                 # TUI 双栏界面
garland web 8787        # Web 对话（SSE）
garland print "问题"    # 管道一问一答
garland json "问题"     # 事件流
garland rpc 8788        # JSON-RPC 服务
garland eval daily      # 跑评测，全过退出码 0（CI 友好）
garland --help          # 全部用法
```

`eval` 模式是今天唯一的新面孔——评测批处理成为一等启动形态，退出码
直接给 CI 用：**评测不过，流水线红**。

## 代码走读

### /capabilities：给未来自己的地图

```
Garland 能力总览：
  对话     流式多轮 / 工具调用循环 / 历史压缩
  路由     多模型（主/摘要/子 Agent，失败降级）
  工具     N 个已注册（文件/shell/search/fetch/git/verify/…）
  安全     权限 + 目录隔离 + 敏感脱敏 + 命令沙箱 + /undo
  …
```

能力清单不是文档装饰——它是**运行时事实的自述**（工具数从注册表数出来）。
隔半年回来加功能，先看这张图再决定往哪加。

## 全系列回顾

| 阶段 | 天 | 主题 |
|---|---|---|
| A 地基 | 1–4 | 能聊、能动手：REPL → 工具循环 → shell → 文件 + 多 Provider |
| B 上下文 | 5–7 | 压缩、多会话、TUI + 用量 |
| C 安全 | 8 | 权限 / 隔离 / 脱敏 / 撤销 |
| D 能力 | 9–12 | TODO + 子代理、指令 + 记忆、技能、搜索 + 抓取 |
| E 记忆 | 13–14 | BM25 + 自动唤起、轻 RAG |
| F 生态 | 15–16 | MCP、插件 + Web |
| G 形态 | 17–19 | 多模型路由、Headless、RPC/SDK |
| H 协作 | 20–24 | Plan、并行子代理、Git、Checkpoints、验证回路 |
| I 生产 | 25–28 | 评测、沙箱、能力包、统一启动器 |

二十八天，从一行 `You ›` 到一个可脚本化、可嵌入、可评测、可分享的
Agent 底座。所有代码保持同一个信条：**每天只加一件事，永远最简实现**。

——全系列完——

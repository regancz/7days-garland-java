# 7days-garland-java

「7 天从零实现 Garland」系列的 Java 复刻：每天一个可独立运行的
agent/harness 快照，从 REPL 流式对话一路做到工具调用、权限、记忆、
MCP 与插件。永远是最简单的实现，代码即教材。

> **出处**：本仓库是 [garland/7days-garland](https://github.com/garland/7days-garland)
> （MIT，Copyright (c) 2020 Dai Jie）的 Java 语言复刻，行为与日更结构对齐原作，
> 并做一处优化：模型接入层提供多家兼容（Provider SPI）。
> SPI 设计参考 LangChain4j / Spring AI / Vercel AI SDK / litellm（仅借设计，不抄代码）。

## 运行

```bash
cd dayN
cp ../.env.example .env   # 填入你的 API Key（.env 放在运行目录，勿放仓库根）
mvn -q compile exec:java
```

- `PROVIDER=openai-compat`：走 OpenAI 兼容接口（DeepSeek / Kimi / Ollama / Grok / OpenAI），
  用 `OPENAI_BASE_URL` / `OPENAI_API_KEY` / `OPENAI_MODEL`。
- `PROVIDER=anthropic`：走 Anthropic 原生接口，用 `ANTHROPIC_API_KEY` / `ANTHROPIC_MODEL`。

## 每日计划

| Day | 功能 | Java 版增量 |
|---|---|---|
| 1 | REPL + 流式多轮对话 | Provider SPI 雏形（内部消息模型 + OpenAICompat 适配器） |
| 2 | 工具调用循环 | SPI 扩 tool_calls 映射（碎片聚合 / 容错） |
| 3 | Shell 执行工具 | — |
| 4 | 文件工具 + Tool 收口 | AnthropicProvider（多 Provider 兼容） |
| 5 | 历史压缩 | 压缩问答复用 SPI（零改动） |
| 6 | 多会话 + 会话持久化 | Message Jackson 多态标注 |
| 7 | 轻量 TUI + 用量显示 | SPI 扩 UsageUpdate（JLine3 + 手绘双栏） |
| 8 | 权限模型 + 目录隔离 + 敏感信息 + /undo | Confirm 收口进 Permissions 闸门 |
| 9 | 任务规划器 + 子 Agent 拆分 | 子 Agent = 隔离上下文一次问答 |
| 10 | 项目指令 + 可检索长期记忆 | — |
| 11 | 技能系统 | 技能自带工具预编译注册 + Tools.gated 闸门 |
| 12 | 代码搜索 + Web 抓取 | — |
| 13 | 记忆升级（BM25 + 自动唤起） | Bm25 独立成类（Day 14 复用） |
| 14 | 轻 RAG 知识库 | — |
| 15 | MCP 接入 | — |
| 16 | 插件框架 + Web 对话 | Plugin SPI + ServiceLoader drop-in + headless TUI |

Day 1–16 全部完成（对齐原作已发布的全部日更）。

## MCP 快速上手（Day 15/16）

把 `dayN/.garland/mcp.json.example` 复制为 `dayN/.garland/mcp.json`，
按本机 classpath 填好 `args`（`mvn dependency:build-classpath` 可生成），
启动即自动接入 server 的工具（默认 ask 确认，`/mcp` 查看状态）。

## 教程正文

每天一篇，见 [`doc/`](doc/)：`garland-dayN.md`（当日动机 → 最简实现 →
代码走读 → 小结）。

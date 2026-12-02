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

Day 8+（权限、TODO、记忆、技能、RAG、MCP、插件）陆续补齐。

## 教程正文

每天一篇，见 [`doc/`](doc/)：`garland-dayN.md`（当日动机 → 最简实现 →
代码走读 → 小结）。

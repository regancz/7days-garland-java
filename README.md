# 7days-garland-java

**Garland**——从零实现的 Java 版 Agent / Harness 教程：每天一个能力的最简
实现、每天一份可独立运行的快照，从 REPL 流式对话一路做到工具调用、权限、
记忆、RAG、MCP、插件、评测与打包分发。永远是最简单的实现，代码即教材。
模型接入层提供多家兼容（Provider SPI），可自由切换 OpenAI 兼容系与 Anthropic。

## 运行

```bash
cd day28                 # 或任意 dayN
cp ../.env.example .env  # 填入你的 API Key（.env 放在运行目录，勿放仓库根）
mvn -q compile exec:java
```

- `PROVIDER=openai-compat`：走 OpenAI 兼容接口（DeepSeek / Kimi / Ollama / Grok / OpenAI），
  用 `OPENAI_BASE_URL` / `OPENAI_API_KEY` / `OPENAI_MODEL`。
- `PROVIDER=anthropic`：走 Anthropic 原生接口，用 `ANTHROPIC_API_KEY` / `ANTHROPIC_MODEL`。

**六种启动形态**（Day 28 起统一入口，`exec:java --help` 看全部）：

```bash
mvn -q compile exec:java                               # TUI 双栏界面（需真实终端）
mvn -q compile exec:java -Dexec.args="web 8787"         # Web 对话（SSE）
mvn -q compile exec:java -Dexec.args="print 问题"       # 管道一问一答
mvn -q compile exec:java -Dexec.args="json 问题"        # 一行一个 JSON 事件
mvn -q compile exec:java -Dexec.args="rpc 8788"         # JSON-RPC 服务
mvn -q compile exec:java -Dexec.args="eval"             # 跑评测用例（CI 友好，全过退出码 0）
```

评测用例在 `evals/*.json`（[{prompt, expect}]），可分享的能力包在
`packages/`（提示词模板 + 技能，`/prompt <键>` 展开、`/packages` 查看）。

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
| 17 | 多模型路由 | SPI 加 Purpose 通道 + 零产出降级 |
| 18 | Headless（print / json） | 输出契约 + 退出码；TurnDone 转发修复 |
| 19 | RPC 与薄 SDK | JSON-RPC + busy 守卫 + 生命周期 |
| 20 | Plan 模式 | 只读收敛 + 规划纪律 + 可逆切换 |
| 21 | 并行子代理 | delegate_parallel（顺序汇总 / 失败标注） |
| 22 | Git 工具组 | status/diff/log + ask 型 commit |
| 23 | Checkpoints | 会话快照时间旅行 |
| 24 | 验证回路 | verify 工具 + 改完自验纪律 |
| 25 | 评测回路 | evals 跑批 + 无痕执行 |
| 26 | 命令沙箱 | 前缀三层策略 deny/ask/allow |
| 27 | 打包分发 | garlandpack 清单 + 提示词模板 + 包内技能 |
| 28 | 统一启动器 | tui/web/print/json/rpc/eval + /capabilities |

Day 1–28 全部完成。

## MCP 快速上手（Day 15/16）

把 `day15+/.garland/mcp.json.example` 复制为同目录的 `mcp.json`，
按本机 classpath 填好 `args`（`mvn dependency:build-classpath` 可生成），
启动即自动接入 server 的工具（默认 ask 确认，`/mcp` 查看状态）。

## 教程正文

每天一篇，见 [`doc/`](doc/)：`garland-dayN.md`（当日动机 → 最简实现 →
代码走读 → 小结）；每天的快照目录里也有一份 `dayN/README.md` 速览
（运行命令 + 当日新增），点进任意目录即可上手。

# Day 10：项目指令 + 可检索长期记忆

> 本目录是第 10 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day10
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

模型每次重启都像失忆：项目约定要重讲、用户偏好要重说。今天两件事：
**项目指令**（根目录 `AGENTS.md` 全量注入 system prompt）与**长期记忆**
（跨会话的事实库，可写可搜）。

## 最简实现

| 部件 | 干什么 |
|---|---|
| `Instructions` | 读根目录 `AGENTS.md`，缺失返回空 |
| `Memory` | `.garland/memory.json` 字符串数组 + `memory_write` / `memory_search` |

## 代码走读

### 指令注入：临时前置，不入 history

```java
messages.add(new Message.SystemMsg(
        AGENT_SYSTEM + "\n\n项目指令（AGENTS.md）：\n" + (instructions.isEmpty() ? "暂无" : instructions)));
```

和 Day 9 的 AGENT_SYSTEM 同一个待遇：**每请求前置、不进 history**——
指令不会被压缩摘要搅浑，也不会存进 sessions.json。没有 AGENTS.md 就
注入「暂无」，格式恒定。

### 记忆：一个字符串数组就够

```json
["用户偏好中文回复", "博客使用第一人称"]
```

- `memory_write`：**去重**后追加、落盘、刷面板；提示词明确「只记跨会话
  事实，不记临时进度」——记忆的信噪比靠提示词守；
- `memory_search`：空格分隔关键词，按**命中个数**打分取前 10——不是
  向量检索也能顶用（Day 13 会升级成 BM25）；
- `loadMemory`：文件缺失 = 零记忆；格式不对直接报错（`memory.json 必须是
  字符串数组`），宁可拒绝加载也不猜。

面板加「记忆 N 条」行，`/memory` 随时看全量。

## 小结

- 指令和历史分家：system 前置、history 纯对话；
- 记忆 = 数组 + 去重写 + 关键词搜——最小可行的记忆已经能干活；
- 损坏文件宁拒不猜，和 Day 5/6 的降级哲学一脉相承。

明天（Day 11）：技能系统——按需加载的 prompt + 工具组合。

# Day 11：技能系统

> 本目录是第 11 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day11
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

系统提示越写越长，各种场景的指令互相打架。今天引入**技能**：
`skills/<name>/SKILL.md` = 一段场景指令 + 一组工具，`/use` 按需加载、
`/unuse` 随手卸载——不干活的时候，一个字的额外提示都不占。

## 最简实现

```text
skills/
├── code-review/   SKILL.md（审查流程指令 + 白名单 read/glob + 自带 git_diff）
└── explore/       SKILL.md（只读浏览指令 + 白名单 ls/glob/read）
```

| 机制 | 干什么 |
|---|---|
| SKILL.md 头部 | `description` + `tools:` 白名单（收敛模型可见工具） |
| 技能自带工具 | 预编译 `Tool` 类按技能名注册（加载挂上、卸载摘下） |
| `Chat.setSkillInstructions` | 技能指令拼进 system prompt（`技能指令：\n…`） |

## 代码走读

### 三层 system prompt

```java
AGENT_SYSTEM            // 任务基石（Day 9/10）
+ 项目指令（AGENTS.md）  // 这个仓库的约定（Day 10）
+ 技能指令：…            // 当前场景的流程（Day 11）
```

指令分层、逐级具体，全部**请求级前置**（不入 history）——卸载技能 = 一行
`setSkillInstructions("")`，不留痕。

### 工具收敛：让模型「看不见」危险

`/use explore` 后 `toProviderTools()` 只吐出白名单里的三个工具——模型的
工具表里根本没有 run_shell / write，想越界都没得选。技能自带工具同时
注册进注册表（默认 `ask` 策略，用户可在 Garland.json 放宽），`/unuse`
时一并摘除。**可见性收敛 + 策略闸门**是两道独立的防线。

### Java 的取舍：预编译工具

动态语言的实现可以在运行时 `import()` 技能目录里的工具文件；Java 没有等价的
热加载，所以自带工具是**预编译的 Tool 类、按技能名注册**：

```java
Map.of("code-review", List.of(new GitDiffTool()))
```

`git_diff` 也就几十行（`git diff HEAD` + 摘要 + 截断）。真正的「drop-in
加载外部工具」留给 Day 16 的插件系统（URLClassLoader）——每天只做一件事。

## 小结

- 技能 = 场景指令 + 工具白名单 + 自带工具，按需挂载；
- 可见性收敛和权限策略是两道独立防线；
- 缺什么能力就明说缺什么（热加载），明天再补，不假装。

明天（Day 12）：走出仓库——代码搜索与网页抓取。

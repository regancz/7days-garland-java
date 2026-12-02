# Day 27：打包分发——把能力打包带走

> 本目录是第 27 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day27
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

提示词模板、技能——攒了一堆好东西，换台机器就要重配一遍。今天给它们
一个**可分享的容器**：`packages/<名>/` 一个目录装下模板与技能，
拷走目录就是带走能力。

## 最简实现

```text
packages/hello/
├── garlandpack.json          { name, description, prompts: {greet: "…"}, skills: ["greeter"] }
└── skills/greeter/SKILL.md
```

```
/packages           → 列出能力包与可用模板
/prompt greet       → 把模板文本发进对话
```

## 代码走读

### garlandpack.json：一张清单管全部

包的全部元数据就一个 JSON：名称、描述、提示词模板（键→文本）、技能
目录名。装载时模板**扁平化注册**——`greet` 和 `hello.greet` 都能引用
（裸键先到先得，跨包冲突时用限定键消歧）；包内 SKILL.md 走和本地技能
完全相同的解析与注册路径，没有第二套机制。

### 隔离失败

每个包独立 try/catch：一个坏包（清单非法、技能缺失）只打一行
「装载失败」，不拖垮其他包——和 MCP server、插件的容错同一个纪律：
**生态组件永远不许连坐**。

## 小结

- 能力包 = 目录 + 清单，拷走即分享；
- 模板双键引用（裸键 / 包名.键），简单且可消歧；
- 装载隔离：坏包只伤自己。

明天（Day 28，收官）：统一启动器与能力总览。

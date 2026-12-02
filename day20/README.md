# Day 20：Plan 模式——动手之前先想清楚

> 本目录是第 20 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day20
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

Agent 最贵的错误不是慢，是**方向错**——吭哧改了二十个文件才发现理解
偏差。今天加 Plan 模式：`/plan` 进入后工具收敛为只读、系统提示换成
「只分析不动手」，产出一份可执行计划等你确认，再切回执行。

## 最简实现

```java
public static void enter(Chat chat) {
    active = true;
    Tools.setVisibleTools(List.of("ls", "read", "glob", "search", "memory_search")); // 只读白名单
    chat.setPlanInstructions(PLAN_PROMPT);   // "只分析、不动手……输出可执行计划"
}
```

## 代码走读

### 收敛工具 > 叮嘱模型

告诉模型「别乱动」不如**让它看不见动的工具**：进入规划模式后
`run_shell` / `write` / `patch` 根本不出现在工具表里——模型连选错的机会都
没有。可见性收敛（Day 11 技能白名单的同一机制）在这里第二次派上用场。

### 纪律走 system prompt，退出即摘

规划纪律和技能指令同一个待遇：请求级拼进 system prompt，不进 history——
`/plan` 退出后一行 `setPlanInstructions("")` 就干净了，不会有一句「只读」
的旧指令缠着后续的执行轮。冒烟专门验证了这点：退出后再发问，system 里
不应再出现「规划模式」。

## 小结

- Plan 模式 = 只读工具面 + 规划纪律 + 可逆切换；
- 收敛可见性比嘱咐可靠——让模型「做不到」比「不许做」稳；
- 状态类指令请求级注入、用完即摘——不留历史包袱。

明天（Day 21）：一个人干不完的活——并行子代理。

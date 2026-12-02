# Day 26：命令沙箱——再上一道闸

> 本目录是第 26 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day26
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

权限模型管「这个工具要不要问人」，但 run_shell 一条命令能干的坏事
太多了——`rm -rf` 和 `ls` 不该享受同一待遇。今天在命令粒度上再切一刀：
**前缀三层策略** deny / ask / allow，危险命令连问都不问直接拒。

## 最简实现

```java
Sandbox.check(command) →
  DENY   命中危险前缀（rm -rf / sudo / mkfs / shutdown…）：直接拒绝
  ALLOW  命中白名单（sandbox.json 配置）：免问直跑
  ASK    其余：照旧问人
```

## 代码走读

### 三层的顺序就是信任的顺序

```java
for (pattern : denyPatterns)  if (startsWith) return DENY;    // 先否决
for (pattern : allowPatterns) if (startsWith) return ALLOW;   // 再放行
return ASK;                                                    // 兜底问人
```

deny 优先于 allow——白名单里写了 `rm` 也救不回 `rm -rf`：**规则冲突时
站在保守的一边**。默认 deny 名单是一份「想都不用想」的清单（sudo、mkfs、
shutdown、`dd if=`……），`.garland/sandbox.json` 可以追加或收紧。

### 沙箱与权限模型的关系

两道闸是**串联**的：工具策略（ask/allow/deny）管「这个工具用不用问人」，
沙箱管「这条命令敢不敢跑」——而且沙箱覆盖**所有 shell 出口**（run_shell
与 verify 都过它）。allow 的命令免问直跑是沙箱的特权——白名单的承诺
就是「跑了不用问」。

## 小结

- 工具粒度的权限不够细时，下沉到参数粒度；
- 规则冲突保守优先：deny 先于 allow；
- 两道闸串联：工具权限 × 命令沙箱，各管一层。

明天（Day 27）：把能力打包带走——packages。

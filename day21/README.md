# Day 21：并行子代理

> 本目录是第 21 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day21
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

Day 9 的子任务是串行 pipeline——三个独立的审查任务要排三次队。互不
依赖的活就该同时开跑：`delegate_parallel` 一次铺开、线程池并行、
结果按序收回。

## 最简实现

```java
ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, tasks.size()));
for (String input : tasks) futures.add(pool.submit(() -> chat.delegate(input)));
for (Future<String> f : futures) results.add(f.get());   // 按输入顺序收
```

## 代码走读

### 并行的是「等待」，不是「算力」

子 Agent 的 300ms 花在等模型返回上——CPU 全闲着。线程池并行纯粹是把
等待重叠起来：冒烟里 3 个 300ms 任务 336ms 跑完（串行要 900ms+）。
并行度给 4 就够：再高只是把等待换成排队，还多占模型的并发额度。

### 顺序与容错

`Future` 列表按输入顺序收——调用方拿到的结果列表和 tasks 一一对应，
不用自己对号。单任务失败**只标注不拖垮**：

```java
} catch (Exception e) {
    result = "[任务失败：" + cause.getMessage() + "]";
}
```

一批里一个炸了，其余照常返回——批任务的语义是「尽力而为 + 交代清楚」。

### 依赖关系留给模型判断

`delegate_parallel` 的描述明确写着「互不依赖的任务用我，有依赖的用
delegate_task 串行」。什么时候能并行是业务判断，工具只负责提供能力
和划清边界。

## 小结

- 并行 = 重叠等待；并行度不是越大越好；
- 批任务契约：顺序稳定 + 单点失败可标注；
- 工具提供能力，依赖关系的判断留给使用者。

明天（Day 22）：版本控制工具组——git 进工具表。

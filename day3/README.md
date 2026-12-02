# Day 3：Shell 执行工具

> 本目录是第 3 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day3
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

「当前时间」只是逗模型玩的玩具。今天给它一个真家伙：**在你机器上跑命令**。
能力越大越要先装保险——执行前确认、超时杀进程、输出截断，三件套一次
配齐。确认逻辑特意独立成函数，Day 8 的权限模型（ask / allow / deny）
会直接接管它。

## 最简实现

`run_shell` 一个工具，约六十行：

```java
static String runShell(String command) throws IOException, InterruptedException {
    if (command == null || command.isBlank()) return "缺少参数 command";
    if (!Confirm.confirm("即将执行命令：" + command)) return "已取消执行";
    Path out = Files.createTempFile("garland-shell", ".out");
    try {
        Process process = new ProcessBuilder("bash", "-c", command)
                .redirectErrorStream(true)      // stdout/stderr 合并
                .redirectOutput(out.toFile())   // 输出落临时文件
                .start();
        if (!process.waitFor(SHELL_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();          // 超时直接杀
            process.waitFor(2, TimeUnit.SECONDS);
            return truncate(Files.readString(out, StandardCharsets.UTF_8)) + "\n[命令超时已终止]";
        }
        String output = Files.readString(out, StandardCharsets.UTF_8);
        return truncate(output.isEmpty() ? "(无输出)" : output);
    } finally {
        Files.deleteIfExists(out);
    }
}
```

## 代码走读

### 为什么输出落临时文件

`ProcessBuilder` 不接管道而是把 stdout/stderr 重定向到临时文件——因为
管道有 64KB 左右的缓冲上限，子进程输出一大就被堵死，`waitFor` 只能干等
到超时。落文件就没有堵死问题，跑完读文件、按 `MAX_OUTPUT_CHARS = 2000`
截断标注，最后删掉。多一步 IO，换一个永远不会卡死的行为。

### 两道防御

- **超时**：`SHELL_TIMEOUT_MS = 10_000`。`waitFor(timeout)` 返回 false 就
  `destroyForcibly()` 硬杀，再给 2 秒收尸，然后把已产生的输出（可能为空）
  连同 `[命令超时已终止]` 一起返回——模型能看见「它超时了」，而不是永远
  等一个卡死的命令。
- **截断**：命令输出轻松撑爆上下文（`yes | head -c 5000` 一行就 5KB）。
  超过 2000 字符截断加 `…(已截断)` 标注，模型知道信息不全。

### Confirm：一个不起眼但关键的函数

```java
public static boolean confirm(String prompt) {
    System.out.print(Color.paint("sys", prompt + " [y/N] "));
    // 逐字节读 System.in 到换行为止……
}
```

两个设计点：

1. **独立成函数**——Day 8 的权限模型就是来替换这一个函数的：策略从
   「一律问人」升级为 `ask / allow / deny` 三态时，工具代码一行不用动。
2. **逐字节读 stdin**——REPL 自己有一个 `BufferedReader` 包着 `System.in`，
   如果这里再包一个，两边都会预读缓冲，把用户的下一行输入提前吞掉。
   确认只要一个 `y` 加回车，逐字节读到 `\n` 最老实。

工具参数是模型给的 JSON 字符串（`{"command": "..."}`），用 Jackson 取出
`command` 字段——Day 2 建的 `ToolSpec` 参数 Schema 就是告诉模型这个格式。

## 小结

- `run_shell` = 确认 → 执行（输出落文件）→ 超时杀 → 截断，四步各有原因；
- 确认逻辑独立成函数，给 Day 8 权限模型留替换点；
- 安全三件套（确认 / 超时 / 截断）是「敢动手」的前提。

明天（Day 4）：文件读写工具全家桶，7 个工具收口成统一注册表——
Agent 首次闭环「读 → 改 → 验证」。

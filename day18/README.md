# Day 18：Headless——print / JSON 启动模式

> 本目录是第 18 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day18
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

Agent 不该只活在终端里：脚本里跑一问一答、CI 里当检查器、被别的程序
解析调用——都需要**非交互形态**。今天开两个启动模式：`print`（纯文本，
管道友好）与 `json`（一行一个事件，程序友好）。

## 最简实现

```bash
java ... Main print "帮我总结这段日志"     # stdout = 回答，进度走 stderr
java ... Main json  "现在几点"             # {"type":"text",...}\n{"type":"done",...}
echo "问题" | java ... Main print          # 也吃 stdin
echo $?                                    # 0 成功 / 1 出错
```

## 代码走读

### 契约先行：stdout 只放机器要读的东西

| 通道 | print 模式 | json 模式 |
|---|---|---|
| stdout | 回答正文 | 一行一个 JSON 事件 |
| stderr | 工具进度、错误 | —（错误也是 `{"type":"error"}`）|
| 退出码 | 0 / 1 | 0 / 1 |

进度行（`[调用工具 …]`）在交互界面里是给人看的，在管道里是噪声——所以
进 stderr。json 模式把一切（text / tool / usage / done / error）都变成
`{"type":…,"data":…}` 行，解析方永远不会被半行输出卡住。

### 顺手修了一个老缺口

做 json 模式时发现 **`TurnDone` 事件从 Day 2 起就没转发给 out**——
`done` 事件根本发不出来（Day 1 是全量转发的，Day 2 重写工具循环时弄丢了，
界面层各自兜底掩盖了问题）。这次全快照补齐：SPI 的契约是「事件流完整
到达 out」，任何一层都不该替下游决定丢什么。

### 非交互的权限默认值

print / json 模式下 `ask` 策略**视为拒绝**——脚本没有「人」可以问，静默
放行等于把写文件的权力交给一段无人看管的脚本。要动手就去
`Garland.json` 显式放行（allow），默认安全。

## 小结

- headless = 输出契约 + 退出码，先定契约再写实现；
- 事件流的完整性是 SPI 的底线——谁丢事件谁修；
- 非交互默认拒绝：宁可让脚本作者多配一行，不给无人值守留后门。

明天（Day 19）：被别的程序调用——RPC 与 SDK。

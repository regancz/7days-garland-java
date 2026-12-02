# Day 7：轻量 TUI + 用量显示

> 本目录是第 7 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。（TUI 需要真实终端 TTY；管道 / 重定向下用 print / json 模式）

## 运行

```bash
cd day7
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

黑底白字滚了六天，两个痛点攒不住了：回复、工具进度、系统提示混在一条
流里分不清谁是谁；tokens 花了多少、上下文还剩多少，全程不可见。今天把
界面升级成**双栏 TUI**：左边消息流（按角色着色），右边常驻用量面板，
底部一行输入——alt-screen 全屏、整帧重绘。

## 最简实现

| 部件 | 干什么 |
|---|---|
| `StreamEvent.UsageUpdate` | SPI 新事件：每次请求的用量回报（Day 1 预留位） |
| `Tui` | alt-screen + 整帧重绘 + 右栏面板 + 中文双宽对齐 |
| `Main` | 用量状态（本轮 / 累计 / 流式估算）+ 面板九行 |

## 代码走读

### 用量：一条 SPI 事件的旅程

```
Provider（OpenAI: stream_options.include_usage / Anthropic: message_delta.usage）
   → StreamEvent.UsageUpdate(prompt, completion, total)
   → Chat.reportUsage → 监听者（Main 累计进面板）
```

注意 `Chat` 对 usage 的处理：**只转发、不入 history、不参与工具聚合**——
它是旁路遥测，混进任何一条主路径都是事故。面板数字的三个来源：

- **本轮**：本轮所有请求 usage 的合计 + 流式期间的字符估算增量
  （`estimateTokens`：两字符≈一 token）；
- **累计**：进程启动以来的 usage 总和；
- **上下文占用**：`estimateTokens(JSON.stringify(history)) / 64000`，
  写死的演示窗口值，一眼看出 history 离「该压缩了」还有多远。

### 整帧重绘：朴素但稳

pi-tui / JLine3 这类库负责滚动、局部刷新、输入编辑；我们的 `Tui` 只做
一件笨事——**每来一行就把整个画面重画一遍**：

```java
StringBuilder frame = new StringBuilder(ESC + "[H");   // 回行首
for (int row = 0; row < contentRows; row++) {
    // 左：转录尾部若干行（按 kind 着色，按显示宽度补齐）
    // 右：面板行 + "│" 分隔
    frame.append(ESC + "[K\n");                        // 清到行尾
}
```

两个细节决定了它「看起来还行」：

1. **中文宽度**——终端里一个汉字占两列，`displayWidth` 按 code point
   累加宽度、`truncate` 按宽度切，右栏才能对齐；
2. **半行缓冲**——流式增量一段段到，`appendInline` 先攒在 `pending` 里，
   遇换行才落成转录行、才触发重绘；不然每个 token 重画一次全屏。

### 善后比渲染重要

TUI 程序最常见的事故是「异常退出后终端乱码」——alt-screen 没退出、光标
没归还。所以 `Tui.close()` 幂等（重复调用无害），`Main` 用 `finally`
兜底：**无论怎么退出，终端一定恢复**。工具执行确认也在今天收口进
`Confirm.setConfirmFn`（TUI 输入行上答 y/N），给 Day 8 的权限模型留下
同一个替换点。

## 小结

- usage 是旁路遥测：只转发、不碰 history 与工具循环；
- 整帧重绘 + 中文宽度 + 半行缓冲 = 手写 TUI 的全部秘密；
- `finally` 恢复终端，是 TUI 程序的第一纪律。

明天（Day 8）：权限模型——工具级 ask / allow / deny、目录隔离与 /undo。

# Day 22：Git 工具组

> 本目录是第 22 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day22
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

Agent 改完代码只会说「改好了」，提交这步还得人来。今天把 git 接进
工具表：看（status / diff / log）免问，动手（commit）必须确认——
让 Agent 能把「改 → 验 → 提交」的闭环走完。

## 最简实现

| 工具 | 策略 | 说明 |
|---|---|---|
| git_status / git_diff / git_log | allow | 只读，随时看 |
| git_commit | ask | 改变历史，执行前必须确认 |

## 代码走读

### git 也过权限根

```java
command.add("git");
command.add("-C");
command.add(Permissions.permissionRoot().toString());
```

文件工具被限制在根目录里，git 也一样——`-C root` 让所有 git 操作都发生在
权限根下，不会顺手提交了别处的仓库。

### 小细节都是 git 常识

冒烟教了两课（都是断言先错、工具没错）：**未跟踪文件不出现在 `git diff`**
（要先 `add -N`）；**deny 策略由中央闸门拦截**，工具自己的「已取消提交」
根本轮不到——deny 的语义是「权限拒绝」，比「用户拒绝」更硬。另外
`git_commit` 先查 status 再提交：没有改动就返回「(没有可提交的改动)」，
不制造空提交。

## 小结

- 只读免问、动手必问——git 工具沿用同一信任分级；
- `-C root` 把 git 圈进权限根；
- 工具的边界要按宿主程序（git）的真实语义设计，别想当然。

明天（Day 23）：后悔药管够——Checkpoints 会话快照。

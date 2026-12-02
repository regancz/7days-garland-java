# Day 8：权限模型 + 目录隔离 + 敏感信息 + /undo

> 本目录是第 8 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day8
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

Agent 敢动手了，但还兜不住：shell 一言不合就执行、文件想写哪写哪、
`env` 里的 API Key 会顺着工具结果漏进上下文。今天上**安全四件套**：
工具级策略（ask / allow / deny）、根目录隔离、敏感信息屏蔽、一步撤销。

## 最简实现

| 部件 | 干什么 |
|---|---|
| `Permissions` | 策略闸门 + `safePath`/`safeGlob` + `redact`，配置在 `.garland/Garland.json` |
| `Undo` | 写盘前快照到 `.garland/undo.json`，`/undo` 恢复最近一次写入 |

## 代码走读

### 一切执行都过一道闸

```java
public static boolean authorize(String tool, String prompt) {
    Policy policy = policyFor(tool);
    if (policy == Policy.allow) return true;
    if (policy == Policy.deny) return false;   // 未登记的工具也是 deny
    return confirmFn.test(redact(prompt));     // ask：把脱敏后的提示给人看
}
```

默认策略写在 `.garland/Garland.json`（首次启动自动生成）：只读工具
（ls/read/glob/get_current_time）`allow`，动手工具（run_shell/write/patch）
`ask`。**未登记的工具一律 deny**——新工具忘了配策略时，宁可拒绝不放行。

### 路径越界：两道防线

`safePath` 先做纯词法检查（`..`、绝对路径、逃出根目录的相对化结果），
再做**符号链接检查**：目标可能还不存在，就向上找第一个真实存在的祖先，
`toRealPath()` 解开符号链接后重新验证一次——否则 `ln -s /etc root-link`
就能把根目录隔离变成摆设。

### redact：只认变量名，不动普通输出

```java
if (!SENSITIVE_NAME.matcher(name).find()) continue;   // KEY|TOKEN|SECRET|PASSWORD
result = result.replace(value, "[REDACTED:" + name + "]");
```

工具结果（以及 ask 提示）统一过 `redact`：凡是名字带 KEY/TOKEN/SECRET/PASSWORD
的环境变量，其**值**一律替换成标记。普通输出一个字节都不动。

### /undo：单步撤销

写盘前 `Undo.backup(file, oldContent|null)` 留一份快照（`null` 表示新文件），
`/undo` 恢复后删快照——只留「最近一次」，语义简单到不会错：恢复旧内容、
或删掉刚创建的新文件。恢复的路径同样过 `safePath`，撤销记录本身损坏也
只是报错不崩。

## 小结

- 默认拒绝、动手必问：策略闸门没有旁路；
- 词法检查 + realpath 双防线才叫目录隔离；
- 脱敏看变量名，撤销只留一步——安全机制的第一要义是**语义简单**。

明天（Day 9）：让它自己排计划——TODO 列表与子任务拆分。

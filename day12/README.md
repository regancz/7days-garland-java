# Day 12：代码搜索 + Web 抓取

> 本目录是第 12 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day12
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

模型只看得到你递给它的文件——「哪个文件里有这段调用」「这篇文档怎么说」
都答不上来。今天开两扇窗：`search` 在仓库内按内容检索（ripgrep 风格），
`fetch` 抓网页转纯文本。

## 最简实现

| 工具 | 要点 |
|---|---|
| `search` | 逐文件逐行忽略大小写包含匹配；跳过 node_modules / target / 隐藏目录 / 二进制 / >1MB；上限 50 行 |
| `fetch` | 限 http/https、ask 确认、15s 超时、HTML 转纯文本、2000 字符截断 |

## 代码走读

### search：ripgrep 风格的迷你实现

```
匹配 "safepath" 2 行：
src/Main.java:42:    Path p = safePath(input);
src/Permissions.java:88:  public static Path safePath(String input) {
```

三个防御决定了它「搜得快又搜得准」：跳过构建产物与隐藏目录（不然搜出来的
全是 `.class`）、跳过含空字节的二进制、跳过 >1MB 的大文件。命中 50 行就
停——关键词不够聚焦时，与其倒一万个命中，不如让用户换个更准的词。

### fetch：外发请求的最小护栏

```java
if (!target.getScheme().equals("http") && !target.getScheme().equals("https")) {
    return "只支持 http/https 链接";           // file:// / ftp:// 一律拒
}
if (!Permissions.authorize("fetch", "即将访问网页：…确认抓取？")) {
    return "已取消抓取";                        // 默认 ask，人说了算
}
```

抓回来 `content-type` 含 html 就过一遍 `htmlToText`：去 script/style/注释、
块级标签收尾换行、去标签与实体——不做完整 DOM 解析，够把博文读成模型
能用的文本就行。超时 15s 按失败处理，输出 2000 字符截断标注。

## 小结

- 仓库内检索免问、外发请求必问——两个工具两种信任级别；
- 「跳过什么」和「匹配什么」同样重要；
- HTML 转文本求够用不求完备——最简实现的分寸感。

明天（Day 13）：记忆检索升级——BM25 分块打分 + 自动唤起。

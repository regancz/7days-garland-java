# Day 19：RPC 与薄 SDK

> 本目录是第 19 天的可运行快照：前一日全量 + 当日增量，可单独拷走运行。

## 运行

```bash
cd day19
cp ../.env.example .env   # 填入你的 API Key
mvn -q compile exec:java
```

## 当日动机

Headless 解决了「跑一次就走」，但有些场景要**常驻被调用**：公司内部的
工具平台、IDE 插件、定时任务服务……今天把 Agent 挂成 JSON-RPC 服务，
再配一个薄 SDK，让别的程序用方法调用的方式驱动对话。

## 最简实现

```java
RpcServer server = new RpcServer(chat, model);
server.start(8788);                       // POST /rpc，方法 chat / status

GarlandClient client = new GarlandClient("http://127.0.0.1:8788");
List<String> events = client.chat("帮我看看这段代码");   // SDK 就是这么薄
```

## 代码走读

### JSON-RPC：一层信封

```
→ {"jsonrpc":"2.0","id":1,"method":"chat","params":{"message":"你好"}}
← {"jsonrpc":"2.0","id":1,"result":{"events":[{"type":"text",…},{"type":"done"}]}}
← {"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"unknown method"}}
```

协议本身没什么好写的，值得说的是两个工程点：

1. **busy 守卫要有并发才有意义**——`HttpServer` 默认单调度线程会把请求
   串行排队，第二个请求永远看不见「忙」。配上固定线程池后，`AtomicBoolean`
   的 compareAndSet 才真正防住重入（冒烟就是这么抓到这个坑的）；
2. **线程池要跟着 stop() 一起关**——非守护线程会让 JVM 挂着不退出，
   服务 stop 了进程却死不掉是服务化的经典翻车点。

### SDK 薄才是好 SDK

`GarlandClient` 就三件事：拼信封、发 HTTP、拆结果。它刻意**不**封装工具、
会话、权限——那些是 Agent 侧的职责，SDK 只做传输层。调用方要复杂能力，
组合 chat/status 两个原语就够。

## 小结

- JSON-RPC 只是信封：真正的设计在 busy 守卫与生命周期；
- 并发假设决定防御是否成立——单线程排队会骗过你的重入锁；
- SDK 薄封装传输、不封装业务——界限清晰才好用。

明天（Day 20）：动手之前先想清楚——Plan 模式。

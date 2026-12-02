package io.github.regancz.garland;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * web 插件（Day 16）：JDK HttpServer + SSE，把网页上的一句话接进
 * 现有对话与工具循环（{@link PluginContext#reply}），输出流式推回页面。
 * 端口 GARLAND_WEB_PORT（默认 8787）。
 */
public final class WebPlugin implements Plugin {

    private HttpServer server;

    @Override
    public String name() {
        return "web";
    }

    @Override
    public String description() {
        return "Web 对话界面：HTTP + SSE 复用现有对话与工具循环";
    }

    @Override
    public void onStart(PluginContext ctx) throws Exception {
        if (!"web".equals(ctx.mode())) {
            return; // 只在 web 启动模式下起服务
        }
        int port = Integer.parseInt(System.getProperty("garland.web.port",
                System.getenv().getOrDefault("GARLAND_WEB_PORT", "8787")));
        AtomicBoolean chatting = new AtomicBoolean(false);
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", ex -> {
            if (ex.getRequestMethod().equals("GET")) {
                respond(ex, 200, "text/html; charset=utf-8", PAGE);
            } else {
                respond(ex, 405, "text/plain; charset=utf-8", "method not allowed");
            }
        });
        server.createContext("/status", ex -> respond(ex, 200, "application/json",
                "{\"plugin\":\"web\",\"status\":\"ok\",\"port\":" + port + "}"));
        server.createContext("/api/chat", ex -> {
            if (!ex.getRequestMethod().equals("POST")) {
                respond(ex, 405, "text/plain; charset=utf-8", "method not allowed");
                return;
            }
            String message = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).trim();
            // 约定：正文就是一句话（或 /命令）；容忍 {"line":"..."} 形式
            if (message.startsWith("{")) {
                int i = message.indexOf(":\"");
                if (i > 0) {
                    message = message.substring(i + 2).replaceFirst("\"\\s*}\\s*$", "");
                }
            }
            if (!chatting.compareAndSet(false, true)) {
                respond(ex, 400, "application/json", "{\"error\":\"chat is busy\"}");
                return;
            }
            ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            ex.sendResponseHeaders(200, 0);
            try (OutputStream out = ex.getResponseBody()) {
                String finalMessage = message;
                if (finalMessage.startsWith("/")) {
                    // /命令走命令分发（输出见服务端控制台），不当对话发给模型
                    ctx.handleCommand(finalMessage);
                    try {
                        out.write(("data: （命令 " + finalMessage + " 已执行，输出见服务端控制台）\n\n").getBytes(StandardCharsets.UTF_8));
                        out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } catch (IOException ignore) {
                        // 浏览器断开
                    }
                    return;
                }
                ctx.reply(finalMessage, line -> {
                    try {
                        out.write(("data: " + line.replace("\n", " ") + "\n\n").getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } catch (IOException ignore) {
                        // 浏览器断开：本轮输出丢弃即可
                    }
                });
                out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
            } finally {
                chatting.set(false);
            }
        });
        server.start();
        System.out.println("[web] http://127.0.0.1:" + port + " 已就绪（mode=" + ctx.mode() + "）");
    }

    @Override
    public void onExit(PluginContext ctx) {
        if (server != null) {
            server.stop(0);
        }
    }

    private static void respond(HttpExchange ex, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** 内嵌的最小前端：一个输入框 + SSE 输出区。 */
    private static final String PAGE = """
            <!DOCTYPE html>
            <meta charset="utf-8">
            <title>Garland Web</title>
            <style>
              body { font-family: sans-serif; max-width: 720px; margin: 2rem auto; }
              #log { border: 1px solid #ccc; padding: 1rem; min-height: 240px; white-space: pre-wrap; }
              input { width: 80%; } button { width: 16%; }
            </style>
            <h3>Garland — Web 对话</h3>
            <div id="log"></div>
            <p>
              <input id="line" placeholder="输入一句话，或 /help" autofocus>
              <button onclick="send()">发送</button>
            </p>
            <script>
              const log = document.getElementById('log');
              function send() {
                const line = document.getElementById('line').value.trim();
                if (!line) return;
                log.textContent += '\\nYou › ' + line + '\\n';
                document.getElementById('line').value = '';
                fetch('/api/chat', { method: 'POST', body: line }).then(res => {
                  const reader = res.body.getReader();
                  const dec = new TextDecoder();
                  let buf = '';
                  function pump() {
                    reader.read().then(({ done, value }) => {
                      if (done) return;
                      buf += dec.decode(value, { stream: true });
                      const parts = buf.split('\\n\\n');
                      buf = parts.pop();
                      for (const p of parts) {
                        const m = p.match(/^data: (.*)$/m);
                        if (m) log.textContent += m[1] + '\\n';
                      }
                      pump();
                    });
                  }
                  pump();
                });
              }
              document.getElementById('line').addEventListener('keydown', e => {
                if (e.key === 'Enter') send();
              });
            </script>
            """;
}

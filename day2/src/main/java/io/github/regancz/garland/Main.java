package io.github.regancz.garland;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 入口：REPL 逐行读取用户输入，流式打印模型回复。
 * exit / quit / EOF 退出。
 */
public final class Main {

    public static void main(String[] args) throws Exception {
        Config config = Config.load();
        ChatProvider provider = Providers.from(config);
        Chat chat = new Chat(provider);

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        System.out.println(Color.paint("sys", "Garland Day 2 · 模型 " + provider.model() + "（输入 exit 退出）"));

        while (true) {
            System.out.print(Color.paint("user", "You › "));
            String line = in.readLine();
            if (line == null) {
                break;
            }
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.equals("exit") || line.equals("quit")) {
                break;
            }
            try {
                chat.streamReply(line, event -> {
                    if (event instanceof StreamEvent.TextDelta text) {
                        System.out.print(Color.paint("model", text.text()));
                    } else if (event instanceof StreamEvent.TurnDone) {
                        System.out.println();
                    }
                });
            } catch (RuntimeException e) {
                System.out.println(Color.paint("sys", "[出错：" + e.getMessage() + "]"));
            }
        }
        System.out.println(Color.paint("sys", "再见。"));
    }
}

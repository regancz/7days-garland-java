package io.github.regancz.garland;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 入口：REPL 逐行读取用户输入，流式打印模型回复。
 * 命令：/help /compact /reset /exit（exit / quit / EOF 亦可退出）。
 */
public final class Main {

    public static void main(String[] args) throws Exception {
        Config config = Config.load();
        ChatProvider provider = Providers.from(config);
        Chat chat = new Chat(provider);

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        System.out.println(Color.paint("sys", "Garland Day 5 · 模型 " + provider.model() + "（输入 /help 查看命令）"));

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
            if (line.startsWith("/")) {
                switch (line) {
                    case "/help" -> printHelp();
                    case "/compact" -> System.out.println(Color.paint("tool", "[" + chat.compact() + "]"));
                    case "/reset" -> {
                        chat.reset();
                        System.out.println(Color.paint("sys", "（已清空对话记忆）"));
                    }
                    case "/exit" -> {
                        System.out.println(Color.paint("sys", "再见。"));
                        return;
                    }
                    default -> System.out.println(Color.paint("sys", "未知命令：" + line + "（输入 /help 查看）"));
                }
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

    private static void printHelp() {
        System.out.println(Color.paint("sys", """
                可用命令：
                  /help    显示帮助
                  /compact 立即压缩旧对话摘要（不等自动触发）
                  /reset   清空本轮对话记忆
                  /exit    退出（等价于 Ctrl+C / Ctrl+D）
                已接入工具：get_current_time（当前时间）、run_shell（执行 shell 命令，执行前需确认）、ls（列目录）、read（读文件）、glob（通配符查文件）——三者只读、免确认；write（写文件）、patch（按片段精确修改）——后两者写入前会展示 diff 并确认。模型需要时会自动调用。
                 历史保护：history 累积过久时自动压缩——让模型把旧对话摘要成一条「此前对话摘要」，保留最近几条消息原样，腾出上下文（压缩进度以黄色行提示）。
                 输入任意内容即可与模型对话。"""));
    }
}

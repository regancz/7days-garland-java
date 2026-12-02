package io.github.regancz.garland;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * 入口：REPL 逐行读取用户输入，流式打印模型回复。
 * Day 6 起支持多会话与持久化：/new /sessions /open /save /load，退出自动保存。
 */
public final class Main {

    public static void main(String[] args) throws Exception {
        Config config = Config.load();
        ChatProvider provider = Providers.from(config);
        Chat chat = new Chat(provider);
        Sessions sessions = new Sessions();

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        System.out.println(Color.paint("sys",
                "Garland Day 6 —— 多会话与持久化（模型：" + provider.model() + "，当前会话：" + sessions.currentId() + "）"));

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
                String[] parts = line.split("\\s+", 2);
                String command = parts[0];
                String id = parts.length > 1 ? parts[1].trim() : null;
                if (handleCommand(command, id, chat, sessions)) {
                    return;
                }
                continue;
            }
            if (line.equals("exit") || line.equals("quit")) {
                break;
            }
            try {
                chat.streamReply(line, event -> {
                    if (event instanceof StreamEvent.TextDelta text) {
                        // 进度行（工具调用 / 历史压缩）用 tool 色，真正的回复用 model 色
                        boolean isProgress = text.text().startsWith("\n[调用工具")
                                || text.text().startsWith("\n[历史压缩");
                        System.out.print(Color.paint(isProgress ? "tool" : "model", text.text()));
                    } else if (event instanceof StreamEvent.TurnDone) {
                        System.out.println();
                    }
                });
            } catch (RuntimeException e) {
                System.out.println(Color.paint("sys", "[出错：" + e.getMessage() + "]"));
            }
        }
        saveOnExit(chat, sessions);
        System.out.println(Color.paint("sys", "再见。"));
    }

    /** 命令分发；返回 true 表示退出。 */
    private static boolean handleCommand(String command, String id, Chat chat, Sessions sessions) {
        switch (command) {
            case "/help" -> printHelp();
            case "/reset" -> {
                chat.reset();
                System.out.println(Color.paint("sys", "（已清空对话记忆）"));
            }
            case "/compact" -> System.out.println(Color.paint("tool", "[" + chat.compact() + "]"));
            case "/save" -> {
                try {
                    Sessions.SessionData data = sessions.dump(chat.exportHistory());
                    Path file = Storage.saveSessions(data);
                    System.out.println(Color.paint("sys", "（已保存 " + data.sessions().size() + " 个会话到 " + file + "）"));
                } catch (Exception e) {
                    System.out.println(Color.paint("sys", "保存失败：" + e.getMessage()));
                }
            }
            case "/load" -> {
                try {
                    Sessions.SessionData data = Storage.loadSessions();
                    List<Message> messages = sessions.restore(data);
                    chat.importHistory(messages);
                    System.out.println(Color.paint("sys",
                            "（已从 " + Storage.SESSION_FILE + " 恢复 " + sessions.list(messages).size()
                                    + " 个会话，当前：" + sessions.currentId() + "）"));
                } catch (Exception e) {
                    System.out.println(Color.paint("sys", "读取失败：" + e.getMessage()));
                }
            }
            case "/new" -> {
                if (id == null || id.isEmpty()) {
                    System.out.println(Color.paint("sys", "用法：/new <id>"));
                    break;
                }
                try {
                    chat.importHistory(sessions.create(id, chat.exportHistory()));
                    System.out.println(Color.paint("sys", "（已新建并切换到会话 " + id + "）"));
                } catch (Exception e) {
                    System.out.println(Color.paint("sys", "新建失败：" + e.getMessage()));
                }
            }
            case "/sessions" -> {
                List<Sessions.SessionRow> rows = sessions.list(chat.exportHistory());
                StringBuilder text = new StringBuilder("会话：");
                for (Sessions.SessionRow row : rows) {
                    text.append('\n').append(row.current() ? "* " : "  ")
                            .append(row.id()).append("（").append(row.count()).append(" 条消息）");
                }
                System.out.println(Color.paint("sys", text.toString()));
            }
            case "/open" -> {
                if (id == null || id.isEmpty()) {
                    System.out.println(Color.paint("sys", "用法：/open <id>"));
                    break;
                }
                try {
                    List<Message> messages = sessions.open(id, chat.exportHistory());
                    chat.importHistory(messages);
                    System.out.println(Color.paint("sys", "（已切换到会话 " + id + "，" + messages.size() + " 条消息）"));
                } catch (Exception e) {
                    System.out.println(Color.paint("sys", "打开失败：" + e.getMessage()));
                }
            }
            case "/exit" -> {
                saveOnExit(chat, sessions);
                System.out.println(Color.paint("sys", "再见。"));
                return true;
            }
            default -> System.out.println(Color.paint("sys", "未知命令：" + command + "（输入 /help 查看）"));
        }
        return false;
    }

    /** 退出前保存：default 会话先取个随机名，全部落盘。 */
    private static void saveOnExit(Chat chat, Sessions sessions) {
        try {
            String generatedId = sessions.nameDefault(chat.exportHistory());
            Sessions.SessionData data = sessions.dump(chat.exportHistory());
            Path file = Storage.saveSessions(data);
            System.out.println(Color.paint("sys", "（退出前已保存 " + data.sessions().size() + " 个会话到 " + file + "）"));
            if (generatedId != null) {
                System.out.println(Color.paint("sys",
                        "（会话 ID：" + generatedId + "，重启后可用 /load 再用 /open " + generatedId + " 打开）"));
            }
        } catch (Exception e) {
            System.out.println(Color.paint("sys", "退出前保存失败：" + e.getMessage()));
        }
    }

    private static void printHelp() {
        System.out.println(Color.paint("sys", """
                可用命令：
                  /help   显示帮助
                  /compact 立即压缩旧对话摘要（不等自动触发）
                  /new <id> 新建并切换到会话
                  /sessions 列出内存中的会话
                  /open <id> 切换会话
                  /save   保存全部会话到 .garland/sessions.json
                  /load   从 .garland/sessions.json 恢复全部会话
                  /reset  清空当前会话记忆
                  /exit   保存全部会话并退出（等价于 Ctrl+C / Ctrl+D）
                已接入工具：get_current_time（当前时间）、run_shell（执行 shell 命令，执行前需确认）、ls（列目录）、read（读文件）、glob（通配符查文件）——三者只读、免确认；write（写文件）、patch（按片段精确修改）——后两者写入前会展示 diff 并确认。模型需要时会自动调用。
                 历史保护：history 累积过久时自动压缩——让模型把旧对话摘要成一条「此前对话摘要」，保留最近几条消息原样，腾出上下文（压缩进度以黄色行提示）。
                 输入任意内容即可与模型对话。"""));
    }
}

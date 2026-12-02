package io.github.regancz.garland;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.jline.reader.EndOfFileException;
import org.jline.reader.UserInterruptException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 入口：TUI 双栏界面 + 命令分发 + 用量面板。
 * Day 7 起需要真实终端（TTY）；管道 / 重定向下请运行 day6。
 */
public final class Main {

    /** 模型上下文窗口（tokens）：demo 直接写死，用于计算「上下文占用比例」。 */
    static final long CONTEXT_WINDOW = 64000;

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 用量状态：live 是流式进行中按字符估算的增量；正式总数以接口 usage 为准。 */
    static final class Usage {
        long cum;
        long round;
        long live;
    }

    /** 启动器用法（Day 28）。 */
    static final String USAGE = """
            用法：garland [模式] [参数]
              （缺省）      TUI 双栏界面（需要真实终端）
              web [端口]   Web 对话界面（SSE）
              print 题目   无界面一问一答（stdout 纯回答，供管道）
              json  题目   一行一个 JSON 事件（供程序解析）
              rpc [端口]   JSON-RPC 服务（POST /rpc，方法 chat / status）
              eval [名字]  跑评测用例并退出（全过退出码 0，否则 1）
              --help / --version
            配置：.env 或环境变量（PROVIDER / OPENAI_* / ANTHROPIC_* / GARLAND_MODEL_*）；
            权限与沙箱：.garland/Garland.json、.garland/sandbox.json。""";

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && (args[0].equals("--help") || args[0].equals("-h"))) {
            System.out.println(USAGE);
            return;
        }
        if (args.length > 0 && args[0].equals("--version")) {
            System.out.println("Garland 1.0 (Java)");
            return;
        }
        String mode = args.length > 0 ? args[0] : "tui";
        boolean webMode = mode.equals("web");
        boolean headlessMode = mode.equals("print") || mode.equals("json") || mode.equals("eval");
        boolean rpcMode = mode.equals("rpc");
        if (!mode.equals("tui") && !webMode && !headlessMode && !rpcMode) {
            System.err.println("未知启动模式：" + mode + "（可选：web / print / json / rpc / eval）");
            System.exit(1);
        }
        if (!webMode && !headlessMode && !rpcMode && System.console() == null) {
            System.err.println("TUI 需要真实终端（TTY）；管道 / 重定向下请用 web / print / json 模式。");
            System.exit(1);
        }
        Config config = Config.load();
        ChatProvider provider = Providers.from(config);
        Permissions.PermissionConfig permissionConfig = Permissions.loadPermissions();
        try {
            Memory.loadMemory();
        Sandbox.load();
        Packages.load();
        } catch (Exception e) {
            System.err.println("长期记忆（memory.json）读取失败：" + e.getMessage());
            System.exit(1);
        }
        Skills.loadSkills();
        try {
            Rag.loadRag();
        } catch (Exception e) {
            System.err.println("知识库（rag/index.json）读取失败：" + e.getMessage());
            System.exit(1);
        }
        try {
            Rag.setupRag(() -> {});
        } catch (Exception e) {
            System.err.println("知识库读取失败：" + e.getMessage());
            System.exit(1);
        }
        String instructions = Instructions.loadInstructions(permissionConfig.root());
        Chat chat = new Chat(provider, instructions);
        Sessions sessions = new Sessions();
        Usage usage = new Usage();

        if (rpcMode) {
            // 服务形态：非交互 ask=拒绝；端口参数或 GARLAND_RPC_PORT（默认 8788）
            Permissions.setup(permissionConfig, prompt -> false);
            Todos.setupPlanning(chat::delegate, () -> {});
            Memory.setupMemory(() -> {});
            Mcp.connectMcpServers();
            int port = args.length > 1 ? Integer.parseInt(args[1])
                    : Integer.parseInt(System.getenv().getOrDefault("GARLAND_RPC_PORT", "8788"));
            RpcServer rpc = new RpcServer(chat, config.model());
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                rpc.stop();
                Mcp.stopMcpServers();
            }));
            int bound = rpc.start(port);
            System.out.println("[rpc] http://127.0.0.1:" + bound + "/rpc 已就绪（chat / status）");
            Thread.currentThread().join(); // 服务常驻，Ctrl-C 结束
            return;
        }
        if (headlessMode) {
            // 非交互：ask 策略视为拒绝——脚本要动手就去 Garland.json 显式放行
            Permissions.setup(permissionConfig, prompt -> false);
            Todos.setupPlanning(chat::delegate, () -> {});
            Memory.setupMemory(() -> {});
            Mcp.connectMcpServers();
            int code;
            if (mode.equals("eval")) {
                String name = args.length > 1 ? args[1] : "default";
                try {
                    List<Eval.Case> cases = Eval.load(name);
                    List<Eval.Result> results = Eval.run(chat, cases);
                    System.out.println(Eval.format(name, results));
                    code = results.stream().allMatch(Eval.Result::passed) ? 0 : 1;
                } catch (Exception e) {
                    System.err.println("评测失败：" + e.getMessage());
                    code = 1;
                }
            } else {
                String question = args.length > 1
                        ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length))
                        : readQuestionFromStdin();
                if (mode.equals("json")) {
                    Headless.UsageSink sink = u -> Headless.emit("usage",
                            u.prompt() + "/" + u.completion() + "/" + u.total());
                    code = Headless.json(chat, question, sink);
                } else {
                    code = Headless.print(chat, question);
                }
            }
            Mcp.stopMcpServers();
            System.exit(code);
        }
        Tui tui = new Tui(webMode);
        // Day 16：插件装载（内置 echo/web + plugins/*.jar drop-in），钩子共享对话入口
        Plugins.loadPlugins();
        PluginContext pluginCtx = new PluginContext() {
            public void registerTool(Tool tool) {
                Permissions.ensureToolPolicy(tool.name(), Permissions.Policy.ask);
                Tools.registerTool(Tools.gated(tool)); // 插件自带工具统一过闸门
            }

            public void registerCommand(Plugin.Command command) {
                Plugins.registerCommand(command);
            }

            public String mode() {
                return webMode ? "web" : "tui";
            }

            public void reply(String line, Consumer<String> onText) {
                replyWithSink(line, chat, sessions, tui, config, usage, onText);
            }

            public boolean handleCommand(String command) {
                String[] parts = command.trim().split("\\s+", 2);
                return Main.handleCommand(parts[0], parts.length > 1 ? parts[1].trim() : null,
                        chat, sessions, tui, config, usage);
            }
        };
        try {
            // Day 8：权限模型接管工具执行（ask 策略的确认走 TUI 输入行）
            // web 模式没有交互确认通道，ask 视为放行（没有交互确认通道）
            Permissions.setup(permissionConfig, webMode ? prompt -> true : tui::confirm);
            // Day 9：TODO 规划与子任务委派（状态变化即刻刷面板）
            Todos.setupPlanning(chat::delegate, () -> updatePanel(tui, chat, sessions, config, usage));
            // Day 21：并行子代理
            Subagents.setup(chat, () -> updatePanel(tui, chat, sessions, config, usage));
            // Day 10：长期记忆工具
            Memory.setupMemory(() -> updatePanel(tui, chat, sessions, config, usage));
            // Day 15：MCP server 接入（外部工具默认 ask）
            try {
            Mcp.connectMcpServers();
        } catch (Exception e) {
            System.err.println("MCP 配置（mcp.json）读取失败：" + e.getMessage());
            System.exit(1);
        }
            List<String> failedPlugins = Plugins.runPluginStart(pluginCtx);
            if (webMode && failedPlugins.contains("web")) {
                System.err.println("web 插件启动失败，服务模式退出。");
                return;
            }
            chat.setUsageListener(u -> {
                usage.live = 0; // 真实用量到了，清掉流式估算，避免短暂重复计数
                usage.cum += u.total();
                usage.round += u.total();
                updatePanel(tui, chat, sessions, config, usage);
            });
            updatePanel(tui, chat, sessions, config, usage);
            tui.append("sys", "Garland Day 17 —— 多模型路由（模型：" + config.model()
                    + "，当前会话：" + sessions.currentId() + "）");

            while (true) {
                String line;
                try {
                    line = tui.readLine("You › ");
                } catch (UserInterruptException | EndOfFileException e) {
                    break; // Ctrl-C / Ctrl-D：走退出保存
                }
                line = line == null ? "" : line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                if (line.startsWith("/")) {
                    String[] parts = line.split("\\s+", 2);
                    if (handleCommand(parts[0], parts.length > 1 ? parts[1].trim() : null,
                            chat, sessions, tui, config, usage)) {
                        break;
                    }
                    continue;
                }
                if (line.equals("exit") || line.equals("quit")) {
                    break;
                }
                replyWithSink(line, chat, sessions, tui, config, usage, null);
            }
        } finally {
            // 退出信息要在退出 alt-screen 之后的正常屏幕上打印，否则全被吞掉
            List<String> exitMessages = saveOnExit(chat, sessions);
            Plugins.runPluginExit(pluginCtx);
            Mcp.stopMcpServers(); // 不留孤儿进程
            tui.close(); // 无论怎么退出都恢复终端（Review Focus #5）
            exitMessages.forEach(System.out::println);
        }
    }

    /** 一轮对话：流式渲染 + 用量面板实时更新；sink 非空时把输出旁路给插件（web SSE）。 */
    private static void replyWithSink(String line, Chat chat, Sessions sessions, Tui tui,
                                      Config config, Usage usage, Consumer<String> sink) {
        usage.round = 0;
        chat.setRecall(Memory.recallMemory(line)); // Day 13：提问的同时把相关记忆摆上案头
        tui.append("user", "You › " + line); // 用户输入进转录（整帧重绘会盖掉输入行的回显）
        tui.append("sys", ""); // 回复前空一行，把上一段对话隔开
        try {
            chat.streamReply(line, event -> {
                if (event instanceof StreamEvent.TextDelta text) {
                    if (sink != null) {
                        sink.accept(text.text());
                    }
                    // 进度行（工具调用 / 历史压缩）用 tool 色；流式期间按字符估算本轮增量
                    if (text.text().startsWith("\n[调用工具") || text.text().startsWith("\n[历史压缩")) {
                        usage.live = 0;
                        tui.append("tool", text.text());
                    } else {
                        tui.appendInline("model", text.text());
                        usage.live += Tui.estimateTokens(text.text());
                    }
                    updatePanel(tui, chat, sessions, config, usage);
                } else if (event instanceof StreamEvent.TurnDone) {
                    tui.finishLine();
                }
            });
        } catch (RuntimeException e) {
            tui.append("sys", "[出错：" + e.getMessage() + "]");
        } finally {
            usage.live = 0; // 后端不回 usage 时也别让估算值漏进下一轮
        }
    }

    /** 命令分发；返回 true 表示退出。 */
    private static boolean handleCommand(String command, String id, Chat chat, Sessions sessions,
                                         Tui tui, Config config, Usage usage) {
        switch (command) {
            case "/help" -> tui.append("sys", """
                    可用命令：
                      /help    显示帮助
                      /compact 立即压缩旧对话摘要（不等自动触发）
                      /undo    撤销最近一次文件写入
                      /plan    进入/退出规划模式（只读工具 + 产出计划）
                      /checkpoint [名字] 保存会话快照
                      /checkpoints 列出快照
                      /restore <id> 恢复到某快照
                      /eval [名字] 跑评测用例（evals/<名字>.json，默认 default）
                      /prompt <键> 展开能力包的提示词模板
                      /packages 列出能力包与模板
                      /capabilities 能力总览
                      /save    保存全部会话到 .garland/sessions.json
                      /load    从 .garland/sessions.json 恢复全部会话
                      /new <id> 新建并切换到会话
                      /open <id> 切换会话
                      /sessions 列出会话
                      /todos   查看 TODO 清单
                      /memory  查看跨会话保留的长期记忆
                      /skills  查看可用技能
                      /use <技能名> 加载技能（收敛工具 + 挂技能指令）
                      /unuse   卸载当前技能
                      /rag     知识库总览（/rag add <网址或路径> 采集）
                      /mcp     查看已接入的 MCP server 与工具
                      /plugins 查看已装载插件与插件命令
                      /reset   清空当前会话记忆
                      /exit    保存全部会话并退出（Ctrl+C / Ctrl+D 亦可）
                    已接入工具：时间 / shell / 文件五件 / search / fetch / git 四件 / verify / 记忆 / TODO / 子代理 / RAG / MCP 等，全部走权限闸门与命令沙箱。模型需要时会自动调用。
                工具权限由 .garland/Garland.json 的 allow / ask / deny 控制；文件工具只能访问 root 内的路径。
                     输入任意内容即可与模型对话。""");
            case "/compact" -> tui.append("tool", "[" + chat.compact() + "]");
            case "/checkpoint" -> {
                try {
                    String snapshotId = Checkpoints.save(id, chat.exportHistory());
                    tui.append("sys", "（已保存快照 " + snapshotId + "）");
                } catch (Exception e) {
                    tui.append("sys", "快照保存失败：" + e.getMessage());
                }
            }
            case "/checkpoints" -> {
                List<Checkpoints.Checkpoint> all;
                try {
                    all = Checkpoints.list();
                } catch (Exception e) {
                    tui.append("sys", "快照列表读取失败：" + e.getMessage());
                    break;
                }
                StringBuilder text = new StringBuilder();
                if (all.isEmpty()) {
                    text.append("（暂无快照，/checkpoint 保存一份）");
                } else {
                    text.append("快照：");
                    for (Checkpoints.Checkpoint c : all) {
                        text.append('\n').append("  ").append(c.id()).append(" — ").append(c.name())
                                .append("（").append(c.messages().size()).append(" 条消息）");
                    }
                }
                tui.append("sys", text.toString());
            }
            case "/restore" -> {
                if (id == null || id.isEmpty()) {
                    tui.append("sys", "用法：/restore <快照 id>（/checkpoints 查看）");
                    break;
                }
                try {
                    List<Message> messages = Checkpoints.restore(id);
                    chat.importHistory(messages);
                    tui.append("sys", "（已恢复到快照 " + id + "，" + messages.size() + " 条消息）");
                } catch (Exception e) {
                    tui.append("sys", "恢复失败：" + e.getMessage());
                }
            }
            case "/eval" -> {
                try {
                    List<Eval.Case> cases = Eval.load(id);
                    tui.append("sys", "（开跑 " + cases.size() + " 条用例…）");
                    List<Eval.Result> results = Eval.run(chat, cases);
                    tui.append("sys", Eval.format(id == null || id.isEmpty() ? "default" : id, results));
                } catch (Exception e) {
                    tui.append("sys", "评测失败：" + e.getMessage());
                }
            }
            case "/prompt" -> {
                if (id == null || id.isEmpty()) {
                    tui.append("sys", "用法：/prompt <键>（/packages 查看可用模板）");
                    break;
                }
                String text = Packages.expandPrompt(id);
                if (text == null) {
                    tui.append("sys", "未知提示词模板：" + id + "（/packages 查看可用模板）");
                } else {
                    replyWithSink(text, chat, sessions, tui, config, usage, null);
                }
            }
            case "/packages" -> {
                StringBuilder text = new StringBuilder();
                if (Packages.list().isEmpty()) {
                    text.append("（packages/ 目录下暂无能力包）");
                } else {
                    text.append("能力包：");
                    for (Packages.GarlandPack pack : Packages.list()) {
                        text.append('\n').append("  ").append(pack.name()).append(" — ").append(pack.description());
                        for (String key : pack.prompts().keySet()) {
                            text.append('\n').append("    /prompt ").append(key);
                        }
                    }
                }
                tui.append("sys", text.toString());
            }
            case "/capabilities" -> tui.append("sys", capabilities());
            case "/plan" -> {
                if (Plan.active()) {
                    Plan.exit(chat);
                    tui.append("sys", "（已退出规划模式，工具恢复全集）");
                } else {
                    Plan.enter(chat);
                    tui.append("sys", "（已进入规划模式：工具收敛为只读，产出计划待确认）");
                }
            }
            case "/undo" -> {
                try {
                    tui.append("tool", "[" + Undo.undo() + "]");
                } catch (Exception e) {
                    tui.append("sys", "撤销失败：" + e.getMessage());
                }
            }
            case "/reset" -> {
                chat.reset();
                tui.append("sys", "（已清空对话记忆）");
            }
            case "/save" -> {
                try {
                    Sessions.SessionData data = sessions.dump(chat.exportHistory());
                    Path file = Storage.saveSessions(data);
                    tui.append("sys", "（已保存 " + data.sessions().size() + " 个会话到 " + file + "）");
                } catch (Exception e) {
                    tui.append("sys", "保存失败：" + e.getMessage());
                }
            }
            case "/load" -> {
                try {
                    Sessions.SessionData data = Storage.loadSessions();
                    List<Message> messages = sessions.restore(data);
                    chat.importHistory(messages);
                    tui.append("sys", "（已从 " + Storage.SESSION_FILE + " 恢复 " + sessions.list(messages).size()
                            + " 个会话，当前：" + sessions.currentId() + "）");
                } catch (Exception e) {
                    tui.append("sys", "读取失败：" + e.getMessage());
                }
            }
            case "/new" -> {
                if (id == null || id.isEmpty()) {
                    tui.append("sys", "用法：/new <id>");
                    break;
                }
                try {
                    chat.importHistory(sessions.create(id, chat.exportHistory()));
                    tui.append("sys", "（已新建并切换到会话 " + id + "）");
                } catch (Exception e) {
                    tui.append("sys", "新建失败：" + e.getMessage());
                }
            }
            case "/open" -> {
                if (id == null || id.isEmpty()) {
                    tui.append("sys", "用法：/open <id>");
                    break;
                }
                try {
                    List<Message> messages = sessions.open(id, chat.exportHistory());
                    chat.importHistory(messages);
                    tui.append("sys", "（已切换到会话 " + id + "，" + messages.size() + " 条消息）");
                } catch (Exception e) {
                    tui.append("sys", "打开失败：" + e.getMessage());
                }
            }
            case "/todos" -> {
                List<String> todos = Todos.formatTodos();
                tui.append("sys", todos.isEmpty() ? "（暂无 TODO）" : "TODO：\n" + String.join("\n", todos));
            }
            case "/memory" -> {
                List<String> memories = Memory.listMemories();
                StringBuilder text = new StringBuilder();
                if (memories.isEmpty()) {
                    text.append("（暂无记忆）");
                } else {
                    text.append("记忆：");
                    for (int i = 0; i < memories.size(); i++) {
                        text.append('\n').append(i + 1).append(". ").append(memories.get(i));
                    }
                }
                tui.append("sys", text.toString());
            }
            case "/skills" -> {
                List<String> lines = new ArrayList<>();
                for (Skills.Skill skill : Skills.listSkills()) {
                    lines.add((Skills.activeSkill() != null && Skills.activeSkill().name().equals(skill.name()) ? "* " : "  ")
                            + skill.name() + " — " + skill.description());
                }
                tui.append("sys", lines.isEmpty() ? "（skills/ 目录下暂无技能）"
                        : "可用技能（skills/ 目录，/use 加载）：\n" + String.join("\n", lines));
            }
            case "/use" -> {
                if (id == null || id.isEmpty()) {
                    tui.append("sys", "用法：/use <技能名>（/skills 查看可用技能）");
                    break;
                }
                try {
                    Skills.useSkill(id);
                    chat.setSkillInstructions(Skills.activeSkill().instructions());
                    tui.append("tool", "已加载技能 " + Skills.describeActiveSkill());
                } catch (Exception e) {
                    tui.append("sys", "加载失败：" + e.getMessage());
                }
            }
            case "/unuse" -> {
                Skills.unuseSkill();
                chat.setSkillInstructions("");
                tui.append("sys", "（已卸载技能）");
            }
            case "/rag" -> {
                if (id != null && id.startsWith("add ")) {
                    tui.append("tool", "[" + Rag.addToRag(id.substring(4).trim()) + "]");
                } else {
                    tui.append("sys", Rag.ragStats());
                }
            }
            case "/mcp" -> {
                List<Mcp.McpStatus> list = Mcp.mcpStatuses();
                StringBuilder text = new StringBuilder();
                if (list.isEmpty()) {
                    text.append("（未配置 MCP server，或 .garland/mcp.json 不存在）");
                } else {
                    text.append("MCP server：");
                    for (Mcp.McpStatus status : list) {
                        text.append('\n').append(status.error() != null
                                ? "  " + status.server() + " — 失败：" + status.error()
                                : "  " + status.server() + " — " + String.join("、", status.tools()));
                    }
                }
                tui.append("sys", text.toString());
            }
            case "/plugins" -> {
                StringBuilder text = new StringBuilder("已装载插件：");
                for (Plugin plugin : Plugins.listPlugins()) {
                    text.append('\n').append("  ").append(plugin.name()).append(" — ").append(plugin.description());
                }
                if (!Plugins.listPluginCommands().isEmpty()) {
                    text.append("\n插件命令：");
                    Plugins.listPluginCommands().forEach((name, cmd) ->
                            text.append('\n').append("  /").append(name).append(" — ").append(cmd.description()));
                }
                tui.append("sys", text.toString());
            }
            case "/sessions" -> {
                List<Sessions.SessionRow> rows = sessions.list(chat.exportHistory());
                StringBuilder text = new StringBuilder("会话：");
                for (Sessions.SessionRow row : rows) {
                    text.append('\n').append(row.current() ? "* " : "  ")
                            .append(row.id()).append("（").append(row.count()).append(" 条消息）");
                }
                tui.append("sys", text.toString());
            }
            case "/exit" -> {
                return true;
            }
            default -> {
                String pluginOut = Plugins.execPluginCommand(command.replaceFirst("^/", ""), id == null ? "" : id);
                if (pluginOut != null) {
                    tui.append("sys", pluginOut);
                } else {
                    tui.append("sys", "未知命令：" + command + "（输入 /help 查看）");
                }
            }
        }
        updatePanel(tui, chat, sessions, config, usage);
        return false;
    }

    /** 右侧面板：模型、会话、上下文占用与本轮 / 累计 tokens。 */
    private static void updatePanel(Tui tui, Chat chat, Sessions sessions, Config config, Usage usage) {
        long ctx;
        try {
            ctx = Tui.estimateTokens(JSON.writeValueAsString(chat.exportHistory()));
        } catch (Exception e) {
            ctx = 0;
        }
        List<String> panel = new ArrayList<>();
        panel.add("模型  " + config.model());
        panel.add("MCP  " + (Mcp.mcpStatuses().isEmpty() ? "无" : Mcp.mcpStatuses().stream()
                .map(st -> st.error() != null ? st.server() + "(启动失败)" : st.server() + "(" + st.tools().size() + ")")
                .reduce((a, b) -> a + "、" + b).orElse("无")));
        panel.add("会话  " + sessions.currentId());
        String root = Permissions.permissionRoot().toString();
        panel.add("根目录  " + (Tui.displayWidth(root) <= 18 ? root : "…/" + Permissions.permissionRoot().getFileName()));
        int memoryBlocks = Memory.listMemories().stream().mapToInt(m -> Bm25.chunkEntry(m, 0).size()).sum();
        panel.add("记忆  " + Memory.listMemories().size() + " 条 / " + memoryBlocks + " 块");
        panel.add("指令  " + (Instructions.loadInstructions(Permissions.permissionRoot()).isEmpty() ? "无" : "已加载"));
        panel.add("──── 上下文 ────");
        panel.add(ctx + " / " + CONTEXT_WINDOW + " tokens");
        panel.add((long) Math.ceil((double) ctx / CONTEXT_WINDOW * 100) + "% used");
        panel.add("──── 本轮 ────");
        panel.add((usage.round + usage.live) + " tokens");
        panel.add("──── 累计 ────");
        panel.add(usage.cum + " tokens");
        panel.add("插件  " + (Plugins.listPlugins().isEmpty() ? "无" : Plugins.listPlugins().stream()
                .map(Plugin::name).reduce((a, b) -> a + "、" + b).orElse("无")));
        List<String> todos = Todos.formatTodos();
        panel.add("──── TODO ────");
        if (todos.isEmpty()) {
            panel.add("（暂无任务）");
        } else {
            panel.addAll(todos);
        }
        tui.setPanel(panel);
    }

    /** 能力总览（Day 28 收官）：一眼看清这台 Agent 会什么。 */
    private static String capabilities() {
        StringBuilder text = new StringBuilder("Garland 能力总览：");
        text.append("\n  对话     流式多轮 / 工具调用循环 / 历史压缩");
        text.append("\n  路由     多模型（主/摘要/子 Agent，失败降级）");
        text.append("\n  工具     ").append(Tools.toProviderTools().size()).append(" 个已注册（文件/shell/search/fetch/git/verify/…）");
        text.append("\n  安全     权限 ask·allow·deny + 目录隔离 + 敏感脱敏 + 命令沙箱 + /undo");
        text.append("\n  会话     多会话 + 持久化 + /checkpoint 快照回滚");
        text.append("\n  记忆     AGENTS.md 指令 + 长期记忆（BM25）+ 自动唤起 + 轻 RAG");
        text.append("\n  扩展     技能（/use）+ 插件（plugins/*.jar）+ MCP + 能力包（/prompt）");
        text.append("\n  协作     TODO 规划 / 串行 + 并行子代理 / Plan 模式");
        text.append("\n  评测     evals 用例跑批（/eval 或 eval 模式）");
        text.append("\n  形态     TUI / Web(SSE) / print / json / rpc / eval");
        return text.toString();
    }

    /** print / json 模式没带问题参数时，从 stdin 读一行。 */
    private static String readQuestionFromStdin() throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = in.readLine();
        return line == null ? "" : line.trim();
    }

    /** 退出前保存：default 会话先取个随机名，全部落盘；返回要在正常屏幕上打印的提示行。 */
    private static List<String> saveOnExit(Chat chat, Sessions sessions) {
        List<String> messages = new ArrayList<>();
        try {
            String generatedId = sessions.nameDefault(chat.exportHistory());
            Sessions.SessionData data = sessions.dump(chat.exportHistory());
            Path file = Storage.saveSessions(data);
            messages.add("（退出前已保存 " + data.sessions().size() + " 个会话到 " + file + "）");
            if (generatedId != null) {
                messages.add("（会话 ID：" + generatedId + "，重启后可用 /load 再用 /open " + generatedId + " 打开）");
            }
        } catch (Exception e) {
            messages.add("退出前保存失败：" + e.getMessage());
        }
        return messages;
    }
}

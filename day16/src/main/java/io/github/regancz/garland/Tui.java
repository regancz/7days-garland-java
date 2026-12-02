package io.github.regancz.garland;

import org.jline.reader.EndOfFileException;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.UserInterruptException;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 轻量 TUI：左侧消息流 + 右侧常驻用量面板 + 底部单行输入。
 * alt-screen 全屏、整帧重绘、中文按双宽对齐；窄终端（< 60 列）自动隐藏面板。
 * 输入编辑 / Ctrl-C / Ctrl-D 交给 JLine3（对位原作的 pi-tui）。
 */
public final class Tui implements AutoCloseable {

    /** 右侧固定宽度信息栏；窄终端下自动隐藏。 */
    static final int PANEL_WIDTH = 28;
    private static final int MIN_WIDTH_FOR_PANEL = 60;
    /** 转录最多保留的行数，防长会话把内存和整帧重绘拖垮（同原作 MAX_LINES）。 */
    private static final int MAX_LINES = 1000;

    /** ASCII 转义符 ESC（27）。 */
    private static final char ESC = 27;

    private final Terminal terminal;
    private final LineReader reader;
    private final PrintWriter out;
    /** headless（web 模式）：不进 alt-screen、不画帧，输出直打控制台。 */
    private final boolean headless;
    /** 转录行 [着色 kind, 文本]；整帧重绘取尾部塞进可视区。 */
    private final Deque<String[]> lines = new ArrayDeque<>();
    /** 流式增量的当前半行，遇换行才落进转录。 */
    private final StringBuilder pending = new StringBuilder();
    private String pendingKind = "model";
    private List<String> panelLines = List.of();
    private boolean closed;

    public Tui() throws IOException {
        this(false);
    }

    public Tui(boolean headless) throws IOException {
        this.headless = headless;
        this.terminal = TerminalBuilder.builder().system(true).build();
        this.reader = LineReaderBuilder.builder().terminal(terminal).build();
        this.out = terminal.writer();
        if (!headless) {
            out.print(ESC + "[?1049h" + ESC + "[?25l"); // 进 alt-screen、藏光标
            out.flush();
        }
    }

    /**
     * 简易 token 估算：中文 1 字约 1 token、英文约 4 字符 1 token，混合取 2 字符 1 token（同原作）。
     */
    static long estimateTokens(String text) {
        return (text.codePointCount(0, text.length()) + 1) / 2;
    }

    /** 追加整行（或含换行的多行）转录并重绘。kind ∈ user|model|tool|sys。 */
    public synchronized void append(String kind, String text) {
        flushPending();
        for (String part : text.split("\n", -1)) {
            pushLine(kind, part);
        }
        if (headless) {
            System.out.println(text);
            return;
        }
        draw();
    }

    /** 流式增量：并入当前半行，遇换行落成转录行。 */
    public synchronized void appendInline(String kind, String text) {
        if (headless) {
            System.out.print(text);
            return;
        }
        if (!pending.isEmpty() && !kind.equals(pendingKind)) {
            flushPending();
        }
        pendingKind = kind;
        pending.append(text);
        int nl;
        while ((nl = pending.indexOf("\n")) != -1) {
            pushLine(pendingKind, pending.substring(0, nl));
            pending.delete(0, nl + 1);
        }
        draw();
    }

    /** 一轮流式结束：半行落地。 */
    public synchronized void finishLine() {
        flushPending();
        if (headless) {
            System.out.println();
            return;
        }
        draw();
    }

    /** 更新右侧面板内容并重绘。 */
    public synchronized void setPanel(List<String> panel) {
        this.panelLines = panel;
        if (!headless) {
            draw();
        }
    }

    /** 读一行输入（底部输入行，带编辑）；Ctrl-C / Ctrl-D 向上抛给 Main 决定退出。 */
    public String readLine(String prompt) throws UserInterruptException, EndOfFileException {
        return reader.readLine(prompt);
    }

    /** 输入行上的确认（y/N）：Day 7 起接管工具执行确认。 */
    public boolean confirm(String prompt) {
        try {
            String answer = readLine(Color.paint("sys", prompt + " [y/N] "));
            return answer != null && (answer.trim().equals("y") || answer.trim().equals("Y"));
        } catch (UserInterruptException | EndOfFileException e) {
            return false;
        }
    }

    /** 整帧重绘：主区尾部若干行 + 右栏 + 底部输入行。 */
    public synchronized void draw() {
        if (closed || headless) {
            return;
        }
        int width = Math.max(30, terminal.getWidth());
        int height = Math.max(6, terminal.getHeight());
        boolean panelVisible = width >= MIN_WIDTH_FOR_PANEL;
        int leftWidth = panelVisible ? width - PANEL_WIDTH - 1 : width;
        int contentRows = height - 1; // 底行留给输入

        List<String[]> snapshot = new ArrayList<>(lines);
        if (!pending.isEmpty()) {
            snapshot.add(new String[] {pendingKind, pending.toString()});
        }
        int start = Math.max(0, snapshot.size() - contentRows);

        StringBuilder frame = new StringBuilder(ESC + "[H"); // 回行首
        for (int row = 0; row < contentRows; row++) {
            String[] line = start + row < snapshot.size() ? snapshot.get(start + row) : new String[] {"sys", ""};
            String text = truncate(line[1], leftWidth);
            frame.append(Color.paint(line[0], text)).append(pad(leftWidth - displayWidth(text)));
            if (panelVisible) {
                String right = truncate(row < panelLines.size() ? panelLines.get(row) : "", PANEL_WIDTH - 1);
                frame.append(Color.paint("sys", "│"))
                        .append(Color.paint("sys", right))
                        .append(pad(PANEL_WIDTH - 1 - displayWidth(right)));
            }
            frame.append(ESC + "[K\n");
        }
        frame.append(ESC + "[K"); // 输入行清空，等 LineReader 画提示符
        out.print(frame);
        out.flush();
    }

    /** 恢复终端（退出 alt-screen、光标归还）；幂等。 */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (!headless) {
            out.print(ESC + "[?25h" + ESC + "[?1049l");
            out.flush();
        }
        try {
            terminal.close();
        } catch (IOException ignore) {
            // 终端关闭失败不影响退出
        }
    }

    private void flushPending() {
        if (!pending.isEmpty()) {
            pushLine(pendingKind, pending.toString());
            pending.setLength(0);
        }
    }

    /** 入转录并封顶（超限丢最早的行）。 */
    private void pushLine(String kind, String text) {
        lines.addLast(new String[] {kind, text});
        while (lines.size() > MAX_LINES) {
            lines.removeFirst();
        }
    }

    /** 终端显示宽度：中日韩全角字符按 2 列计（近似，够对齐用）。 */
    static int displayWidth(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            width += isWide(cp) ? 2 : 1;
            i += Character.charCount(cp);
        }
        return width;
    }

    private static boolean isWide(int cp) {
        return cp >= 0x1100 && (cp <= 0x115F
                || (cp >= 0x2E80 && cp <= 0xA4CF)
                || (cp >= 0xAC00 && cp <= 0xD7A3)
                || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFE30 && cp <= 0xFE6F)
                || (cp >= 0xFF00 && cp <= 0xFF60)
                || (cp >= 0xFFE0 && cp <= 0xFFE6)
                || (cp >= 0x20000 && cp <= 0x3FFFD));
    }

    /** 按显示宽度截断。 */
    static String truncate(String text, int maxWidth) {
        if (displayWidth(text) <= maxWidth) {
            return text;
        }
        StringBuilder result = new StringBuilder();
        int width = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int w = isWide(cp) ? 2 : 1;
            if (width + w > maxWidth) {
                break;
            }
            result.appendCodePoint(cp);
            width += w;
            i += Character.charCount(cp);
        }
        return result.toString();
    }

    private static String pad(int count) {
        return " ".repeat(Math.max(0, count));
    }
}

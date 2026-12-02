package io.github.regancz.garland;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;

/**
 * 执行前确认：读一行，y / Y 放行。
 * 独立成函数是为 Day 8 的权限模型预留替换点（ask / allow / deny 就近接管）。
 */
public final class Confirm {

    /** 确认函数的替换点：Day 7 TUI 把它接到输入行，Day 8 权限模型接棒。 */
    private static volatile Predicate<String> confirmFn;

    private Confirm() {}

    /** 注入确认实现（不注入则用默认的逐字节读 stdin）。 */
    public static void setConfirmFn(Predicate<String> fn) {
        confirmFn = fn;
    }

    /**
     * 打印 prompt + [y/N] 询问用户；y / Y 为真，其余（含 EOF）为假。
     * 默认实现逐字节读 stdin 到换行为止——REPL 的 BufferedReader 和这里不能同时
     * 缓冲同一个 System.in，否则会把用户的下一行输入提前吞进缓冲区。
     */
    public static boolean confirm(String prompt) {
        Predicate<String> fn = confirmFn;
        if (fn != null) {
            return fn.test(prompt);
        }
        System.out.print(Color.paint("sys", prompt + " [y/N] "));
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            int b;
            while ((b = System.in.read()) != -1 && b != '\n') {
                bytes.write(b);
            }
            String line = bytes.toString(StandardCharsets.UTF_8).trim();
            return line.equals("y") || line.equals("Y");
        } catch (IOException e) {
            return false;
        }
    }
}

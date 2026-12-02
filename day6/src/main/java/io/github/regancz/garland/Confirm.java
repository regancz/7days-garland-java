package io.github.regancz.garland;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 执行前确认：读一行，y / Y 放行。
 * 独立成函数是为 Day 8 的权限模型预留替换点（ask / allow / deny 就近接管）。
 */
public final class Confirm {

    private Confirm() {}

    /**
     * 打印 prompt + [y/N] 询问用户；y / Y 为真，其余（含 EOF）为假。
     * 逐字节读 stdin 到换行为止——REPL 的 BufferedReader 和这里不能同时
     * 缓冲同一个 System.in，否则会把用户的下一行输入提前吞进缓冲区。
     */
    public static boolean confirm(String prompt) {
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

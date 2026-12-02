package io.github.regancz.garland;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 项目指令（Day 10）：读取根目录的 AGENTS.md，全量注入 system prompt。 */
public final class Instructions {

    private Instructions() {}

    /** 读取项目根目录的 AGENTS.md；没有项目指令时返回空文本。 */
    public static String loadInstructions(Path root) {
        try {
            return Files.readString(root.resolve("AGENTS.md"), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }
}

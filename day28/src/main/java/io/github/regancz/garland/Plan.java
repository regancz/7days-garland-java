package io.github.regancz.garland;

import java.util.List;

/**
 * 规划模式（Day 20）：动手之前先想清楚。进入后工具收敛为只读白名单、
 * system prompt 追加规划纪律；退出后两者一并恢复。
 */
public final class Plan {

    /** 规划模式只许看不许动的工具。 */
    static final List<String> READONLY_TOOLS = List.of("ls", "read", "glob", "search", "memory_search");

    /** 规划纪律：产出计划、等待确认，不执行修改。 */
    static final String PLAN_PROMPT = """
            当前处于规划模式：只分析、不动手。先用只读工具把现状摸清楚，
            最后输出一份可执行的计划（步骤、涉及文件、验证方式），等待用户确认后再执行。""";

    private static boolean active;
    /** 进入前的可见性快照：退出恢复它，而不是一刀切恢复全集。 */
    private static List<String> previous;

    private Plan() {}

    public static boolean active() {
        return active;
    }

    /** 进入规划模式：收敛工具 + 挂规划纪律。 */
    public static void enter(Chat chat) {
        if (!active) {
            previous = Tools.visible();
        }
        active = true;
        Tools.setVisibleTools(READONLY_TOOLS);
        chat.setPlanInstructions(PLAN_PROMPT);
    }

    /** 退出规划模式：恢复工具全集、摘掉纪律。 */
    public static void exit(Chat chat) {
        active = false;
        Tools.setVisibleTools(previous);
        previous = null;
        chat.setPlanInstructions("");
    }

    /** 规划模式是外层约束：技能切换等改动后重新收敛。 */
    public static void reassert() {
        if (active) {
            Tools.setVisibleTools(READONLY_TOOLS);
        }
    }
}

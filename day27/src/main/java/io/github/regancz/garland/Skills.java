package io.github.regancz.garland;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 技能系统（Day 11）：skills/ 目录一个子目录一个技能（SKILL.md = 头部
 * description / 工具白名单 + 指令正文）。`/use <name>` 激活：挂技能指令、
 * 注册技能自带工具、按白名单收敛模型可见工具；`/unuse` 卸载。
 * Java 无运行时热加载源码：技能自带工具是预编译 Tool 类，按技能名注册
 * （drop-in 加载留给 Day 16 插件系统）。
 */
public final class Skills {

    /** 一个技能：指令 + 自带工具 + 内置工具白名单（空 = 不收敛）。 */
    public record Skill(String name, String description, String instructions,
                        List<Tool> tools, List<String> builtinTools) {}

    /** 技能目录（运行目录下）。 */
    static final Path SKILLS_DIR = Path.of("skills");

    /** 预编译的技能自带工具，按技能名挂载（动态语言可热加载工具文件）。 */
    private static final Map<String, List<Tool>> SKILL_TOOLS = Map.of(
            "code-review", List.of(new GitDiffTool()));

    private static List<Skill> skills = new ArrayList<>();
    private static Skill active;

    private Skills() {}

    /** 扫描 skills/ 目录；解析 / 加载失败的技能直接跳过。 */
    public static List<Skill> loadSkills() {
        skills = new ArrayList<>();
        if (!Files.isDirectory(SKILLS_DIR)) {
            return skills;
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(SKILLS_DIR)) {
            for (Path dir : entries) {
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                String name = dir.getFileName().toString();
                try {
                    String raw = Files.readString(dir.resolve("SKILL.md"), StandardCharsets.UTF_8);
                    Skill skill = parseSkill(name, raw);
                    skills.add(skill);
                } catch (Exception e) {
                    System.err.println("技能 " + name + " 加载失败：" + e.getMessage());
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("读取 skills/ 目录失败：" + e.getMessage(), e);
        }
        return skills;
    }

    /** 解析 SKILL.md：头部 `---` 块放 description / `- 工具` 白名单，两条 `---` 之间是指令正文。 */
    static Skill parseSkill(String name, String raw) {
        List<String> lines = new ArrayList<>(List.of(raw.split("\n", -1)));
        String description = "";
        List<String> builtinTools = new ArrayList<>();
        if (!lines.isEmpty() && lines.get(0).trim().equals("---")) {
            int end = 1;
            while (end < lines.size() && !lines.get(end).trim().equals("---")) {
                String line = lines.get(end).trim();
                if (line.startsWith("description:")) {
                    description = line.substring("description:".length()).trim();
                } else if (line.startsWith("-")) {
                    builtinTools.add(line.replaceFirst("^-\\s*", "").trim());
                }
                end++;
            }
            lines.subList(0, Math.min(end + 1, lines.size())).clear();
        }
        String instructions = String.join("\n", lines).trim();
        return new Skill(name, description, instructions, SKILL_TOOLS.getOrDefault(name, List.of()), builtinTools);
    }

    /** 注册一个技能（能力包装载用）；重名跳过。 */
    public static void registerSkill(Skill skill) {
        if (skills.stream().anyMatch(s -> s.name().equals(skill.name()))) {
            System.err.println("技能 " + skill.name() + " 重名，已跳过");
            return;
        }
        skills.add(skill);
    }

    public static List<Skill> listSkills() {
        return skills;
    }


    /** /use 回显：技能名 + 自带工具 / 内置工具明细（同原作 describeActiveSkill）。 */
    public static String describeActiveSkill() {
        if (active == null) {
            return "无";
        }
        List<String> parts = new ArrayList<>();
        if (!active.tools().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Tool t : active.tools()) {
                names.add(t.name());
            }
            parts.add("自带工具：" + String.join("、", names));
        }
        if (!active.builtinTools().isEmpty()) {
            parts.add("内置工具：" + String.join("、", active.builtinTools()));
        }
        return parts.isEmpty() ? active.name() : active.name() + "（" + String.join("；", parts) + "）";
    }

    public static Skill activeSkill() {
        return active;
    }

    /**
     * 激活技能：先卸掉上一个，再注册本技能自带工具（默认 ask 策略），
     * 并按白名单收敛模型可见工具（空名单 = 不收敛）。
     */
    public static void useSkill(String name) {
        Skill skill = skills.stream().filter(s -> s.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知技能：" + name));
        deactivate();
        for (Tool tool : skill.tools()) {
            Permissions.ensureToolPolicy(tool.name(), Permissions.Policy.ask);
            Tools.registerTool(Tools.gated(tool)); // 技能自带工具统一过闸门
        }
        if (skill.builtinTools().isEmpty()) {
            Tools.setVisibleTools(null);
        } else {
            List<String> visible = new ArrayList<>(skill.builtinTools());
            for (Tool tool : skill.tools()) {
                visible.add(tool.name());
            }
            Tools.setVisibleTools(visible);
        }
        Plan.reassert(); // 规划模式是外层约束
        active = skill;
    }

    /** 卸载当前技能：移除自带工具、恢复工具可见性。 */
    public static void unuseSkill() {
        deactivate();
    }

    private static void deactivate() {
        if (active == null) {
            return;
        }
        for (Tool tool : active.tools()) {
            Tools.unregisterTool(tool.name());
        }
        active = null;
        Tools.setVisibleTools(null);
        Plan.reassert(); // 规划模式是外层约束
    }

    /** code-review 技能自带工具：git diff HEAD 的摘要 + 逐行 diff。 */
    private static final class GitDiffTool implements Tool {
        public String name() { return "git_diff"; }
        public String description() {
            return "获取当前未提交的代码改动（git diff HEAD），输出文件级摘要与逐行 diff。审查代码时必须先用它看改动。";
        }
        public com.fasterxml.jackson.databind.JsonNode parametersSchema() {
            return Tools.emptyObjectSchema();
        }
        public String run(Map<String, Object> args) throws Exception {
            Process process = new ProcessBuilder("git", "diff", "HEAD")
                    .redirectErrorStream(true)
                    .start();
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "git diff 失败：超时";
            }
            if (stdout.trim().isEmpty()) {
                return "（当前没有未提交的改动）";
            }
            List<String> files = new ArrayList<>();
            for (String line : stdout.trim().split("\n")) {
                if (line.startsWith("diff --git")) {
                    files.add(line.replace("diff --git a/", "").replaceFirst(" b/.+$", ""));
                }
            }
            String head = "改动了 " + files.size() + " 个文件：" + String.join("、", files) + "\n";
            String diff = stdout.length() > 4000
                    ? stdout.substring(0, 4000) + "\n...(diff 过长已截断，原 " + stdout.length() + " 字符)"
                    : stdout;
            return head + diff;
        }
    }
}

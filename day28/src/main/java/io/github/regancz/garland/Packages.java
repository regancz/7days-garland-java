package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 打包分发（Day 27）：一个目录 = 一份可分享的能力包——
 * `packages/&lt;名&gt;/garlandpack.json` 声明提示词模板与技能目录，
 * 启动时装载，`/prompt &lt;键&gt;` 展开模板发进对话。
 */
public final class Packages {

    /** 能力包目录。 */
    static final Path PACKAGES_DIR = Path.of("packages");

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 一份能力包清单。 */
    public record GarlandPack(String name, String description, Map<String, String> prompts, List<String> skills) {}

    private static List<GarlandPack> packs = new ArrayList<>();
    /** 扁平化的提示词模板：包名.键 与 裸键 都能引用。 */
    private static Map<String, String> prompts = new LinkedHashMap<>();

    private Packages() {}

    /** 扫描 packages 下各包的 garlandpack.json，装载模板并注册包内技能。 */
    public static void load() {
        packs = new ArrayList<>();
        prompts = new LinkedHashMap<>();
        if (!Files.isDirectory(PACKAGES_DIR)) {
            return;
        }
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(PACKAGES_DIR)) {
            for (Path dir : dirs) {
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                Path manifest = dir.resolve("garlandpack.json");
                if (!Files.exists(manifest)) {
                    continue;
                }
                try {
                    GarlandPack pack = JSON.readValue(manifest.toFile(), GarlandPack.class);
                    if (pack == null || pack.name() == null) {
                        throw new IllegalArgumentException("缺少 name");
                    }
                    packs.add(pack);
                    Map<String, String> packPrompts = pack.prompts() == null ? Map.of() : pack.prompts();
                    packPrompts.forEach((key, text) -> {
                        prompts.put(pack.name() + "." + key, text);
                        prompts.putIfAbsent(key, text);
                    });
                    for (String skillName : pack.skills() == null ? List.<String>of() : pack.skills()) {
                        loadPackSkill(dir, skillName);
                    }
                } catch (Exception e) {
                    System.err.println("能力包 " + dir.getFileName() + " 装载失败：" + e.getMessage());
                }
            }
        } catch (Exception e) {
            System.err.println("packages/ 目录读取失败：" + e.getMessage());
        }
    }

    /** 包内技能：packages/<包>/skills/<名>/SKILL.md → 注册进技能列表。 */
    private static void loadPackSkill(Path packDir, String skillName) {
        Path skillFile = packDir.resolve("skills").resolve(skillName).resolve("SKILL.md");
        try {
            Skills.Skill skill = Skills.parseSkill(skillName, Files.readString(skillFile, StandardCharsets.UTF_8));
            Skills.registerSkill(skill);
        } catch (Exception e) {
            System.err.println("能力包技能 " + skillName + " 加载失败：" + e.getMessage());
        }
    }

    /** 展开提示词模板；未知键返回 null。 */
    public static String expandPrompt(String key) {
        return prompts.get(key);
    }

    public static List<GarlandPack> list() {
        return packs;
    }

    public static Map<String, String> prompts() {
        return prompts;
    }
}

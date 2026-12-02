package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Checkpoints（Day 23）：给对话历史拍照——任意时刻 `/checkpoint` 存快照，
 * `/restore` 回到过去。单步 undo（Day 8）管文件，checkpoints 管会话，
 * 两种「后悔药」各管一层。
 */
public final class Checkpoints {

    static final Path FILE = Path.of(".garland/checkpoints.json");
    /** 快照最多留几份：够回滚又不至于把磁盘写胖。 */
    static final int MAX_CHECKPOINTS = 20;

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 一份快照：名字 + 时间 + 完整历史。 */
    public record Checkpoint(String id, String name, String savedAt, List<Message> messages) {}

    private Checkpoints() {}

    /** 存快照，返回 id。 */
    public static String save(String name, List<Message> history) throws Exception {
        List<Checkpoint> all = loadAll();
        String id = Instant.now().toEpochMilli() + "-" + (all.size() + 1);
        String label = (name == null || name.isBlank()) ? "快照 " + (all.size() + 1) : name.trim();
        all.add(new Checkpoint(id, label, Instant.now().toString(), new ArrayList<>(history)));
        while (all.size() > MAX_CHECKPOINTS) {
            all.remove(0); // 只留最近的若干份
        }
        persist(all);
        return id;
    }

    /** 列出全部快照（新→旧）。 */
    public static List<Checkpoint> list() {
        List<Checkpoint> all = loadAll();
        List<Checkpoint> reversed = new ArrayList<>(all);
        java.util.Collections.reverse(reversed);
        return reversed;
    }

    /** 取回快照里的历史；未知 id / 坏档报可读错误。 */
    public static List<Message> restore(String id) {
        List<Checkpoint> all = loadAll();
        for (Checkpoint checkpoint : all) {
            if (checkpoint.id().equals(id)) {
                return checkpoint.messages();
            }
        }
        throw new IllegalArgumentException("未知快照：" + id);
    }

    private static List<Checkpoint> loadAll() {
        if (!Files.exists(FILE)) {
            return new ArrayList<>();
        }
        try {
            Map<String, Object> value = JSON.readValue(FILE.toFile(), new TypeReference<Map<String, Object>>() {});
            Object raw = value.get("checkpoints");
            if (!(raw instanceof List<?>)) {
                throw new IllegalArgumentException("checkpoints.json 格式无效");
            }
            List<Checkpoint> parsed = JSON.convertValue(raw, new TypeReference<List<Checkpoint>>() {});
            List<Checkpoint> valid = new ArrayList<>();
            for (Checkpoint checkpoint : parsed) {
                if (checkpoint == null || checkpoint.id() == null || checkpoint.messages() == null) {
                    throw new IllegalArgumentException("checkpoints.json 格式无效");
                }
                valid.add(checkpoint);
            }
            return valid;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("checkpoints.json 格式无效");
        }
    }

    private static void persist(List<Checkpoint> all) throws Exception {
        Files.createDirectories(FILE.getParent());
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("checkpoints", all);
        Files.writeString(FILE, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value) + "\n",
                StandardCharsets.UTF_8);
    }
}

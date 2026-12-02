package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单步撤销（Day 8）：写盘前备份最近一次文件状态到 .garland/undo.json，
 * /undo 恢复；只留一份快照——撤销的就是「最近一次」写入。
 */
public final class Undo {

    static final Path UNDO_FILE = Path.of(".garland/undo.json");

    private static final ObjectMapper JSON = new ObjectMapper();

    private Undo() {}

    /** 写盘前保存最近一次文件状态；content 为 null 表示文件原先不存在。 */
    public static void backup(Path file, String content) throws IOException {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("path", Permissions.permissionRoot().relativize(file).toString().replace('\\', '/'));
        record.put("content", content);
        Files.createDirectories(UNDO_FILE.getParent());
        Files.writeString(UNDO_FILE,
                JSON.writerWithDefaultPrettyPrinter().writeValueAsString(record) + "\n",
                StandardCharsets.UTF_8);
    }

    /** 恢复最近一次写入前的状态，成功后删除快照，避免重复撤销。 */
    public static String undo() {
        if (!Files.exists(UNDO_FILE)) {
            return "没有可撤销的写入";
        }
        Map<String, Object> record;
        try {
            record = JSON.readValue(UNDO_FILE.toFile(), new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new RuntimeException("撤销记录读取失败：" + e.getMessage(), e);
        }
        Object pathValue = record.get("path");
        Object content = record.get("content");
        if (!(pathValue instanceof String path) || (content != null && !(content instanceof String))) {
            throw new IllegalArgumentException("撤销记录格式无效");
        }
        Path file = Permissions.safePath(path);
        try {
            if (content == null) {
                Files.deleteIfExists(file); // 新文件的撤销 = 删掉它
            } else {
                if (file.getParent() != null) {
                    Files.createDirectories(file.getParent());
                }
                Files.writeString(file, (String) content, StandardCharsets.UTF_8);
            }
            Files.deleteIfExists(UNDO_FILE);
        } catch (IOException e) {
            throw new RuntimeException("撤销失败：" + e.getMessage(), e);
        }
        return "已撤销对 " + path + " 的最近一次写入";
    }
}

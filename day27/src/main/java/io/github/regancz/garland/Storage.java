package io.github.regancz.garland;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 会话持久化：全部会话与当前 ID 落 .garland/sessions.json。 */
public final class Storage {

    static final Path SESSION_FILE = Path.of(".garland/sessions.json");

    private static final ObjectMapper JSON = new ObjectMapper();

    private Storage() {}

    /** 保存全部会话，返回存档路径。 */
    public static Path saveSessions(Sessions.SessionData data) throws Exception {
        Files.createDirectories(SESSION_FILE.getParent());
        Files.writeString(SESSION_FILE,
                JSON.writerWithDefaultPrettyPrinter().writeValueAsString(data) + "\n",
                StandardCharsets.UTF_8);
        return SESSION_FILE;
    }

    /** 读取存档；文件缺失 / JSON 损坏抛出可读异常。 */
    public static Sessions.SessionData loadSessions() {
        if (!Files.exists(SESSION_FILE)) {
            throw new RuntimeException("会话存档不存在：" + SESSION_FILE);
        }
        try {
            return JSON.readValue(SESSION_FILE.toFile(), Sessions.SessionData.class);
        } catch (Exception e) {
            throw new RuntimeException("会话存档损坏：" + e.getMessage(), e);
        }
    }
}

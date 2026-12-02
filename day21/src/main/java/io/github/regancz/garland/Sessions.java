package io.github.regancz.garland;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** 多会话集合；Day 6 起支持整个集合的序列化与恢复。 */
public class Sessions {

    private static final Pattern ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]+$");

    private final Map<String, List<Message>> items = new LinkedHashMap<>();
    private String current = "default";

    public Sessions() {
        items.put("default", new ArrayList<>());
    }

    public String currentId() {
        return current;
    }

    /** 首次退出时给 default 会话取个随机名，存档里不留「default」这种占位名。 */
    public String nameDefault(List<Message> currentMessages) {
        if (!current.equals("default")) {
            return null;
        }
        String id;
        do {
            id = UUID.randomUUID().toString().substring(0, 8);
        } while (items.containsKey(id));
        items.remove("default");
        items.put(id, currentMessages);
        current = id;
        return id;
    }

    /** 新建并切换到会话 id；当前对话先落回集合。 */
    public List<Message> create(String id, List<Message> currentMessages) {
        checkId(id);
        if (items.containsKey(id)) {
            throw new IllegalArgumentException("会话 " + id + " 已存在");
        }
        items.put(current, currentMessages);
        items.put(id, new ArrayList<>());
        current = id;
        return new ArrayList<>();
    }

    /** 切换到会话 id，返回它的历史；当前对话先落回集合。 */
    public List<Message> open(String id, List<Message> currentMessages) {
        checkId(id);
        if (id.equals(current)) {
            items.put(id, currentMessages);
            return currentMessages;
        }
        List<Message> messages = items.get(id);
        if (messages == null) {
            throw new IllegalArgumentException("会话 " + id + " 不存在");
        }
        items.put(current, currentMessages);
        current = id;
        return messages;
    }

    /** 列出会话（id / 消息数 / 是否当前），按 id 排序。 */
    public List<SessionRow> list(List<Message> currentMessages) {
        items.put(current, currentMessages);
        List<SessionRow> rows = new ArrayList<>();
        items.forEach((id, messages) -> rows.add(new SessionRow(id, messages.size(), id.equals(current))));
        rows.sort(Comparator.comparing(SessionRow::id));
        return rows;
    }

    /** 导出全部会话与当前 ID，供落盘。 */
    public SessionData dump(List<Message> currentMessages) {
        items.put(current, currentMessages);
        return new SessionData(current, new LinkedHashMap<>(items));
    }

    /** 从存档恢复全部会话，返回当前会话的历史；先整体验收，不合格不动现有状态。 */
    public List<Message> restore(SessionData data) {
        if (data == null || data.current() == null || data.sessions() == null
                || !data.sessions().containsKey(data.current())) {
            throw new IllegalArgumentException("存档不是有效的多会话数据");
        }
        for (Map.Entry<String, List<Message>> entry : data.sessions().entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IllegalArgumentException("存档不是有效的多会话数据");
            }
        }
        items.clear();
        items.putAll(data.sessions());
        current = data.current();
        return items.get(current);
    }

    private static void checkId(String id) {
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("会话 ID 只能包含字母、数字、短横线和下划线");
        }
    }

    /** 一行会话概览。 */
    public record SessionRow(String id, int count, boolean current) {}

    /** 存档形态：全部会话 + 当前 ID。 */
    public record SessionData(String current, Map<String, List<Message>> sessions) {}
}

package io.github.regancz.garland;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 评测回路（Day 25）：evals/*.json 放用例（prompt + 期望关键词），
 * /eval 跑批给出 n/m 通过率——改提示词、换模型、动工具之后，
 * 用它回答「真的变好了吗」。跑批不污染对话：结束后恢复原历史。
 */
public final class Eval {

    /** 用例目录。 */
    static final Path EVALS_DIR = Path.of("evals");

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 一条用例：问一句，看回答里有没有期望关键词。 */
    public record Case(String prompt, String expect) {}

    /** 一条结果。 */
    public record Result(Case evalCase, boolean passed, String reply) {}

    private Eval() {}

    /** 加载 evals/<name>.json（缺省 default）。 */
    public static List<Case> load(String name) {
        String file = (name == null || name.isBlank()) ? "default" : name.trim();
        Path path = EVALS_DIR.resolve(file + ".json");
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("用例文件不存在：" + path);
        }
        try {
            List<Case> cases = JSON.readValue(path.toFile(), new TypeReference<List<Case>>() {});
            if (cases == null || cases.stream().anyMatch(c -> c == null || c.prompt() == null || c.expect() == null)) {
                throw new IllegalArgumentException("用例格式无效：" + path);
            }
            return cases;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("用例格式无效：" + path);
        }
    }

    /**
     * 跑批：逐条问答，回答包含期望关键词即通过；跑完恢复原历史。
     * 串行执行——评测要可复现，并行会把限速搅成随机变量。
     */
    public static List<Result> run(Chat chat, List<Case> cases) {
        List<Message> snapshot = chat.exportHistory();
        List<Result> results = new ArrayList<>();
        try {
            for (Case evalCase : cases) {
                StringBuilder reply = new StringBuilder();
                chat.streamReply(evalCase.prompt(), event -> {
                    if (event instanceof StreamEvent.TextDelta text
                            && !text.text().startsWith("\n[调用工具")
                            && !text.text().startsWith("\n[历史压缩")) {
                        reply.append(text.text());
                    }
                });
                String answer = reply.toString();
                boolean passed = answer.toLowerCase().contains(evalCase.expect().toLowerCase());
                results.add(new Result(evalCase, passed, answer));
            }
        } finally {
            chat.importHistory(snapshot); // 评测是旁路，跑完不留痕
        }
        return results;
    }

    /** 结果汇总文本。 */
    public static String format(String name, List<Result> results) {
        long passed = results.stream().filter(Result::passed).count();
        StringBuilder text = new StringBuilder("评测 " + name + "：" + passed + "/" + results.size() + " 通过");
        for (Result result : results) {
            String prompt = result.evalCase().prompt().replace('\n', ' ');
            String shortPrompt = prompt.length() > 24 ? prompt.substring(0, 24) + "…" : prompt;
            text.append('\n').append(result.passed() ? "  ✓ " : "  ✗ ")
                    .append(shortPrompt).append(" → 期望「").append(result.evalCase().expect()).append("」");
            if (!result.passed()) {
                String reply = result.reply().replace('\n', ' ');
                text.append("，回答「")
                        .append(reply.length() > 40 ? reply.substring(0, 40) + "…" : reply).append("」");
            }
        }
        return text.toString();
    }
}

package io.github.regancz.garland;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 运行配置：读 ./.env 与系统环境变量（系统环境变量优先）。
 * 按 PROVIDER 校验对应的 API Key，缺谁提示谁。
 */
public record Config(String provider, String baseURL, String apiKey, String model,
                         String summaryModel, String subModel) {

    /** 加载配置；缺少对应 API Key 时打印提示并退出（进程码 1）。 */
    public static Config load() {
        Map<String, String> env = new HashMap<>(readDotEnv());
        env.putAll(System.getenv()); // 系统环境变量优先

        String provider = env.getOrDefault("PROVIDER", "openai-compat").trim();
        if (provider.equals("anthropic")) {
            String apiKey = env.getOrDefault("ANTHROPIC_API_KEY", "").trim();
            String model = env.getOrDefault("ANTHROPIC_MODEL", "claude-opus-5-5").trim();
            if (apiKey.isEmpty()) {
                System.err.println("缺少 ANTHROPIC_API_KEY：请复制 .env.example 为 .env 并填写。");
                System.exit(1);
            }
            // baseURL 由 AnthropicProvider 读 ANTHROPIC_BASE_URL（网关场景），这里填空
            return new Config(provider, "", apiKey, model, auxModel(env, "GARLAND_MODEL_SUMMARY", model),
                    auxModel(env, "GARLAND_MODEL_SUB", model));
        }
        String baseURL = env.getOrDefault("OPENAI_BASE_URL", "https://api.deepseek.com").trim();
        String model = env.getOrDefault("OPENAI_MODEL", "deepseek-v4-flash").trim();
        String apiKey = env.getOrDefault("OPENAI_API_KEY", "").trim();
        if (apiKey.isEmpty()) {
            System.err.println("缺少 OPENAI_API_KEY：请复制 .env.example 为 .env 并填写。");
            System.exit(1);
        }
        return new Config(provider, baseURL, apiKey, model,
                auxModel(env, "GARLAND_MODEL_SUMMARY", model), auxModel(env, "GARLAND_MODEL_SUB", model));
    }

    /** 用途模型（Day 17）：未配置或为空则回落主模型。 */
    private static String auxModel(Map<String, String> env, String key, String fallback) {
        String value = env.getOrDefault(key, "").trim();
        return value.isEmpty() ? fallback : value;
    }

    /** 读取 ./.env：跳过空行与 # 注释，首个 = 切分，trim、去成对引号、去 \r；后者覆盖前者。 */
    static Map<String, String> readDotEnv() {
        Map<String, String> values = new HashMap<>();
        Path file = Path.of(".env");
        if (!Files.exists(file)) {
            return values;
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (String raw : lines) {
                String line = raw.replace("\r", "").trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1).trim();
                if (value.length() >= 2
                        && ((value.startsWith("\"") && value.endsWith("\""))
                            || (value.startsWith("'") && value.endsWith("'")))) {
                    value = value.substring(1, value.length() - 1);
                }
                values.put(key, value);
            }
        } catch (IOException e) {
            throw new RuntimeException("读取 .env 失败：" + e.getMessage(), e);
        }
        return values;
    }
}

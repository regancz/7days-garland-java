package io.github.regancz.garland;

/**
 * Provider 工厂：按 PROVIDER 构造底层实现，再按用途装配多模型路由（Day 17）。
 */
public final class Providers {

    private Providers() {}

    /** 主模型 + 可选的摘要 / 子 Agent 模型，统一路由进 Router。 */
    public static ChatProvider from(Config config) {
        ChatProvider main = base(config, config.model());
        ChatProvider summary = config.summaryModel().equals(config.model())
                ? null : base(config, config.summaryModel());
        ChatProvider sub = config.subModel().equals(config.model())
                ? null : base(config, config.subModel());
        return new Router(main, summary, sub);
    }

    private static ChatProvider base(Config config, String model) {
        return switch (config.provider()) {
            case "openai-compat" -> new OpenAICompatProvider(config.baseURL(), config.apiKey(), model);
            case "anthropic" -> new AnthropicProvider(config.apiKey(), model);
            default -> throw new IllegalArgumentException(
                    "不支持的 PROVIDER：" + config.provider() + "（合法值：openai-compat、anthropic）");
        };
    }
}

package io.github.regancz.garland;

/** Provider 工厂：按 PROVIDER 配置选择模型接入实现。 */
public final class Providers {

    private Providers() {}

    /** 按配置构造 ChatProvider；不认识的 PROVIDER 报错并列出合法值。 */
    public static ChatProvider from(Config config) {
        return switch (config.provider()) {
            case "openai-compat" -> new OpenAICompatProvider(config.baseURL(), config.apiKey(), config.model());
            case "anthropic" -> new AnthropicProvider(config.apiKey(), config.model());
            default -> throw new IllegalArgumentException(
                    "不支持的 PROVIDER：" + config.provider() + "（合法值：openai-compat、anthropic）");
        };
    }
}

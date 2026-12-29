package com.flashmall.ai.provider;

import io.agentscope.core.model.Model;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.extensions.model.openai.compat.deepseek.DeepSeekFormatter;
import org.springframework.stereotype.Component;

@Component
public class DeepSeekModelProvider implements AiModelProvider {

    @Override
    public String type() {
        return "deepseek";
    }

    @Override
    public Model createModel(AiModelConfig config, boolean streaming) {
        OpenAIChatModel.Builder builder = OpenAIChatModel.builder()
                .apiKey(config.apiKey() == null ? "" : config.apiKey())
                .baseUrl(config.baseUrl())
                .modelName(config.model())
                .stream(streaming)
                .formatter(new DeepSeekFormatter())
                .nativeStructuredOutput(false)
                .nativeStructuredOutputWithTools(false)
                .supportsToolChoiceSpecific(false);
        if (config.contextWindowTokens() > 0) {
            builder.contextWindowSize(config.contextWindowTokens());
        }
        return builder.build();
    }
}

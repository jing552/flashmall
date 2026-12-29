package com.flashmall.ai.provider;

import com.flashmall.ai.config.AiProperties;
import io.agentscope.core.model.Model;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class AiModelResolver {

    private static final Logger log = LoggerFactory.getLogger(AiModelResolver.class);

    private final AiProperties properties;
    private final Map<String, AiModelProvider> providers;
    private final Model chatModel;
    private final Model summaryModel;
    private final String providerName;
    private final String modelName;

    public AiModelResolver(AiProperties properties, java.util.List<AiModelProvider> providerList,
                           ObjectProvider<MockAiServer> mockAiServerProvider) {
        this.properties = properties;
        this.providers = providerList.stream()
                .collect(Collectors.toMap(AiModelProvider::type, Function.identity()));
        String configured = properties.provider().trim().toLowerCase();
        this.providerName = configured;
        String baseUrl = properties.baseUrl();
        String model = properties.model();
        String apiKey = properties.apiKey();
        if ("mock".equals(configured)) {
            MockAiServer mockServer = mockAiServerProvider.getIfAvailable();
            baseUrl = mockServer != null ? mockServer.baseUrl() : "http://127.0.0.1:19091";
            model = "mock-deepseek";
            apiKey = "mock-key";
            log.warn("AI provider is in mock mode; real DeepSeek API will not be called");
        } else if (apiKey == null || apiKey.isBlank()) {
            log.warn("DEEPSEEK_API_KEY is not configured; AI chat requests will fall back gracefully");
        }
        this.modelName = model;
        AiModelConfig config = new AiModelConfig(
                configured.equals("mock") ? "deepseek" : configured,
                baseUrl,
                apiKey,
                model,
                properties.contextWindowTokens(),
                properties.maxOutputTokens());
        AiModelProvider provider = providers.getOrDefault(config.provider(), providers.get("deepseek"));
        if (provider == null) {
            throw new IllegalStateException("No AI model provider registered for: " + configured);
        }
        this.chatModel = provider.createModel(config, true);
        this.summaryModel = provider.createModel(config, false);
    }

    public Model chatModel() {
        return chatModel;
    }

    public Model summaryModel() {
        return summaryModel;
    }

    public String providerName() {
        return providerName;
    }

    public String modelName() {
        return modelName;
    }

    public int contextWindowTokens() {
        if (properties.contextWindowTokens() > 0) {
            return properties.contextWindowTokens();
        }
        int modelWindow = chatModel.getContextWindowSize();
        return modelWindow > 0 ? modelWindow : 128_000;
    }

    public AiProperties properties() {
        return properties;
    }
}

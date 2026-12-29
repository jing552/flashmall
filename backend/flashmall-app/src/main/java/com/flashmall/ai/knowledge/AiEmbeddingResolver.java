package com.flashmall.ai.knowledge;

import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AiEmbeddingResolver {

    private static final Logger log = LoggerFactory.getLogger(AiEmbeddingResolver.class);

    private final AiEmbeddingProvider provider;

    public AiEmbeddingResolver(AiKnowledgeProperties properties, java.util.List<AiEmbeddingProvider> providers) {
        Map<String, AiEmbeddingProvider> registry = providers.stream()
                .collect(Collectors.toMap(AiEmbeddingProvider::type, Function.identity()));
        String configured = properties.embeddingProvider().trim().toLowerCase(Locale.ROOT);
        AiEmbeddingProvider resolved = registry.get(configured);
        if (resolved == null) {
            throw new IllegalStateException("No AI embedding provider registered for: " + configured);
        }
        this.provider = resolved;
        if ("mock".equals(configured)) {
            log.info("AI knowledge uses mock embedding provider; vectors are deterministic placeholders");
        } else {
            log.info("AI knowledge embedding provider={}, model={}, dimensions={}",
                    resolved.type(), resolved.model(), resolved.dimensions());
        }
    }

    public float[] embed(String text) {
        return provider.embed(text);
    }

    public String providerName() {
        return provider.type();
    }

    public String modelName() {
        return provider.model();
    }

    public int dimensions() {
        return provider.dimensions();
    }
}

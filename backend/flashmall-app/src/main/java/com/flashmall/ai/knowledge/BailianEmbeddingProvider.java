package com.flashmall.ai.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class BailianEmbeddingProvider implements AiEmbeddingProvider {

    private static final Logger log = LoggerFactory.getLogger(BailianEmbeddingProvider.class);

    private final AiKnowledgeProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public BailianEmbeddingProvider(AiKnowledgeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(10, properties.embeddingTimeoutSeconds())))
                .build();
    }

    @Override
    public String type() {
        return "bailian";
    }

    @Override
    public int dimensions() {
        return properties.embeddingDimensions();
    }

    @Override
    public String model() {
        return properties.embeddingModel();
    }

    @Override
    public float[] embed(String text) {
        String baseUrl = trim(properties.embeddingBaseUrl());
        String apiKey = trim(properties.embeddingApiKey());
        if (baseUrl.isEmpty() || apiKey.isEmpty()) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "知识库向量服务未配置");
        }
        String endpoint = baseUrl.endsWith("/embeddings")
                ? baseUrl
                : (baseUrl.endsWith("/") ? baseUrl + "embeddings" : baseUrl + "/embeddings");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.embeddingModel());
        body.put("input", List.of(text == null ? "" : text));
        if (properties.embeddingDimensions() > 0) {
            body.put("dimensions", properties.embeddingDimensions());
        }
        try {
            String requestJson = objectMapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(properties.embeddingTimeoutSeconds()))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("Bailian embedding request failed: status={}, body={}",
                        response.statusCode(), abbreviate(response.body()));
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "知识库检索暂不可用，请稍后再试");
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode embeddingNode = root.path("data").path(0).path("embedding");
            if (!embeddingNode.isArray() || embeddingNode.isEmpty()) {
                log.warn("Bailian embedding response has no vector: {}", abbreviate(response.body()));
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "知识库检索暂不可用，请稍后再试");
            }
            float[] vector = new float[embeddingNode.size()];
            for (int i = 0; i < embeddingNode.size(); i++) {
                vector[i] = (float) embeddingNode.get(i).asDouble();
            }
            return vector;
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "知识库检索暂不可用，请稍后再试");
        } catch (IOException | IllegalArgumentException ex) {
            log.warn("Bailian embedding request failed: {}", ex.getMessage());
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "知识库检索暂不可用，请稍后再试");
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String abbreviate(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() > 300 ? normalized.substring(0, 300) + "…" : normalized;
    }
}

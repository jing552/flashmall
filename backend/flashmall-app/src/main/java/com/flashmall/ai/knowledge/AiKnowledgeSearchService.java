package com.flashmall.ai.knowledge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.ai.knowledge.AiKnowledgeStore.KnowledgeChunkRow;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AiKnowledgeSearchService {

    private static final Logger log = LoggerFactory.getLogger(AiKnowledgeSearchService.class);
    private static final Set<String> DOC_TYPES = Set.of(
            "PLATFORM_FAQ", "AFTER_SALES_RULE", "PRODUCT_DESCRIPTION");

    private final AiKnowledgeProperties properties;
    private final AiKnowledgeIndexer indexer;
    private final AiKnowledgeStore store;
    private final AiEmbeddingResolver embeddingResolver;
    private final ObjectMapper objectMapper;

    public AiKnowledgeSearchService(AiKnowledgeProperties properties, AiKnowledgeIndexer indexer,
                                    AiKnowledgeStore store, AiEmbeddingResolver embeddingResolver,
                                    ObjectMapper objectMapper) {
        this.properties = properties;
        this.indexer = indexer;
        this.store = store;
        this.embeddingResolver = embeddingResolver;
        this.objectMapper = objectMapper;
    }

    public List<KnowledgeHit> search(String query, String docType, Long productId, Long shopId) {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return List.of();
        }
        String normalizedType = normalizeDocType(docType);
        indexer.indexPendingDocuments();
        Long selectedRuleDocId = "AFTER_SALES_RULE".equals(normalizedType) && shopId != null
                ? store.findShopRuleDocId(shopId).orElse(null)
                : null;
        List<KnowledgeChunkRow> chunks = store.findSearchableChunks(
                normalizedType, productId, shopId, selectedRuleDocId);
        if (chunks.isEmpty()) {
            return List.of();
        }
        float[] queryVector = embeddingResolver.embed(query);
        if (vectorNorm(queryVector) == 0) {
            return List.of();
        }
        Map<Long, KnowledgeHit> bestByDoc = new LinkedHashMap<>();
        Map<Long, Double> rawScoreByDoc = new HashMap<>();
        for (KnowledgeChunkRow chunk : chunks) {
            float[] chunkVector = parseEmbedding(chunk.embedding());
            if (chunkVector == null || chunkVector.length != queryVector.length) {
                continue;
            }
            double score = cosine(queryVector, chunkVector);
            if (score < properties.minScore()) {
                continue;
            }
            Double existing = rawScoreByDoc.get(chunk.docId());
            if (existing != null && existing >= score) {
                continue;
            }
            rawScoreByDoc.put(chunk.docId(), score);
            String snippet = chunk.content();
            if (snippet.length() > properties.maxSnippetChars()) {
                snippet = snippet.substring(0, properties.maxSnippetChars()) + "…";
            }
            String sourceUrl = chunk.sourceUrl() == null || chunk.sourceUrl().isBlank()
                    ? (chunk.productId() == null ? "" : "/products/" + chunk.productId())
                    : chunk.sourceUrl();
            bestByDoc.put(chunk.docId(), new KnowledgeHit(
                    chunk.docId(), chunk.docType(), chunk.title(), snippet,
                    sourceUrl, roundScore(score)));
        }
        List<KnowledgeHit> hits = new ArrayList<>(bestByDoc.values());
        hits.sort(Comparator.comparingDouble(KnowledgeHit::score).reversed());
        if (hits.size() > properties.topK()) {
            return new ArrayList<>(hits.subList(0, properties.topK()));
        }
        return hits;
    }

    private String normalizeDocType(String docType) {
        if (docType == null || docType.isBlank()) {
            return null;
        }
        String normalized = docType.trim().toUpperCase(Locale.ROOT);
        if (!DOC_TYPES.contains(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的知识类型: " + docType);
        }
        return normalized;
    }

    private float[] parseEmbedding(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, float[].class);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to parse knowledge chunk embedding: {}", ex.getMessage());
            return null;
        }
    }

    private static double cosine(float[] left, float[] right) {
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int i = 0; i < left.length; i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        if (leftNorm == 0 || rightNorm == 0) {
            return 0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private static double vectorNorm(float[] vector) {
        double sum = 0;
        for (float value : vector) {
            sum += value * value;
        }
        return Math.sqrt(sum);
    }

    private static double roundScore(double score) {
        return Math.round(score * 10000.0) / 10000.0;
    }

    public record KnowledgeHit(long docId, String docType, String title, String snippet,
                               String sourceUrl, double score) {
    }
}

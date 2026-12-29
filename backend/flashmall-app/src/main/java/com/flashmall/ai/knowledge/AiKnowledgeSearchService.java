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
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AiKnowledgeSearchService {

    private static final Logger log = LoggerFactory.getLogger(AiKnowledgeSearchService.class);
    private static final Set<String> DOC_TYPES = Set.of(
            "PLATFORM_FAQ", "AFTER_SALES_RULE", "PRODUCT_DESCRIPTION");
    private static final double VECTOR_WEIGHT = 0.7;
    private static final double KEYWORD_WEIGHT = 0.3;
    private static final double KEYWORD_ONLY_THRESHOLD = 0.35;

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
        String originalQuery = query == null ? "" : query.trim();
        if (originalQuery.isEmpty()) {
            return List.of();
        }
        long startedNanos = System.nanoTime();
        String normalizedType = normalizeDocType(docType);
        indexer.indexPendingDocuments();
        Long selectedRuleDocId = "AFTER_SALES_RULE".equals(normalizedType) && shopId != null
                ? store.findShopRuleDocId(shopId).orElse(null)
                : null;
        List<KnowledgeChunkRow> chunks = store.findSearchableChunks(
                normalizedType, productId, shopId, selectedRuleDocId);
        if (chunks.isEmpty()) {
            recordRetrievalLog(originalQuery, originalQuery, normalizedType, productId, shopId,
                    List.of(), startedNanos);
            return List.of();
        }
        AiQueryRewriter.RewriteResult rewrite = AiQueryRewriter.rewrite(originalQuery);
        String keywordQuery = rewrite.rewritten().isBlank() ? originalQuery : rewrite.rewritten();
        float[] queryVector = embedSafely(originalQuery);
        boolean vectorUsable = queryVector != null && vectorNorm(queryVector) > 0;

        Map<Long, Candidate> bestByDoc = new LinkedHashMap<>();
        for (KnowledgeChunkRow chunk : chunks) {
            double vectorScore = 0;
            if (vectorUsable) {
                float[] chunkVector = parseEmbedding(chunk.embedding());
                if (chunkVector != null && chunkVector.length == queryVector.length) {
                    vectorScore = cosine(queryVector, chunkVector);
                }
            }
            double keywordScore = AiKnowledgeScorer.keywordScore(keywordQuery, chunk.title(), chunk.content());
            double baseScore = VECTOR_WEIGHT * Math.max(0, vectorScore) + KEYWORD_WEIGHT * keywordScore;
            boolean accepted = vectorScore >= properties.minScore()
                    || keywordScore >= KEYWORD_ONLY_THRESHOLD;
            if (!accepted || baseScore <= 0) {
                continue;
            }
            double rerankScore = baseScore + AiKnowledgeScorer.rerankBoost(keywordQuery, chunk.title());
            Candidate candidate = new Candidate(chunk, vectorScore, keywordScore, baseScore, rerankScore);
            Candidate existing = bestByDoc.get(chunk.docId());
            if (existing == null || candidate.rerankScore() > existing.rerankScore()) {
                bestByDoc.put(chunk.docId(), candidate);
            }
        }

        List<Candidate> candidates = new ArrayList<>(bestByDoc.values());
        candidates.sort(Comparator.comparingDouble(Candidate::rerankScore).reversed()
                .thenComparingLong(candidate -> candidate.chunk().docId()));
        List<KnowledgeHit> hits = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (hits.size() >= properties.topK()) {
                break;
            }
            KnowledgeChunkRow chunk = candidate.chunk();
            String snippet = chunk.content();
            if (snippet.length() > properties.maxSnippetChars()) {
                snippet = snippet.substring(0, properties.maxSnippetChars()) + "…";
            }
            String sourceUrl = chunk.sourceUrl() == null || chunk.sourceUrl().isBlank()
                    ? (chunk.productId() == null ? "" : "/products/" + chunk.productId())
                    : chunk.sourceUrl();
            hits.add(new KnowledgeHit(
                    chunk.docId(), chunk.docType(), chunk.title(), snippet, sourceUrl,
                    roundScore(candidate.rerankScore()), roundScore(candidate.vectorScore()),
                    roundScore(candidate.keywordScore())));
        }
        recordRetrievalLog(originalQuery, rewrite.rewritten(), normalizedType, productId, shopId,
                hits, startedNanos);
        return hits;
    }

    private float[] embedSafely(String query) {
        try {
            return embeddingResolver.embed(query);
        } catch (RuntimeException ex) {
            log.warn("Knowledge query embedding failed; falling back to keyword retrieval: {}",
                    ex.getMessage());
            return null;
        }
    }

    private void recordRetrievalLog(String query, String rewrittenQuery, String docType, Long productId,
                                    Long shopId, List<KnowledgeHit> hits, long startedNanos) {
        try {
            int latencyMs = (int) Math.max(0,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos));
            List<Map<String, Object>> summary = new ArrayList<>();
            for (KnowledgeHit hit : hits) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("docId", hit.docId());
                item.put("docType", hit.docType());
                item.put("title", hit.title());
                item.put("score", hit.score());
                item.put("vectorScore", hit.vectorScore());
                item.put("keywordScore", hit.keywordScore());
                summary.add(item);
            }
            String hitsJson;
            try {
                hitsJson = objectMapper.writeValueAsString(summary);
            } catch (JsonProcessingException ex) {
                hitsJson = "[]";
            }
            store.insertRetrievalLog(
                    truncate(query, 500),
                    truncate(rewrittenQuery, 800),
                    docType,
                    productId,
                    shopId,
                    hits.size(),
                    hits.isEmpty() ? null : hits.get(0).score(),
                    latencyMs,
                    embeddingResolver.providerName(),
                    embeddingResolver.modelName(),
                    hitsJson);
        } catch (RuntimeException ex) {
            log.warn("Failed to record knowledge retrieval log: {}", ex.getMessage());
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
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

    private record Candidate(KnowledgeChunkRow chunk, double vectorScore, double keywordScore,
                             double baseScore, double rerankScore) {
    }

    public record KnowledgeHit(long docId, String docType, String title, String snippet,
                               String sourceUrl, double score, double vectorScore, double keywordScore) {
    }
}

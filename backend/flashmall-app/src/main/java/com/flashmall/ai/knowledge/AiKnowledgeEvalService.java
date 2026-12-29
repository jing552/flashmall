package com.flashmall.ai.knowledge;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class AiKnowledgeEvalService {

    private static final Logger log = LoggerFactory.getLogger(AiKnowledgeEvalService.class);
    private static final String EVAL_RESOURCE = "ai/retrieval-eval.json";

    private final AiKnowledgeSearchService searchService;
    private final ObjectMapper objectMapper;

    public AiKnowledgeEvalService(AiKnowledgeSearchService searchService, ObjectMapper objectMapper) {
        this.searchService = searchService;
        this.objectMapper = objectMapper;
    }

    public EvalReport runEval() {
        List<EvalCase> cases = loadCases();
        List<EvalCaseResult> results = new ArrayList<>();
        int passed = 0;
        for (EvalCase evalCase : cases) {
            long startedNanos = System.nanoTime();
            List<String> titles = new ArrayList<>();
            boolean ok = false;
            String error = null;
            try {
                List<AiKnowledgeSearchService.KnowledgeHit> hits = searchService.search(
                        evalCase.query(), evalCase.docType(), evalCase.productId(), evalCase.shopId());
                for (AiKnowledgeSearchService.KnowledgeHit hit : hits) {
                    titles.add(hit.title());
                }
                String expected = evalCase.expectedTitleContains() == null
                        ? "" : evalCase.expectedTitleContains();
                ok = titles.stream().anyMatch(title -> title != null && title.contains(expected));
            } catch (RuntimeException ex) {
                error = ex.getMessage();
            }
            if (ok) {
                passed++;
            }
            int latencyMs = (int) Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000L);
            results.add(new EvalCaseResult(evalCase.query(), evalCase.docType(),
                    evalCase.expectedTitleContains(), titles, ok, latencyMs, error));
        }
        double passRate = results.isEmpty() ? 0 : (double) passed / results.size();
        log.info("AI knowledge retrieval eval completed: {}/{} passed ({})",
                passed, results.size(), String.format("%.2f", passRate));
        return new EvalReport(results.size(), passed, passRate, results);
    }

    private List<EvalCase> loadCases() {
        try (InputStream input = new ClassPathResource(EVAL_RESOURCE).getInputStream()) {
            List<EvalCase> cases = objectMapper.readValue(input, new TypeReference<>() {
            });
            return cases == null ? List.of() : cases;
        } catch (IOException ex) {
            log.warn("Failed to load AI knowledge eval set: {}", ex.getMessage());
            return List.of();
        }
    }

    public record EvalCase(String query, String docType, Long productId, Long shopId,
                           String expectedTitleContains) {
    }

    public record EvalCaseResult(String query, String docType, String expectedTitleContains,
                                 List<String> hitTitles, boolean passed, int latencyMs, String error) {
    }

    public record EvalReport(int total, int passed, double passRate, List<EvalCaseResult> cases) {
    }
}

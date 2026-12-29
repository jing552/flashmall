package com.flashmall.ai.knowledge;

import java.util.List;
import java.util.Locale;

final class AiKnowledgeScorer {

    private AiKnowledgeScorer() {
    }

    /**
     * Fraction of query terms appearing in title/content, with title matches weighted more.
     */
    static double keywordScore(String queryText, String title, String content) {
        List<String> queryTerms = AiQueryRewriter.terms(queryText);
        if (queryTerms.isEmpty()) {
            return 0;
        }
        String safeTitle = title == null ? "" : title.toLowerCase(Locale.ROOT);
        String safeContent = content == null ? "" : content.toLowerCase(Locale.ROOT);
        double matched = 0;
        for (String term : queryTerms) {
            if (safeTitle.contains(term)) {
                matched += 1.0;
            } else if (safeContent.contains(term)) {
                matched += 0.65;
            }
        }
        double coverage = matched / queryTerms.size();
        String phrase = compact(queryText);
        double phraseBoost = 0;
        if (phrase.length() >= 2) {
            if (compact(safeTitle).contains(phrase)) {
                phraseBoost = 0.25;
            } else if (compact(safeContent).contains(phrase)) {
                phraseBoost = 0.1;
            }
        }
        return Math.min(1.0, coverage + phraseBoost);
    }

    static double titleCoverage(String queryText, String title) {
        List<String> queryTerms = AiQueryRewriter.terms(queryText);
        if (queryTerms.isEmpty() || title == null || title.isBlank()) {
            return 0;
        }
        String safeTitle = title.toLowerCase(Locale.ROOT);
        int matched = 0;
        for (String term : queryTerms) {
            if (safeTitle.contains(term)) {
                matched++;
            }
        }
        return (double) matched / queryTerms.size();
    }

    static double rerankBoost(String queryText, String title) {
        double titleCoverage = titleCoverage(queryText, title);
        String phrase = compact(queryText);
        double phraseBoost = phrase.length() >= 2 && compact(title).contains(phrase) ? 0.15 : 0;
        return 0.10 * titleCoverage + phraseBoost;
    }

    private static String compact(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}，。！？；：、“”‘’（）【】]+", "");
    }
}

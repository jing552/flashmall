package com.flashmall.search.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

/**
 * Hot search rankings backed by a Redis sorted set. Only keywords are returned to clients;
 * search counts stay internal. When Redis has fewer terms than requested, the ranking is
 * completed with curated fallback keywords so the dropdown never looks empty.
 */
@Service
public class HotSearchService {

    public static final String HOT_SEARCH_KEY = "flashmall:search:hot";
    public static final List<String> FALLBACK_KEYWORDS = List.of(
            "机械键盘", "耳机", "咖啡", "台灯", "双肩包", "跑鞋", "鼠标", "香薰蜡烛");
    private static final Logger log = LoggerFactory.getLogger(HotSearchService.class);

    private final StringRedisTemplate redisTemplate;

    public HotSearchService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public List<String> hot(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 20));
        Map<String, Long> ranking = new LinkedHashMap<>();
        try {
            Set<ZSetOperations.TypedTuple<String>> tuples = redisTemplate.opsForZSet()
                    .reverseRangeWithScores(HOT_SEARCH_KEY, 0, safeLimit - 1);
            if (tuples != null) {
                for (ZSetOperations.TypedTuple<String> tuple : tuples) {
                    String keyword = tuple.getValue();
                    if (keyword == null || keyword.isBlank()) {
                        continue;
                    }
                    double score = tuple.getScore() == null ? 0 : tuple.getScore();
                    ranking.put(keyword, Math.max(0, Math.round(score)));
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to read hot search ranking: {}", ex.getMessage());
        }
        for (String fallback : FALLBACK_KEYWORDS) {
            if (ranking.size() >= safeLimit) {
                break;
            }
            ranking.putIfAbsent(fallback, 0L);
        }
        return new ArrayList<>(ranking.keySet()).stream().limit(safeLimit).toList();
    }

    public void record(String rawKeyword) {
        String keyword = normalize(rawKeyword);
        if (keyword.isEmpty() || keyword.length() > 50) {
            return;
        }
        try {
            redisTemplate.opsForZSet().incrementScore(HOT_SEARCH_KEY, keyword, 1.0);
        } catch (RuntimeException ex) {
            log.warn("Failed to record hot search keyword '{}': {}", keyword, ex.getMessage());
        }
    }

    private static String normalize(String rawKeyword) {
        return rawKeyword == null ? "" : rawKeyword.trim().replaceAll("\\s+", " ");
    }
}

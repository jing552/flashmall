package com.flashmall.ai.service;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Per-user daily token budget guard backed by Redis. Fails open if Redis is unavailable.
 */
@Component
public class AiCostGuard {

    private static final Logger log = LoggerFactory.getLogger(AiCostGuard.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DAY_KEY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final StringRedisTemplate redisTemplate;
    private final long dailyTokenLimit;

    public AiCostGuard(StringRedisTemplate redisTemplate,
                       @Value("${flashmall.ai.daily-token-limit:300000}") long dailyTokenLimit) {
        this.redisTemplate = redisTemplate;
        this.dailyTokenLimit = dailyTokenLimit;
    }

    public void ensureWithinLimit(Long userId) {
        if (userId == null || dailyTokenLimit <= 0) {
            return;
        }
        try {
            long used = parseLong(redisTemplate.opsForValue().get(tokenKey(userId)));
            if (used >= dailyTokenLimit) {
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "今日 AI 服务额度已用完，请明天再试");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("AI token budget check failed, allowing request: {}", ex.getMessage());
        }
    }

    public void recordTokens(Long userId, int tokens) {
        if (userId == null || tokens <= 0 || dailyTokenLimit <= 0) {
            return;
        }
        try {
            String key = tokenKey(userId);
            Long total = redisTemplate.opsForValue().increment(key, tokens);
            if (total != null && total == tokens) {
                redisTemplate.expire(key, Duration.ofDays(2));
            }
        } catch (RuntimeException ex) {
            log.warn("AI token usage recording failed: {}", ex.getMessage());
        }
    }

    public long usedTokens(Long userId) {
        if (userId == null) {
            return 0;
        }
        try {
            return parseLong(redisTemplate.opsForValue().get(tokenKey(userId)));
        } catch (RuntimeException ex) {
            log.warn("AI token usage read failed: {}", ex.getMessage());
            return 0;
        }
    }

    public long dailyTokenLimit() {
        return dailyTokenLimit;
    }

    private static String tokenKey(Long userId) {
        return "flashmall:ai:tokens:day:" + userId + ":" + DAY_KEY.format(LocalDate.now(ZONE));
    }

    private static long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}

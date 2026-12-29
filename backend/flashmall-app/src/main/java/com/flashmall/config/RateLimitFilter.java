package com.flashmall.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.user.security.AuthenticatedUser;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Redis sliding-window rate limiter for authentication endpoints (per client IP) and order
 * submission (per authenticated user). Each key keeps a sorted set of request timestamps within the
 * window, so bursts across window boundaries are counted accurately. Fails open when Redis is
 * unavailable.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final String KEY_PREFIX = "flashmall:ratelimit:";
    private static final Set<String> AUTH_PATHS = Set.of(
            "/api/auth/login", "/api/auth/register", "/api/auth/refresh", "/api/auth/sms-code",
            "/api/auth/password-reset/sms-code", "/api/auth/password-reset");
    private static final String ORDER_PATH = "/api/orders";

    /**
     * Returns the number of requests in the current window (positive) when allowed, or
     * {@code -retryAfterMillis} when rejected.
     */
    private static final DefaultRedisScript<Long> SLIDING_WINDOW_SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]
            redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
            local count = redis.call('ZCARD', key)
            if count >= limit then
                local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
                local oldestScore = tonumber(oldest[2]) or now
                local retry = oldestScore + window - now
                if retry < 1 then
                    retry = 1
                end
                return -retry
            end
            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, window)
            return count + 1
            """, Long.class);

    private final RateLimitProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public RateLimitFilter(RateLimitProperties properties, StringRedisTemplate redisTemplate,
                           ObjectMapper objectMapper, MeterRegistry meterRegistry) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!properties.isEnabled() || !"POST".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }
        LimitRule rule = resolveRule(request.getRequestURI(), request.getRemoteAddr());
        if (rule == null) {
            filterChain.doFilter(request, response);
            return;
        }
        long now = System.currentTimeMillis();
        String redisKey = KEY_PREFIX + rule.bucket() + ":" + rule.subject();
        String member = now + ":" + ThreadLocalRandom.current().nextLong();
        try {
            Long result = redisTemplate.execute(SLIDING_WINDOW_SCRIPT, List.of(redisKey),
                    String.valueOf(now),
                    String.valueOf(properties.windowMillis()),
                    String.valueOf(rule.limit()),
                    member);
            if (result != null && result < 0) {
                reject(response, rule, -result);
                return;
            }
        } catch (RuntimeException ex) {
            log.warn("Rate limit Redis check failed, allowing request: {}", ex.getMessage());
        }
        filterChain.doFilter(request, response);
    }

    private LimitRule resolveRule(String uri, String clientIp) {
        if (AUTH_PATHS.contains(uri)) {
            return new LimitRule("auth", "ip:" + clientIp, properties.authPerMinute(),
                    "登录/注册请求过于频繁，请稍后重试");
        }
        if (ORDER_PATH.equals(uri)) {
            return new LimitRule("order", currentSubject(clientIp), properties.orderPerMinute(),
                    "下单请求过于频繁，请稍后重试");
        }
        return null;
    }

    private String currentSubject(String clientIp) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return "user:" + user.id();
        }
        return "ip:" + clientIp;
    }

    private void reject(HttpServletResponse response, LimitRule rule, long retryAfterMillis) throws IOException {
        meterRegistry.counter("flashmall.ratelimit.rejected", "bucket", rule.bucket()).increment();
        long retryAfterSeconds = Math.max(1L, (retryAfterMillis + 999L) / 1000L);
        response.setStatus(ErrorCode.TOO_MANY_REQUESTS.getHttpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        objectMapper.writeValue(response.getWriter(),
                ApiResponse.error(ErrorCode.TOO_MANY_REQUESTS.getCode(), rule.message()));
    }

    private record LimitRule(String bucket, String subject, int limit, String message) {
    }
}

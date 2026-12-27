package com.flashmall.order.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.order.config.OrderProperties;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Redis state for asynchronous order submissions and Idempotency-Key handling.
 */
@Component
public class OrderSubmissionTracker {

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_CREATED = "CREATED";
    public static final String STATUS_FAILED = "FAILED";

    private static final Logger log = LoggerFactory.getLogger(OrderSubmissionTracker.class);
    private static final String STATE_PREFIX = "flashmall:order:create:";
    private static final String IDEMPOTENCY_PREFIX = "flashmall:order:idem:";
    private static final String PROCESSING_PREFIX = "PROCESSING:";
    private static final String DONE_PREFIX = "DONE:";

    private static final DefaultRedisScript<Long> SET_NX_EX_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('SET', KEYS[1], ARGV[1], 'NX', 'EX', ARGV[2]) then
                return 1
            end
            return 0
            """, Long.class);

    private static final DefaultRedisScript<Long> COMPARE_AND_DELETE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final OrderProperties orderProperties;

    public OrderSubmissionTracker(StringRedisTemplate redisTemplate, ObjectMapper objectMapper,
                                  OrderProperties orderProperties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.orderProperties = orderProperties;
    }

    public IdempotencyAcquisition acquire(Long userId, String key, String token, String orderNo) {
        String redisKey = idempotencyKey(userId, key);
        String processingValue = processingValue(token, orderNo);
        long ttlSeconds = Math.max(1L, orderProperties.idempotencyTtl().toSeconds());
        for (int attempt = 0; attempt < 2; attempt++) {
            Long acquired = redisTemplate.execute(SET_NX_EX_SCRIPT, List.of(redisKey),
                    processingValue, String.valueOf(ttlSeconds));
            if (acquired != null && acquired == 1L) {
                return new IdempotencyAcquisition(true, IdempotencyState.ACQUIRED, null, null, token);
            }
            String existing = redisTemplate.opsForValue().get(redisKey);
            if (existing == null) {
                continue;
            }
            if (existing.startsWith(DONE_PREFIX)) {
                try {
                    return new IdempotencyAcquisition(false, IdempotencyState.DONE,
                            Long.valueOf(existing.substring(DONE_PREFIX.length())), null, null);
                } catch (NumberFormatException ex) {
                    redisTemplate.delete(redisKey);
                    continue;
                }
            }
            if (existing.startsWith(PROCESSING_PREFIX)) {
                String[] parts = existing.substring(PROCESSING_PREFIX.length()).split(":", 2);
                String existingOrderNo = parts.length == 2 ? parts[1] : null;
                return new IdempotencyAcquisition(false, IdempotencyState.PROCESSING, null,
                        existingOrderNo, null);
            }
            redisTemplate.delete(redisKey);
        }
        throw new IllegalStateException("Unable to acquire order idempotency key");
    }

    public void markIdempotencyDone(Long userId, String key, Long orderId) {
        if (key == null || key.isBlank()) {
            return;
        }
        redisTemplate.opsForValue().set(idempotencyKey(userId, key), DONE_PREFIX + orderId,
                orderProperties.idempotencyTtl());
    }

    public void releaseIdempotency(Long userId, String key, String token, String orderNo) {
        if (key == null || key.isBlank() || token == null) {
            return;
        }
        try {
            redisTemplate.execute(COMPARE_AND_DELETE_SCRIPT, List.of(idempotencyKey(userId, key)),
                    processingValue(token, orderNo));
        } catch (RuntimeException ex) {
            log.warn("Failed to release idempotency key: {}", ex.getMessage());
        }
    }

    public void initSubmission(String orderNo, Long userId) {
        initSubmission(orderNo, userId, null, null);
    }

    public void initSubmission(String orderNo, Long userId, String idempotencyKey, String idempotencyToken) {
        saveState(new CreateOrderState(orderNo, STATUS_QUEUED, userId, null, null,
                idempotencyKey, idempotencyToken));
    }

    public void markCreated(String orderNo, Long userId, Long orderId) {
        saveState(new CreateOrderState(orderNo, STATUS_CREATED, userId, orderId, null));
    }

    public void markFailed(String orderNo, Long userId, String message) {
        saveState(new CreateOrderState(orderNo, STATUS_FAILED, userId, null, message));
    }

    public CreateOrderState getState(String orderNo) {
        String raw = redisTemplate.opsForValue().get(stateKey(orderNo));
        if (raw == null) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, CreateOrderState.class);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to parse order create state for {}: {}", orderNo, ex.getMessage());
            return null;
        }
    }

    public void deleteState(String orderNo) {
        redisTemplate.delete(stateKey(orderNo));
    }

    private void saveState(CreateOrderState state) {
        try {
            redisTemplate.opsForValue().set(stateKey(state.orderNo()), objectMapper.writeValueAsString(state),
                    orderProperties.submissionTtl());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialise order submission state", ex);
        }
    }

    private static String stateKey(String orderNo) {
        return STATE_PREFIX + orderNo;
    }

    private static String idempotencyKey(Long userId, String key) {
        return IDEMPOTENCY_PREFIX + userId + ":" + key;
    }

    private static String processingValue(String token, String orderNo) {
        return PROCESSING_PREFIX + token + ":" + orderNo;
    }

    public record CreateOrderState(String orderNo, String status, Long userId, Long orderId, String message,
                                   String idempotencyKey, String idempotencyToken) {

        public CreateOrderState(String orderNo, String status, Long userId, Long orderId, String message) {
            this(orderNo, status, userId, orderId, message, null, null);
        }
    }

    public enum IdempotencyState {
        ACQUIRED,
        DONE,
        PROCESSING
    }

    public record IdempotencyAcquisition(boolean acquired, IdempotencyState state, Long orderId,
                                         String orderNo, String token) {
    }
}

package com.flashmall.product.service;

import com.flashmall.config.CacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;

/**
 * Redis cache-aside helper for public catalog reads.
 *
 * <p>Product caches are namespaced by a version key: bumping the version invalidates every product
 * detail/list entry at once without KEYS/SCAN scans. Stock is not stored in the product cache; it
 * is always merged from Redis stock counters so orders do not invalidate product cache entries.
 */
@Service
public class ProductCacheService {

    public static final String NULL_MARKER = "__NULL__";

    private static final Logger log = LoggerFactory.getLogger(ProductCacheService.class);
    private static final String VERSION_KEY = "flashmall:cache:product:version";
    private static final String PRODUCT_PREFIX = "flashmall:cache:product:";
    private static final String DETAIL_SEGMENT = ":detail:";
    private static final String LIST_SEGMENT = ":list:";
    private static final String CATEGORIES_KEY = "flashmall:cache:categories";

    private final StringRedisTemplate redisTemplate;
    private final CacheProperties properties;
    private final MeterRegistry meterRegistry;

    public ProductCacheService(StringRedisTemplate redisTemplate, CacheProperties properties,
                               MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
    }

    public long currentVersion() {
        try {
            String value = redisTemplate.opsForValue().get(VERSION_KEY);
            if (value == null) {
                Boolean created = redisTemplate.opsForValue().setIfAbsent(VERSION_KEY, "1");
                if (Boolean.TRUE.equals(created)) {
                    return 1L;
                }
                value = redisTemplate.opsForValue().get(VERSION_KEY);
            }
            return value == null ? 1L : Long.parseLong(value);
        } catch (RuntimeException ex) {
            log.warn("Failed to read product cache version: {}", ex.getMessage());
            return 0L;
        }
    }

    public void bumpProductVersion() {
        try {
            redisTemplate.opsForValue().increment(VERSION_KEY);
        } catch (RuntimeException ex) {
            log.warn("Failed to bump product cache version: {}", ex.getMessage());
        }
    }

    public void evictCategories() {
        delete(CATEGORIES_KEY);
    }

    public String detailKey(long version, Long productId) {
        return PRODUCT_PREFIX + version + DETAIL_SEGMENT + productId;
    }

    public String listKey(long version, long page, long size, Long categoryId, String keyword) {
        String normalized = keyword == null ? "" : keyword.trim();
        String keywordHash = normalized.isEmpty()
                ? "none"
                : DigestUtils.md5DigestAsHex(normalized.toLowerCase().getBytes(StandardCharsets.UTF_8));
        return PRODUCT_PREFIX + version + LIST_SEGMENT + page + ":" + size + ":"
                + (categoryId == null ? "all" : categoryId) + ":" + keywordHash;
    }

    public String categoriesKey() {
        return CATEGORIES_KEY;
    }

    public String getRaw(String cacheName, String key) {
        try {
            String value = redisTemplate.opsForValue().get(key);
            record(cacheName, value != null);
            return value;
        } catch (RuntimeException ex) {
            log.warn("Failed to read cache {} key {}: {}", cacheName, key, ex.getMessage());
            record(cacheName, false);
            return null;
        }
    }

    public void putRaw(String key, String value, Duration ttl) {
        try {
            long millis = ttl.toMillis();
            long jitterMillis = properties.jitter().toMillis();
            if (jitterMillis > 0) {
                millis += ThreadLocalRandom.current().nextLong(jitterMillis + 1);
            }
            redisTemplate.opsForValue().set(key, value, Duration.ofMillis(Math.max(1000L, millis)));
        } catch (RuntimeException ex) {
            log.warn("Failed to write cache key {}: {}", key, ex.getMessage());
        }
    }

    public void putNull(String key) {
        putRaw(key, NULL_MARKER, properties.nullTtl());
    }

    public void delete(String key) {
        try {
            redisTemplate.delete(key);
        } catch (RuntimeException ex) {
            log.warn("Failed to delete cache key {}: {}", key, ex.getMessage());
        }
    }

    public Duration detailTtl() {
        return properties.productDetailTtl();
    }

    public Duration listTtl() {
        return properties.productListTtl();
    }

    public Duration categoryTtl() {
        return properties.categoryTtl();
    }

    private void record(String cacheName, boolean hit) {
        meterRegistry.counter("flashmall.cache.requests", "cache", cacheName, "result", hit ? "hit" : "miss")
                .increment();
    }
}

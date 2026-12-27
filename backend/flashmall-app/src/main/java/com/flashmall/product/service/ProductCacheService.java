package com.flashmall.product.service;

import com.flashmall.config.CacheProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;

/**
 * Two-level cache-aside helper for public catalog reads.
 *
 * <p>L1 is a small in-process Caffeine cache (short TTL) that avoids Redis round-trips for hot keys;
 * L2 is Redis. Product caches are namespaced by a version key: bumping the version invalidates every
 * product detail/list entry at once without KEYS/SCAN scans. Local cache entries are invalidated
 * immediately on the writing instance; other instances observe a new version within the short
 * local version-cache TTL. Stock is not stored in the product cache; it is always merged from Redis
 * stock counters so orders do not invalidate product cache entries.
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
    private final Cache<String, String> localCache;
    private final boolean localEnabled;
    private final long versionCacheTtlNanos;
    private final Object versionLock = new Object();
    private volatile long localVersion;
    private volatile long localVersionLoadedAtNanos;

    public ProductCacheService(StringRedisTemplate redisTemplate, CacheProperties properties,
                               MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        this.localEnabled = properties.isLocalEnabled();
        long maxSize = properties.localMaxSize() == null || properties.localMaxSize() <= 0
                ? 10_000L
                : properties.localMaxSize();
        Duration localTtl = properties.localTtl() == null ? Duration.ofSeconds(60) : properties.localTtl();
        this.localCache = Caffeine.newBuilder()
                .maximumSize(maxSize)
                .expireAfterWrite(localTtl)
                .build();
        this.versionCacheTtlNanos = Math.max(0L, properties.versionCacheTtl().toNanos());
    }

    public long currentVersion() {
        if (hasFreshLocalVersion()) {
            return localVersion;
        }
        synchronized (versionLock) {
            if (hasFreshLocalVersion()) {
                return localVersion;
            }
            try {
                String value = redisTemplate.opsForValue().get(VERSION_KEY);
                if (value == null) {
                    Boolean created = redisTemplate.opsForValue().setIfAbsent(VERSION_KEY, "1");
                    if (Boolean.TRUE.equals(created)) {
                        rememberVersion(1L);
                        return 1L;
                    }
                    value = redisTemplate.opsForValue().get(VERSION_KEY);
                }
                long version = value == null ? 1L : Long.parseLong(value);
                rememberVersion(version);
                return version;
            } catch (RuntimeException ex) {
                log.warn("Failed to read product cache version: {}", ex.getMessage());
                return 0L;
            }
        }
    }

    public void bumpProductVersion() {
        try {
            Long next = redisTemplate.opsForValue().increment(VERSION_KEY);
            if (localEnabled) {
                localCache.invalidateAll();
                if (next != null) {
                    rememberVersion(next);
                } else {
                    localVersionLoadedAtNanos = 0L;
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to bump product cache version: {}", ex.getMessage());
            if (localEnabled) {
                localCache.invalidateAll();
            }
            localVersionLoadedAtNanos = 0L;
        }
    }

    public void evictCategories() {
        delete(CATEGORIES_KEY);
    }

    public String detailKey(long version, Long productId) {
        return PRODUCT_PREFIX + version + DETAIL_SEGMENT + productId;
    }

    public String listKey(long version, long page, long size, Long categoryId, Long shopId,
                          String keyword, String sort, BigDecimal minPrice, BigDecimal maxPrice,
                          boolean inStockOnly) {
        String normalized = keyword == null ? "" : keyword.trim();
        String keywordHash = normalized.isEmpty()
                ? "none"
                : DigestUtils.md5DigestAsHex(normalized.toLowerCase().getBytes(StandardCharsets.UTF_8));
        return PRODUCT_PREFIX + version + LIST_SEGMENT + page + ":" + size + ":"
                + (categoryId == null ? "all" : categoryId) + ":" + (shopId == null ? "all" : shopId)
                + ":" + keywordHash + ":" + sort + ":" + priceKey(minPrice) + ":" + priceKey(maxPrice)
                + ":" + (inStockOnly ? "instock" : "all");
    }

    private static String priceKey(BigDecimal value) {
        return value == null ? "any" : value.stripTrailingZeros().toPlainString();
    }

    public String categoriesKey() {
        return CATEGORIES_KEY;
    }

    public String getRaw(String cacheName, String key) {
        if (localEnabled) {
            String local = localCache.getIfPresent(key);
            if (local != null) {
                record(cacheName, true);
                return local;
            }
        }
        try {
            String value = redisTemplate.opsForValue().get(key);
            if (value != null && localEnabled) {
                localCache.put(key, value);
            }
            record(cacheName, value != null);
            return value;
        } catch (RuntimeException ex) {
            log.warn("Failed to read cache {} key {}: {}", cacheName, key, ex.getMessage());
            record(cacheName, false);
            return null;
        }
    }

    public void putRaw(String key, String value, Duration ttl) {
        if (localEnabled) {
            localCache.put(key, value);
        }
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
        if (localEnabled) {
            localCache.invalidate(key);
        }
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

    private boolean hasFreshLocalVersion() {
        if (!localEnabled || localVersion <= 0L) {
            return false;
        }
        if (versionCacheTtlNanos <= 0L) {
            return false;
        }
        return System.nanoTime() - localVersionLoadedAtNanos < versionCacheTtlNanos;
    }

    private void rememberVersion(long version) {
        localVersion = version;
        localVersionLoadedAtNanos = System.nanoTime();
    }

    private void record(String cacheName, boolean hit) {
        meterRegistry.counter("flashmall.cache.requests", "cache", cacheName, "result", hit ? "hit" : "miss")
                .increment();
    }
}

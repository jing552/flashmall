package com.flashmall.product.service;

import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.mapper.ProductSkuMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Redis stock counters keyed by SKU id, backed by {@code product_skus.stock}.
 *
 * <p>Writes reserve stock atomically with a Lua script before the order message is published;
 * database conditional updates remain the final anti-oversell backstop.
 */
@Service
public class StockService {

    private static final Logger log = LoggerFactory.getLogger(StockService.class);
    private static final String KEY_PREFIX = "flashmall:sku:stock:";
    private static final long INSUFFICIENT_RETURN_BASE = -1000L;

    private static final DefaultRedisScript<Long> RESERVE_SCRIPT = new DefaultRedisScript<>("""
            local n = #KEYS
            for i = 1, n do
                if redis.call('EXISTS', KEYS[i]) == 0 then
                    return -i
                end
            end
            for i = 1, n do
                local stock = tonumber(redis.call('GET', KEYS[i]))
                if stock == nil or stock < tonumber(ARGV[i]) then
                    return -1000 - (i - 1)
                end
            end
            for i = 1, n do
                redis.call('DECRBY', KEYS[i], tonumber(ARGV[i]))
            end
            return 0
            """, Long.class);

    private static final DefaultRedisScript<Long> INCREASE_IF_PRESENT_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then
                return 0
            end
            return redis.call('INCRBY', KEYS[1], tonumber(ARGV[1]))
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final ProductSkuMapper skuMapper;
    private final MeterRegistry meterRegistry;

    public StockService(StringRedisTemplate redisTemplate, ProductSkuMapper skuMapper,
                        MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.skuMapper = skuMapper;
        this.meterRegistry = meterRegistry;
    }

    public String key(Long skuId) {
        return KEY_PREFIX + skuId;
    }

    /**
     * Reads current stock counters, lazily initialising missing keys from the database.
     * Falls back to database stock if Redis is unavailable so public reads stay available.
     */
    public Map<Long, Integer> currentStocks(Collection<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(skuIds));
        try {
            List<String> values = redisTemplate.opsForValue().multiGet(ids.stream().map(this::key).toList());
            Map<Long, Integer> result = new HashMap<>();
            List<Long> missing = new ArrayList<>();
            for (int i = 0; i < ids.size(); i++) {
                Long id = ids.get(i);
                String value = values == null ? null : values.get(i);
                if (value == null) {
                    missing.add(id);
                } else {
                    result.put(id, parseStockOrZero(value));
                }
            }
            if (!missing.isEmpty()) {
                Map<Long, Integer> dbStocks = loadDbStocks(missing);
                for (Long id : missing) {
                    int stock = dbStocks.getOrDefault(id, 0);
                    Boolean created = redisTemplate.opsForValue().setIfAbsent(key(id), String.valueOf(stock));
                    if (Boolean.TRUE.equals(created)) {
                        result.put(id, stock);
                    } else {
                        String existing = redisTemplate.opsForValue().get(key(id));
                        result.put(id, existing == null ? stock : parseStockOrZero(existing));
                    }
                }
            }
            return result;
        } catch (RuntimeException ex) {
            log.warn("Redis stock read failed, falling back to database: {}", ex.getMessage());
            return loadDbStocks(ids);
        }
    }

    public int currentStock(Long skuId) {
        return currentStocks(List.of(skuId)).getOrDefault(skuId, 0);
    }

    public void setStock(Long skuId, int stock) {
        try {
            redisTemplate.opsForValue().set(key(skuId), String.valueOf(Math.max(0, stock)));
        } catch (RuntimeException ex) {
            log.warn("Failed to sync stock {} to Redis: {}", skuId, ex.getMessage());
        }
    }

    public void setStockAfterCommit(Long skuId, int stock) {
        runAfterCommit(() -> setStock(skuId, stock));
    }

    public void increaseAfterCommit(Long skuId, int quantity) {
        runAfterCommit(() -> {
            try {
                increaseIfPresent(skuId, quantity);
            } catch (RuntimeException ex) {
                log.warn("Failed to restore Redis stock for SKU {}: {}", skuId, ex.getMessage());
            }
        });
    }

    /**
     * Atomically reserves stock for all SKU lines. Keys are ordered by ascending SKU id.
     */
    public ReserveOutcome reserve(NavigableMap<Long, Integer> quantities) {
        if (quantities == null || quantities.isEmpty()) {
            return ReserveOutcome.success();
        }
        List<Long> ids = new ArrayList<>(quantities.keySet());
        try {
            initializeMissing(ids);
            Long result = executeReserve(ids, quantities);
            if (result != null && result == 0L) {
                recordReserve("success");
                return ReserveOutcome.success();
            }
            if (result != null && result <= INSUFFICIENT_RETURN_BASE) {
                int index = (int) (-result - INSUFFICIENT_RETURN_BASE);
                recordReserve("insufficient");
                return ReserveOutcome.insufficient(ids.get(Math.min(index, ids.size() - 1)));
            }
            // A key was missing (e.g. evicted between reads); initialise once more and retry.
            initializeMissing(ids);
            result = executeReserve(ids, quantities);
            if (result != null && result == 0L) {
                recordReserve("success");
                return ReserveOutcome.success();
            }
            if (result != null && result <= INSUFFICIENT_RETURN_BASE) {
                int index = (int) (-result - INSUFFICIENT_RETURN_BASE);
                recordReserve("insufficient");
                return ReserveOutcome.insufficient(ids.get(Math.min(index, ids.size() - 1)));
            }
            recordReserve("unavailable");
            return ReserveOutcome.unavailable();
        } catch (RuntimeException ex) {
            recordReserve("unavailable");
            log.error("Redis stock reserve failed: {}", ex.getMessage());
            return ReserveOutcome.unavailable();
        }
    }

    /**
     * Restores stock reserved for an order that could not be persisted (database failure or
     * publish failure). Only increments keys that still exist; missing keys re-initialise from DB.
     */
    public void compensate(NavigableMap<Long, Integer> quantities) {
        if (quantities == null || quantities.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, Integer> entry : quantities.entrySet()) {
            try {
                increaseIfPresent(entry.getKey(), entry.getValue());
                meterRegistry.counter("flashmall.stock.compensate").increment();
            } catch (RuntimeException ex) {
                log.error("Failed to compensate Redis stock for SKU {}: {}",
                        entry.getKey(), ex.getMessage());
            }
        }
    }

    private void initializeMissing(List<Long> ids) {
        List<String> keys = ids.stream().map(this::key).toList();
        List<String> values = redisTemplate.opsForValue().multiGet(keys);
        List<Long> missing = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            if (values == null || values.get(i) == null) {
                missing.add(ids.get(i));
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        Map<Long, Integer> dbStocks = loadDbStocks(missing);
        for (Long id : missing) {
            redisTemplate.opsForValue().setIfAbsent(key(id), String.valueOf(dbStocks.getOrDefault(id, 0)));
        }
    }

    private Long executeReserve(List<Long> ids, NavigableMap<Long, Integer> quantities) {
        List<String> keys = ids.stream().map(this::key).toList();
        Object[] args = ids.stream().map(id -> String.valueOf(quantities.get(id))).toArray();
        return redisTemplate.execute(RESERVE_SCRIPT, keys, args);
    }

    private long increaseIfPresent(Long skuId, int quantity) {
        Long result = redisTemplate.execute(INCREASE_IF_PRESENT_SCRIPT, List.of(key(skuId)),
                String.valueOf(quantity));
        return result == null ? 0L : result;
    }

    private Map<Long, Integer> loadDbStocks(Collection<Long> skuIds) {
        if (skuIds.isEmpty()) {
            return Map.of();
        }
        return skuMapper.selectByIds(skuIds).stream()
                .collect(Collectors.toMap(ProductSku::getId,
                        sku -> sku.getStock() == null ? 0 : sku.getStock(),
                        (left, right) -> left));
    }

    private void recordReserve(String result) {
        meterRegistry.counter("flashmall.stock.reserve", "result", result).increment();
    }

    private static int parseStockOrZero(String value) {
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    public record ReserveOutcome(Status status, Long failedSkuId) {

        public enum Status {
            SUCCESS,
            INSUFFICIENT,
            UNAVAILABLE
        }

        public static ReserveOutcome success() {
            return new ReserveOutcome(Status.SUCCESS, null);
        }

        public static ReserveOutcome insufficient(Long skuId) {
            return new ReserveOutcome(Status.INSUFFICIENT, skuId);
        }

        public static ReserveOutcome unavailable() {
            return new ReserveOutcome(Status.UNAVAILABLE, null);
        }

        public boolean isSuccess() {
            return status == Status.SUCCESS;
        }
    }
}

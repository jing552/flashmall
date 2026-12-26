package com.flashmall.seckill.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.entity.Product;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.seckill.dto.SeckillSaveRequest;
import com.flashmall.seckill.entity.SeckillActivity;
import com.flashmall.seckill.entity.SeckillOrder;
import com.flashmall.seckill.entity.SeckillUserQuota;
import com.flashmall.seckill.mapper.SeckillActivityMapper;
import com.flashmall.seckill.mapper.SeckillOrderMapper;
import com.flashmall.seckill.mapper.SeckillUserQuotaMapper;
import com.flashmall.seckill.vo.AdminSeckillView;
import com.flashmall.seckill.vo.SeckillActivityView;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class SeckillService {

    public static final String STATUS_ENABLED = "ENABLED";
    public static final String STATUS_DISABLED = "DISABLED";
    public static final String PHASE_UPCOMING = "UPCOMING";
    public static final String PHASE_RUNNING = "RUNNING";
    public static final String PHASE_SOLD_OUT = "SOLD_OUT";
    public static final String PHASE_ENDED = "ENDED";
    public static final String ORDER_RESERVED = "RESERVED";
    public static final String ORDER_CONFIRMED = "CONFIRMED";
    public static final String ORDER_RELEASED = "RELEASED";

    public static final String SOLD_OUT_MESSAGE = "手慢了，秒杀商品已被抢光，请看看其他好物";
    public static final String LIMIT_MESSAGE = "已达到每人限购数量，请把机会留给其他朋友吧";

    private static final Logger log = LoggerFactory.getLogger(SeckillService.class);
    private static final String STOCK_KEY_PREFIX = "flashmall:seckill:stock:";
    private static final String USERS_KEY_PREFIX = "flashmall:seckill:users:";
    private static final int REDIS_UNAVAILABLE = Integer.MIN_VALUE;

    private static final DefaultRedisScript<Long> RESERVE_SCRIPT = new DefaultRedisScript<>(
            "local stockKey = KEYS[1] "
                    + "local userKey = KEYS[2] "
                    + "local userId = ARGV[1] "
                    + "local qty = tonumber(ARGV[2]) "
                    + "local limit = tonumber(ARGV[3]) "
                    + "local dbRemaining = tonumber(ARGV[4]) "
                    + "local dbUserUsed = tonumber(ARGV[5]) "
                    + "local ttl = tonumber(ARGV[6]) "
                    + "if redis.call('EXISTS', stockKey) == 0 then "
                    + "  redis.call('SET', stockKey, dbRemaining, 'EX', ttl) "
                    + "end "
                    + "local used = tonumber(redis.call('HGET', userKey, userId) or dbUserUsed) "
                    + "if used + qty > limit then return -2 end "
                    + "local stock = tonumber(redis.call('GET', stockKey)) "
                    + "if not stock or stock < qty then return -1 end "
                    + "redis.call('DECRBY', stockKey, qty) "
                    + "if redis.call('HEXISTS', userKey, userId) == 1 then "
                    + "  redis.call('HINCRBY', userKey, userId, qty) "
                    + "else "
                    + "  redis.call('HSET', userKey, userId, used + qty) "
                    + "end "
                    + "redis.call('EXPIRE', userKey, ttl) "
                    + "return stock - qty",
            Long.class);

    private static final DefaultRedisScript<Long> COMPENSATE_SCRIPT = new DefaultRedisScript<>(
            "local stockKey = KEYS[1] "
                    + "local userKey = KEYS[2] "
                    + "local userId = ARGV[1] "
                    + "local qty = tonumber(ARGV[2]) "
                    + "if redis.call('EXISTS', stockKey) == 1 then "
                    + "  redis.call('INCRBY', stockKey, qty) "
                    + "end "
                    + "if redis.call('HEXISTS', userKey, userId) == 1 then "
                    + "  local left = tonumber(redis.call('HGET', userKey, userId)) - qty "
                    + "  if left <= 0 then redis.call('HDEL', userKey, userId) "
                    + "  else redis.call('HSET', userKey, userId, left) end "
                    + "end "
                    + "return 1",
            Long.class);

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "local stockKey = KEYS[1] "
                    + "local userKey = KEYS[2] "
                    + "local userId = ARGV[1] "
                    + "local qty = tonumber(ARGV[2]) "
                    + "if redis.call('EXISTS', stockKey) == 1 then "
                    + "  redis.call('INCRBY', stockKey, qty) "
                    + "end "
                    + "if redis.call('HEXISTS', userKey, userId) == 1 then "
                    + "  local left = tonumber(redis.call('HGET', userKey, userId)) - qty "
                    + "  if left <= 0 then redis.call('HDEL', userKey, userId) "
                    + "  else redis.call('HSET', userKey, userId, left) end "
                    + "end "
                    + "return 1",
            Long.class);

    private final SeckillActivityMapper activityMapper;
    private final SeckillUserQuotaMapper userQuotaMapper;
    private final SeckillOrderMapper seckillOrderMapper;
    private final ProductMapper productMapper;
    private final ProductSkuMapper skuMapper;
    private final ShopMapper shopMapper;
    private final StringRedisTemplate stringRedisTemplate;

    public SeckillService(SeckillActivityMapper activityMapper, SeckillUserQuotaMapper userQuotaMapper,
                          SeckillOrderMapper seckillOrderMapper, ProductMapper productMapper,
                          ProductSkuMapper skuMapper, ShopMapper shopMapper,
                          StringRedisTemplate stringRedisTemplate) {
        this.activityMapper = activityMapper;
        this.userQuotaMapper = userQuotaMapper;
        this.seckillOrderMapper = seckillOrderMapper;
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.shopMapper = shopMapper;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Transactional(readOnly = true)
    public List<SeckillActivityView> listPublic() {
        LocalDateTime now = LocalDateTime.now();
        List<SeckillActivity> activities = activityMapper.selectList(Wrappers.<SeckillActivity>lambdaQuery()
                .eq(SeckillActivity::getStatus, STATUS_ENABLED)
                .ge(SeckillActivity::getEndTime, now)
                .orderByAsc(SeckillActivity::getStartTime)
                .orderByDesc(SeckillActivity::getId));
        if (activities.isEmpty()) {
            return List.of();
        }
        Map<Long, Product> products = loadProducts(activities);
        Map<Long, ProductSku> skus = loadSkus(activities);
        Map<Long, Shop> shops = loadShops(products.values());
        return activities.stream()
                .map(activity -> {
                    Product product = products.get(activity.getProductId());
                    ProductSku sku = skus.get(activity.getSkuId());
                    if (product == null || sku == null
                            || !Boolean.TRUE.equals(sku.getEnabled())
                            || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
                        return null;
                    }
                    Shop shop = product.getShopId() == null ? null : shops.get(product.getShopId());
                    return toPublicView(activity, product, sku, shop, phaseOf(activity, now));
                })
                .filter(Objects::nonNull)
                .sorted(Comparator
                        .comparingInt((SeckillActivityView view) -> phaseOrder(view.status()))
                        .thenComparing(SeckillActivityView::startTime))
                .toList();
    }

    @Transactional(readOnly = true)
    public SeckillActivityView getPublic(Long id) {
        SeckillActivity activity = activityMapper.selectById(id);
        if (activity == null || !STATUS_ENABLED.equals(activity.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "秒杀活动不存在或已结束，请看看其他活动");
        }
        Product product = productMapper.selectById(activity.getProductId());
        if (product == null || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "秒杀商品暂不可用，请看看其他活动");
        }
        ProductSku sku = skuMapper.selectById(activity.getSkuId());
        if (sku == null || !Boolean.TRUE.equals(sku.getEnabled()) || !product.getId().equals(sku.getProductId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "秒杀商品规格暂不可用，请看看其他活动");
        }
        Shop shop = product.getShopId() == null ? null : shopMapper.selectById(product.getShopId());
        return toPublicView(activity, product, sku, shop, phaseOf(activity, LocalDateTime.now()));
    }

    public SeckillActivity requireActiveForSubmit(Long seckillId, Long productId, Long skuId, int quantity) {
        SeckillActivity activity = activityMapper.selectById(seckillId);
        LocalDateTime now = LocalDateTime.now();
        if (activity == null || !STATUS_ENABLED.equals(activity.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "秒杀活动已结束或暂不可用，请看看其他好物");
        }
        if (now.isBefore(activity.getStartTime())) {
            throw new BusinessException(ErrorCode.CONFLICT, "秒杀尚未开始，请稍后再来");
        }
        if (now.isAfter(activity.getEndTime())) {
            throw new BusinessException(ErrorCode.CONFLICT, "秒杀活动已结束，请看看其他好物");
        }
        if (productId == null || !productId.equals(activity.getProductId())
                || skuId == null || !skuId.equals(activity.getSkuId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "秒杀商品信息有变化，请刷新后重试");
        }
        if (quantity <= 0 || quantity > activity.getPerUserLimit()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "每人限购 " + activity.getPerUserLimit() + " 件，请调整购买数量");
        }
        if (activity.getClaimedCount() != null && activity.getClaimedCount() >= activity.getTotalQuantity()) {
            throw new BusinessException(ErrorCode.CONFLICT, SOLD_OUT_MESSAGE);
        }
        return activity;
    }

    /**
     * Read-only quota check for checkout preview; order submission still uses the atomic
     * reserve path in {@link #reserveForOrder(Long, SeckillActivity, int, String)}.
     */
    public void assertUserQuota(Long userId, SeckillActivity activity, int quantity) {
        if (userId == null || activity == null) {
            return;
        }
        SeckillUserQuota quota = userQuotaMapper.selectOne(Wrappers.<SeckillUserQuota>lambdaQuery()
                .eq(SeckillUserQuota::getActivityId, activity.getId())
                .eq(SeckillUserQuota::getUserId, userId));
        int used = quota == null || quota.getUsedQuantity() == null ? 0 : quota.getUsedQuantity();
        if (used + quantity > activity.getPerUserLimit()) {
            throw new BusinessException(ErrorCode.CONFLICT, LIMIT_MESSAGE);
        }
    }

    @Transactional
    public SeckillReservation reserveForOrder(Long userId, SeckillActivity activity, int quantity, String orderNo) {
        LocalDateTime now = LocalDateTime.now();
        int dbRemaining = Math.max(0,
                activity.getTotalQuantity() - (activity.getClaimedCount() == null ? 0 : activity.getClaimedCount()));
        SeckillUserQuota quota = userQuotaMapper.selectOne(Wrappers.<SeckillUserQuota>lambdaQuery()
                .eq(SeckillUserQuota::getActivityId, activity.getId())
                .eq(SeckillUserQuota::getUserId, userId));
        int dbUsed = quota == null || quota.getUsedQuantity() == null ? 0 : quota.getUsedQuantity();

        int redisResult = tryReserveInRedis(activity, userId, quantity, dbRemaining, dbUsed, now);
        if (redisResult == -2) {
            throw new BusinessException(ErrorCode.CONFLICT, LIMIT_MESSAGE);
        }
        if (redisResult == -1) {
            throw new BusinessException(ErrorCode.CONFLICT, SOLD_OUT_MESSAGE);
        }
        boolean redisReserved = redisResult != REDIS_UNAVAILABLE;
        try {
            if (activityMapper.incrementClaimed(activity.getId(), quantity) == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, SOLD_OUT_MESSAGE);
            }
            userQuotaMapper.ensureRow(activity.getId(), userId);
            if (userQuotaMapper.reserve(activity.getId(), userId, quantity, activity.getPerUserLimit()) == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, LIMIT_MESSAGE);
            }
            SeckillOrder record = new SeckillOrder();
            record.setActivityId(activity.getId());
            record.setUserId(userId);
            record.setOrderNo(orderNo);
            record.setProductId(activity.getProductId());
            record.setSkuId(activity.getSkuId());
            record.setSeckillPrice(activity.getSeckillPrice());
            record.setQuantity(quantity);
            record.setStatus(ORDER_RESERVED);
            record.setCreatedAt(now);
            record.setUpdatedAt(now);
            seckillOrderMapper.insert(record);
            return new SeckillReservation(activity.getId(), activity.getName(), activity.getSeckillPrice(), quantity);
        } catch (RuntimeException ex) {
            if (redisReserved) {
                compensateRedisReserve(activity.getId(), userId, quantity);
            }
            throw ex;
        }
    }

    private int tryReserveInRedis(SeckillActivity activity, Long userId, int quantity,
                                  int dbRemaining, int dbUserUsed, LocalDateTime now) {
        long ttlSeconds = Math.max(60, Duration.between(now, activity.getEndTime()).getSeconds() + 86400);
        try {
            Long result = stringRedisTemplate.execute(
                    RESERVE_SCRIPT,
                    List.of(stockKey(activity.getId()), usersKey(activity.getId())),
                    String.valueOf(userId),
                    String.valueOf(quantity),
                    String.valueOf(activity.getPerUserLimit()),
                    String.valueOf(dbRemaining),
                    String.valueOf(dbUserUsed),
                    String.valueOf(ttlSeconds));
            return result == null ? REDIS_UNAVAILABLE : result.intValue();
        } catch (RuntimeException ex) {
            log.warn("Redis seckill stock check unavailable, falling back to database: {}", ex.getMessage());
            return REDIS_UNAVAILABLE;
        }
    }

    private void compensateRedisReserve(Long activityId, Long userId, int quantity) {
        try {
            stringRedisTemplate.execute(
                    COMPENSATE_SCRIPT,
                    List.of(stockKey(activityId), usersKey(activityId)),
                    String.valueOf(userId),
                    String.valueOf(quantity));
        } catch (RuntimeException ex) {
            log.warn("Failed to compensate Redis seckill reservation for activityId={}: {}",
                    activityId, ex.getMessage());
        }
    }

    public void attachOrder(String orderNo, Long orderId) {
        if (orderNo == null || orderId == null) {
            return;
        }
        seckillOrderMapper.update(null, Wrappers.<SeckillOrder>lambdaUpdate()
                .eq(SeckillOrder::getOrderNo, orderNo)
                .in(SeckillOrder::getStatus, ORDER_RESERVED, ORDER_CONFIRMED)
                .set(SeckillOrder::getOrderId, orderId)
                .set(SeckillOrder::getStatus, ORDER_CONFIRMED)
                .set(SeckillOrder::getUpdatedAt, LocalDateTime.now()));
    }

    @Transactional
    public void releaseByOrderNo(String orderNo) {
        if (orderNo == null) {
            return;
        }
        SeckillOrder record = seckillOrderMapper.selectOne(Wrappers.<SeckillOrder>lambdaQuery()
                .eq(SeckillOrder::getOrderNo, orderNo));
        if (record == null || ORDER_RELEASED.equals(record.getStatus())) {
            return;
        }
        int updated = seckillOrderMapper.update(null, Wrappers.<SeckillOrder>lambdaUpdate()
                .eq(SeckillOrder::getId, record.getId())
                .in(SeckillOrder::getStatus, ORDER_RESERVED, ORDER_CONFIRMED)
                .set(SeckillOrder::getStatus, ORDER_RELEASED)
                .set(SeckillOrder::getUpdatedAt, LocalDateTime.now()));
        if (updated == 0) {
            return;
        }
        activityMapper.decrementClaimed(record.getActivityId(), record.getQuantity());
        userQuotaMapper.release(record.getActivityId(), record.getUserId(), record.getQuantity());
        releaseRedisAfterCommit(record);
    }

    private void releaseRedisAfterCommit(SeckillOrder record) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    releaseRedis(record);
                }
            });
        } else {
            releaseRedis(record);
        }
    }

    private void releaseRedis(SeckillOrder record) {
        try {
            stringRedisTemplate.execute(
                    RELEASE_SCRIPT,
                    List.of(stockKey(record.getActivityId()), usersKey(record.getActivityId())),
                    String.valueOf(record.getUserId()),
                    String.valueOf(record.getQuantity()));
        } catch (RuntimeException ex) {
            log.warn("Failed to release Redis seckill reservation for orderNo={}: {}",
                    record.getOrderNo(), ex.getMessage());
        }
    }

    private void resetCache(Long activityId) {
        try {
            stringRedisTemplate.delete(List.of(stockKey(activityId), usersKey(activityId)));
        } catch (RuntimeException ex) {
            log.warn("Failed to reset seckill cache for activityId={}: {}", activityId, ex.getMessage());
        }
    }

    private static String stockKey(Long activityId) {
        return STOCK_KEY_PREFIX + activityId;
    }

    private static String usersKey(Long activityId) {
        return USERS_KEY_PREFIX + activityId;
    }

    @Transactional(readOnly = true)
    public PageResult<AdminSeckillView> adminPage(long page, long size, String status, String keyword) {
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase();
        if (!normalizedStatus.isEmpty()
                && !STATUS_ENABLED.equals(normalizedStatus)
                && !STATUS_DISABLED.equals(normalizedStatus)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的秒杀活动状态，请刷新后重试");
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Page<SeckillActivity> result = activityMapper.selectPage(new Page<>(page, size),
                Wrappers.<SeckillActivity>lambdaQuery()
                        .eq(!normalizedStatus.isEmpty(), SeckillActivity::getStatus, normalizedStatus)
                        .like(!normalizedKeyword.isEmpty(), SeckillActivity::getName, normalizedKeyword)
                        .orderByDesc(SeckillActivity::getId));
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        Map<Long, Product> products = loadProducts(result.getRecords());
        Map<Long, ProductSku> skus = loadSkus(result.getRecords());
        LocalDateTime now = LocalDateTime.now();
        List<AdminSeckillView> views = result.getRecords().stream()
                .map(activity -> toAdminView(activity, products.get(activity.getProductId()),
                        skus.get(activity.getSkuId()), now))
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional
    public AdminSeckillView adminCreate(SeckillSaveRequest request) {
        LocalDateTime now = LocalDateTime.now();
        validateRequest(request, now);
        Product product = requireActivityProduct(request.productId());
        ProductSku sku = resolveActivitySku(request, product);
        validateProductAndStock(request, sku, 0);
        SeckillActivity activity = new SeckillActivity();
        applyRequest(activity, request, sku.getId());
        activity.setClaimedCount(0);
        activity.setStatus(STATUS_ENABLED);
        activity.setCreatedAt(now);
        activity.setUpdatedAt(now);
        activityMapper.insert(activity);
        return toAdminView(activity, product, sku, now);
    }

    @Transactional
    public AdminSeckillView adminUpdate(Long id, SeckillSaveRequest request) {
        LocalDateTime now = LocalDateTime.now();
        validateRequest(request, now);
        SeckillActivity activity = requireActivity(id);
        int claimed = activity.getClaimedCount() == null ? 0 : activity.getClaimedCount();
        if (request.totalQuantity() < claimed) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "秒杀数量不能小于已抢购数量，请调整");
        }
        Product product = requireActivityProduct(request.productId());
        ProductSku sku = resolveActivitySku(request, product);
        if (claimed > 0 && (!activity.getProductId().equals(request.productId())
                || !sku.getId().equals(activity.getSkuId()))) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "活动已有用户参与，暂不支持更换秒杀商品或规格，请新建活动");
        }
        validateProductAndStock(request, sku, claimed);
        applyRequest(activity, request, sku.getId());
        activity.setUpdatedAt(now);
        activityMapper.updateById(activity);
        resetCache(activity.getId());
        return toAdminView(activity, product, sku, now);
    }

    @Transactional
    public AdminSeckillView adminUpdateStatus(Long id, String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!STATUS_ENABLED.equals(normalized) && !STATUS_DISABLED.equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的秒杀活动状态，请刷新后重试");
        }
        SeckillActivity activity = requireActivity(id);
        activity.setStatus(normalized);
        activity.setUpdatedAt(LocalDateTime.now());
        activityMapper.updateById(activity);
        resetCache(activity.getId());
        Product product = productMapper.selectById(activity.getProductId());
        ProductSku sku = skuMapper.selectById(activity.getSkuId());
        return toAdminView(activity, product, sku, LocalDateTime.now());
    }

    private void validateRequest(SeckillSaveRequest request, LocalDateTime now) {
        if (!request.startTime().isBefore(request.endTime())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "活动结束时间需晚于开始时间，请调整");
        }
        if (!request.endTime().isAfter(now)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "活动结束时间需晚于当前时间，请调整");
        }
        if (request.perUserLimit() > request.totalQuantity()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "每人限购数量不能超过秒杀总量，请调整");
        }
    }

    private Product requireActivityProduct(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在，请刷新后重试");
        }
        if (!ProductStatus.ON_SALE.name().equals(product.getStatus())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择已上架的商品作为秒杀商品");
        }
        return product;
    }

    private ProductSku resolveActivitySku(SeckillSaveRequest request, Product product) {
        if (request.skuId() != null) {
            ProductSku sku = skuMapper.selectById(request.skuId());
            if (sku == null || !Boolean.TRUE.equals(sku.getEnabled()) || !product.getId().equals(sku.getProductId())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "所选商品规格不存在或已下架，请重新选择");
            }
            return sku;
        }
        List<ProductSku> skus = skuMapper.selectList(Wrappers.<ProductSku>lambdaQuery()
                .eq(ProductSku::getProductId, product.getId())
                .eq(ProductSku::getEnabled, true)
                .orderByAsc(ProductSku::getId));
        if (skus.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该商品暂无可售规格，请先到商品管理补充规格");
        }
        return skus.get(0);
    }

    private void validateProductAndStock(SeckillSaveRequest request, ProductSku sku, int alreadyClaimed) {
        if (request.seckillPrice().compareTo(sku.getPrice()) >= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "秒杀价需低于商品原价，请调整");
        }
        int additional = Math.max(0, request.totalQuantity() - alreadyClaimed);
        int stock = sku.getStock() == null ? 0 : sku.getStock();
        if (additional > stock) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "秒杀数量超过商品当前可售库存，请调整");
        }
    }

    private SeckillActivity requireActivity(Long id) {
        SeckillActivity activity = activityMapper.selectById(id);
        if (activity == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "秒杀活动不存在，请刷新后重试");
        }
        return activity;
    }

    private static void applyRequest(SeckillActivity activity, SeckillSaveRequest request, Long skuId) {
        activity.setName(request.name().trim());
        activity.setProductId(request.productId());
        activity.setSkuId(skuId);
        activity.setSeckillPrice(request.seckillPrice().setScale(2, RoundingMode.HALF_UP));
        activity.setTotalQuantity(request.totalQuantity());
        activity.setPerUserLimit(request.perUserLimit());
        activity.setStartTime(request.startTime());
        activity.setEndTime(request.endTime());
        activity.setDescription(request.description() == null ? "" : request.description().trim());
    }

    private Map<Long, Product> loadProducts(List<SeckillActivity> activities) {
        Set<Long> productIds = activities.stream().map(SeckillActivity::getProductId).collect(Collectors.toSet());
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return productMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity(), (left, right) -> left));
    }

    private Map<Long, ProductSku> loadSkus(List<SeckillActivity> activities) {
        Set<Long> skuIds = activities.stream().map(SeckillActivity::getSkuId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
        if (skuIds.isEmpty()) {
            return Map.of();
        }
        return skuMapper.selectByIds(skuIds).stream()
                .collect(Collectors.toMap(ProductSku::getId, Function.identity(), (left, right) -> left));
    }

    private Map<Long, Shop> loadShops(java.util.Collection<Product> products) {
        Set<Long> shopIds = products.stream()
                .map(Product::getShopId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (shopIds.isEmpty()) {
            return Map.of();
        }
        return shopMapper.selectByIds(shopIds).stream()
                .collect(Collectors.toMap(Shop::getId, Function.identity(), (left, right) -> left));
    }

    private static String phaseOf(SeckillActivity activity, LocalDateTime now) {
        if (now.isAfter(activity.getEndTime())) {
            return PHASE_ENDED;
        }
        if (activity.getClaimedCount() != null && activity.getClaimedCount() >= activity.getTotalQuantity()) {
            return PHASE_SOLD_OUT;
        }
        if (now.isBefore(activity.getStartTime())) {
            return PHASE_UPCOMING;
        }
        return PHASE_RUNNING;
    }

    private static int phaseOrder(String phase) {
        return switch (phase) {
            case PHASE_RUNNING -> 0;
            case PHASE_UPCOMING -> 1;
            case PHASE_SOLD_OUT -> 2;
            default -> 3;
        };
    }

    private static SeckillActivityView toPublicView(SeckillActivity activity, Product product,
                                                     ProductSku sku, Shop shop, String phase) {
        String image = sku.getImageUrl() != null && !sku.getImageUrl().isBlank()
                ? sku.getImageUrl()
                : (product.getImageUrl() == null ? "" : product.getImageUrl());
        return new SeckillActivityView(
                activity.getId(),
                activity.getName(),
                product.getId(),
                product.getName(),
                image,
                sku.getId(),
                sku.getSpecSummary() == null ? "" : sku.getSpecSummary(),
                product.getShopId(),
                shop == null ? "" : shop.getName(),
                sku.getPrice(),
                activity.getSeckillPrice(),
                activity.getPerUserLimit(),
                activity.getStartTime(),
                activity.getEndTime(),
                activity.getDescription() == null ? "" : activity.getDescription(),
                phase);
    }

    private static AdminSeckillView toAdminView(SeckillActivity activity, Product product,
                                                ProductSku sku, LocalDateTime now) {
        String image = sku != null && sku.getImageUrl() != null && !sku.getImageUrl().isBlank()
                ? sku.getImageUrl()
                : (product == null || product.getImageUrl() == null ? "" : product.getImageUrl());
        return new AdminSeckillView(
                activity.getId(),
                activity.getName(),
                activity.getProductId(),
                product == null ? "" : product.getName(),
                image,
                activity.getSkuId(),
                sku == null || sku.getSpecSummary() == null ? "" : sku.getSpecSummary(),
                sku == null ? null : sku.getPrice(),
                activity.getSeckillPrice(),
                activity.getTotalQuantity(),
                activity.getClaimedCount(),
                activity.getPerUserLimit(),
                activity.getStartTime(),
                activity.getEndTime(),
                activity.getDescription() == null ? "" : activity.getDescription(),
                activity.getStatus(),
                phaseOf(activity, now),
                activity.getCreatedAt(),
                activity.getUpdatedAt());
    }

    public record SeckillReservation(Long activityId, String activityName, BigDecimal seckillPrice, int quantity) {
    }
}

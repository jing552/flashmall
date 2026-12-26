package com.flashmall.coupon.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.dto.CheckoutCouponPreviewRequest;
import com.flashmall.coupon.dto.CouponSaveRequest;
import com.flashmall.coupon.entity.Coupon;
import com.flashmall.coupon.entity.UserCoupon;
import com.flashmall.coupon.enums.CouponScopeType;
import com.flashmall.coupon.mapper.CouponMapper;
import com.flashmall.coupon.mapper.UserCouponMapper;
import com.flashmall.coupon.vo.AdminCouponView;
import com.flashmall.coupon.vo.CheckoutCouponApplyView;
import com.flashmall.coupon.vo.CheckoutCouponPreviewView;
import com.flashmall.coupon.vo.CheckoutCouponView;
import com.flashmall.coupon.vo.CouponView;
import com.flashmall.coupon.vo.UserCouponView;
import com.flashmall.order.service.CheckoutLineResolver;
import com.flashmall.product.entity.Category;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.CategoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CouponService {

    public static final String STATUS_ENABLED = "ENABLED";
    public static final String STATUS_DISABLED = "DISABLED";
    public static final String USER_UNUSED = "UNUSED";
    public static final String USER_LOCKED = "LOCKED";
    public static final String USER_USED = "USED";
    public static final String USER_EXPIRED = "EXPIRED";
    public static final String CLAIM_AVAILABLE = "AVAILABLE";
    public static final String CLAIM_CLAIMED = "CLAIMED";
    public static final String CLAIM_SOLD_OUT = "SOLD_OUT";
    public static final String CLAIM_NOT_STARTED = "NOT_STARTED";
    public static final String CLAIM_ENDED = "ENDED";
    public static final int MAX_STACKABLE_COUPONS = 3;

    private static final Logger log = LoggerFactory.getLogger(CouponService.class);
    private static final String STOCK_KEY_PREFIX = "flashmall:coupon:stock:";
    private static final String CLAIMED_KEY_PREFIX = "flashmall:coupon:claimed:";
    private static final int REDIS_UNAVAILABLE = Integer.MIN_VALUE;
    private static final BigDecimal ZERO_AMOUNT = new BigDecimal("0.00");

    private static final String MSG_STACK_NOT_ALLOWED = "所选优惠券不可叠加，请仅保留一张优惠券";
    private static final String MSG_STACK_LIMIT = "每单最多叠加使用 3 张可叠加优惠券，请减少选择";
    private static final String MSG_COUPON_UNAVAILABLE = "所选优惠券暂不可用，请重新选择";
    private static final String MSG_COUPON_USED = "优惠券已被使用或暂不可用，请重新选择";
    private static final String MSG_THRESHOLD = "订单金额还未达到使用门槛，请重新选择优惠券";
    private static final String MSG_SCOPE = "所选优惠券不适用于当前订单商品，请重新选择";
    private static final String MSG_SECKILL_EXCLUDED = "该优惠券不适用于秒杀订单，请重新选择";

    private static final String REASON_SECKILL_EXCLUDED = "该优惠券不适用于秒杀订单";
    private static final String REASON_SCOPE_MISMATCH = "当前订单商品不适用于该优惠券";
    private static final String REASON_THRESHOLD_ALL = "订单金额未达到使用门槛";
    private static final String REASON_THRESHOLD_SCOPE = "适用商品金额未达到使用门槛";

    private static final DefaultRedisScript<Long> CLAIM_SCRIPT = new DefaultRedisScript<>(
            "local stockKey = KEYS[1] "
                    + "local claimedKey = KEYS[2] "
                    + "local userId = ARGV[1] "
                    + "local remaining = tonumber(ARGV[2]) "
                    + "local ttl = tonumber(ARGV[3]) "
                    + "if redis.call('EXISTS', stockKey) == 0 then "
                    + "  redis.call('SET', stockKey, remaining, 'EX', ttl) "
                    + "end "
                    + "if redis.call('SISMEMBER', claimedKey, userId) == 1 then return -2 end "
                    + "local stock = tonumber(redis.call('GET', stockKey)) "
                    + "if not stock or stock <= 0 then return -1 end "
                    + "redis.call('DECR', stockKey) "
                    + "redis.call('SADD', claimedKey, userId) "
                    + "redis.call('EXPIRE', claimedKey, ttl) "
                    + "return stock - 1",
            Long.class);

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "redis.call('DEL', KEYS[1]) "
                    + "redis.call('SREM', KEYS[2], ARGV[1]) "
                    + "return 1",
            Long.class);

    private final CouponMapper couponMapper;
    private final UserCouponMapper userCouponMapper;
    private final CategoryMapper categoryMapper;
    private final ProductMapper productMapper;
    private final ShopMapper shopMapper;
    private final CheckoutLineResolver checkoutLineResolver;
    private final StringRedisTemplate stringRedisTemplate;

    public CouponService(CouponMapper couponMapper, UserCouponMapper userCouponMapper,
                         CategoryMapper categoryMapper, ProductMapper productMapper,
                         ShopMapper shopMapper, CheckoutLineResolver checkoutLineResolver,
                         StringRedisTemplate stringRedisTemplate) {
        this.couponMapper = couponMapper;
        this.userCouponMapper = userCouponMapper;
        this.categoryMapper = categoryMapper;
        this.productMapper = productMapper;
        this.shopMapper = shopMapper;
        this.checkoutLineResolver = checkoutLineResolver;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Transactional(readOnly = true)
    public List<CouponView> listCampaign(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        List<Coupon> coupons = couponMapper.selectList(Wrappers.<Coupon>lambdaQuery()
                .eq(Coupon::getStatus, STATUS_ENABLED)
                .ge(Coupon::getClaimEnd, now)
                .ge(Coupon::getValidEnd, now)
                .orderByAsc(Coupon::getId));
        if (coupons.isEmpty()) {
            return List.of();
        }
        Map<Long, String> scopeNames = resolveScopeNames(coupons);
        Set<Long> claimedCouponIds = userId == null
                ? Set.of()
                : userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                                .eq(UserCoupon::getUserId, userId)
                                .in(UserCoupon::getCouponId, coupons.stream().map(Coupon::getId).toList()))
                        .stream()
                        .map(UserCoupon::getCouponId)
                        .collect(Collectors.toSet());
        return coupons.stream()
                .map(coupon -> new CouponView(
                        coupon.getId(),
                        coupon.getName(),
                        coupon.getThresholdAmount(),
                        coupon.getDiscountAmount(),
                        coupon.getDescription(),
                        coupon.getClaimStart(),
                        coupon.getClaimEnd(),
                        coupon.getValidStart(),
                        coupon.getValidEnd(),
                        claimedCouponIds.contains(coupon.getId()),
                        claimStateOf(coupon, claimedCouponIds.contains(coupon.getId()), now),
                        scopeTypeOf(coupon).name(),
                        scopeIdOf(coupon),
                        scopeNames.getOrDefault(coupon.getId(), "全场通用"),
                        Boolean.TRUE.equals(coupon.getStackable()),
                        Boolean.TRUE.equals(coupon.getExcludeSeckill())))
                .toList();
    }

    private static String claimStateOf(Coupon coupon, boolean claimed, LocalDateTime now) {
        if (claimed) {
            return CLAIM_CLAIMED;
        }
        if (now.isBefore(coupon.getClaimStart())) {
            return CLAIM_NOT_STARTED;
        }
        if (now.isAfter(coupon.getClaimEnd())) {
            return CLAIM_ENDED;
        }
        if (coupon.getClaimedCount() != null && coupon.getTotalQuantity() != null
                && coupon.getClaimedCount() >= coupon.getTotalQuantity()) {
            return CLAIM_SOLD_OUT;
        }
        return CLAIM_AVAILABLE;
    }

    @Transactional
    public UserCouponView claim(Long userId, Long couponId) {
        Coupon coupon = couponMapper.selectById(couponId);
        if (coupon == null || !STATUS_ENABLED.equals(coupon.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "优惠券暂时无法领取，请稍后再试");
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(coupon.getClaimStart())) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券尚未开始领取，请稍后再来");
        }
        if (now.isAfter(coupon.getClaimEnd())) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券已停止领取，请看看其他优惠券吧");
        }
        if (now.isAfter(coupon.getValidEnd())) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券已过期，请看看其他优惠券吧");
        }
        Long existing = userCouponMapper.selectCount(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .eq(UserCoupon::getCouponId, couponId));
        if (existing != null && existing > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "你已经领取过这张优惠券了，请勿重复领取");
        }

        // Redis Lua 原子校验库存与每人限领，数据库更新与唯一索引兜底，避免高并发下超发
        boolean redisReserved;
        int redisResult = tryReserveInRedis(coupon, userId, now);
        if (redisResult == -2) {
            throw new BusinessException(ErrorCode.CONFLICT, "你已经领取过这张优惠券了，请勿重复领取");
        }
        if (redisResult == -1) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券已被领完，请看看其他优惠券吧");
        }
        redisReserved = redisResult != REDIS_UNAVAILABLE;

        try {
            if (couponMapper.incrementClaimed(couponId) == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, "优惠券已被领完，请看看其他优惠券吧");
            }
            UserCoupon userCoupon = new UserCoupon();
            userCoupon.setUserId(userId);
            userCoupon.setCouponId(couponId);
            userCoupon.setStatus(USER_UNUSED);
            userCoupon.setClaimedAt(now);
            userCoupon.setCreatedAt(now);
            userCoupon.setUpdatedAt(now);
            userCouponMapper.insert(userCoupon);
            String scopeName = resolveScopeNames(List.of(coupon)).getOrDefault(couponId, "全场通用");
            return toUserCouponView(userCoupon, coupon, now, scopeName);
        } catch (DuplicateKeyException ex) {
            if (redisReserved) {
                compensateRedisClaim(couponId, userId);
            }
            throw new BusinessException(ErrorCode.CONFLICT, "你已经领取过这张优惠券了，请勿重复领取");
        } catch (RuntimeException ex) {
            if (redisReserved) {
                compensateRedisClaim(couponId, userId);
            }
            throw ex;
        }
    }

    private int tryReserveInRedis(Coupon coupon, Long userId, LocalDateTime now) {
        int total = coupon.getTotalQuantity() == null ? 0 : coupon.getTotalQuantity();
        int claimed = coupon.getClaimedCount() == null ? 0 : coupon.getClaimedCount();
        int remaining = Math.max(0, total - claimed);
        long ttlSeconds = Math.max(60,
                Duration.between(now, coupon.getValidEnd()).getSeconds() + 86400);
        try {
            Long result = stringRedisTemplate.execute(
                    CLAIM_SCRIPT,
                    List.of(stockKey(coupon.getId()), claimedKey(coupon.getId())),
                    String.valueOf(userId),
                    String.valueOf(remaining),
                    String.valueOf(ttlSeconds));
            return result == null ? REDIS_UNAVAILABLE : result.intValue();
        } catch (RuntimeException ex) {
            log.warn("Redis coupon claim check unavailable, falling back to database: {}",
                    ex.getMessage());
            return REDIS_UNAVAILABLE;
        }
    }

    private void compensateRedisClaim(Long couponId, Long userId) {
        try {
            stringRedisTemplate.execute(
                    RELEASE_SCRIPT,
                    List.of(stockKey(couponId), claimedKey(couponId)),
                    String.valueOf(userId));
        } catch (RuntimeException ex) {
            log.warn("Failed to compensate Redis coupon claim for couponId={}: {}",
                    couponId, ex.getMessage());
        }
    }

    private void resetStockCache(Long couponId) {
        try {
            stringRedisTemplate.delete(stockKey(couponId));
        } catch (RuntimeException ex) {
            log.warn("Failed to reset coupon stock cache for couponId={}: {}",
                    couponId, ex.getMessage());
        }
    }

    private static String stockKey(Long couponId) {
        return STOCK_KEY_PREFIX + couponId;
    }

    private static String claimedKey(Long couponId) {
        return CLAIMED_KEY_PREFIX + couponId;
    }

    @Transactional(readOnly = true)
    public List<UserCouponView> myCoupons(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        List<UserCoupon> userCoupons = userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .orderByDesc(UserCoupon::getClaimedAt)
                .orderByDesc(UserCoupon::getId));
        if (userCoupons.isEmpty()) {
            return List.of();
        }
        List<Coupon> coupons = couponMapper.selectByIds(userCoupons.stream()
                .map(UserCoupon::getCouponId)
                .distinct()
                .toList());
        Map<Long, Coupon> couponMap = coupons.stream()
                .collect(Collectors.toMap(Coupon::getId, Function.identity()));
        Map<Long, String> scopeNames = resolveScopeNames(coupons);
        List<UserCouponView> views = new ArrayList<>();
        for (UserCoupon userCoupon : userCoupons) {
            Coupon coupon = couponMap.get(userCoupon.getCouponId());
            if (coupon == null) {
                continue;
            }
            views.add(toUserCouponView(userCoupon, coupon, now,
                    scopeNames.getOrDefault(coupon.getId(), "全场通用")));
        }
        return views;
    }

    /**
     * Legacy checkout list endpoint: only evaluates full-store coupons against a known order amount.
     * Scoped coupons cannot be matched without order items, so they are returned unusable.
     */
    @Transactional(readOnly = true)
    public List<CheckoutCouponView> checkoutCoupons(Long userId, BigDecimal amount) {
        BigDecimal safeAmount = amount == null ? ZERO_AMOUNT : amount;
        List<OrderItemContext> items = List.of(
                new OrderItemContext(null, null, null, safeAmount.setScale(2, RoundingMode.HALF_UP)));
        return evaluateCheckoutCoupons(userId, items, false).stream()
                .map(EvaluatedCoupon::view)
                .toList();
    }

    @Transactional(readOnly = true)
    public CheckoutCouponPreviewView previewCheckout(Long userId, CheckoutCouponPreviewRequest request) {
        List<CheckoutLineResolver.Item> items = request.items().stream()
                .map(item -> new CheckoutLineResolver.Item(
                        item.productId(), item.skuId(), item.quantity()))
                .toList();
        CheckoutLineResolver.ResolvedCheckout resolved =
                checkoutLineResolver.resolve(userId, items, request.seckillId());
        boolean seckillOrder = resolved.seckillOrder();
        List<OrderItemContext> contexts = new ArrayList<>();
        BigDecimal originalAmount = ZERO_AMOUNT;
        for (CheckoutLineResolver.ResolvedLine line : resolved.lines()) {
            Product product = line.product();
            contexts.add(new OrderItemContext(
                    product.getId(), product.getCategoryId(), product.getShopId(), line.subtotal()));
            originalAmount = originalAmount.add(line.subtotal());
        }
        originalAmount = originalAmount.setScale(2, RoundingMode.HALF_UP);
        List<EvaluatedCoupon> evaluated = evaluateCheckoutCoupons(userId, contexts, seckillOrder);
        Map<Long, EvaluatedCoupon> byUserCoupon = evaluated.stream()
                .collect(Collectors.toMap(e -> e.userCoupon().getId(), Function.identity()));
        List<Long> selectedIds = normalizeIds(request.selectedUserCouponIds());
        StackPlan plan = buildPlan(selectedIds, byUserCoupon, originalAmount);
        List<CheckoutCouponApplyView> applied = plan.coupons().stream()
                .map(c -> new CheckoutCouponApplyView(c.userCouponId(), c.couponId(), c.couponName(),
                        c.discountAmount()))
                .toList();
        BigDecimal discount = plan.totalDiscount();
        BigDecimal payable = originalAmount.subtract(discount).max(ZERO_AMOUNT).setScale(2, RoundingMode.HALF_UP);
        return new CheckoutCouponPreviewView(
                evaluated.stream().map(EvaluatedCoupon::view).sorted(Comparator
                        .comparing(CheckoutCouponView::usable).reversed()
                        .thenComparing(CheckoutCouponView::estimatedDiscount, Comparator.reverseOrder())
                        .thenComparing(CheckoutCouponView::userCouponId, Comparator.reverseOrder())).toList(),
                applied,
                applied.stream().map(CheckoutCouponApplyView::userCouponId).toList(),
                originalAmount.setScale(2, RoundingMode.HALF_UP),
                discount,
                payable,
                MAX_STACKABLE_COUPONS);
    }

    private List<EvaluatedCoupon> evaluateCheckoutCoupons(Long userId, List<OrderItemContext> items,
                                                          boolean seckillOrder) {
        LocalDateTime now = LocalDateTime.now();
        List<UserCoupon> userCoupons = userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .eq(UserCoupon::getStatus, USER_UNUSED));
        if (userCoupons.isEmpty()) {
            return List.of();
        }
        List<Coupon> coupons = couponMapper.selectByIds(userCoupons.stream()
                .map(UserCoupon::getCouponId)
                .distinct()
                .toList());
        Map<Long, Coupon> couponMap = coupons.stream()
                .collect(Collectors.toMap(Coupon::getId, Function.identity()));
        Map<Long, String> scopeNames = resolveScopeNames(coupons);
        List<EvaluatedCoupon> result = new ArrayList<>();
        for (UserCoupon userCoupon : userCoupons) {
            Coupon coupon = couponMap.get(userCoupon.getCouponId());
            if (coupon == null || now.isBefore(coupon.getValidStart()) || now.isAfter(coupon.getValidEnd())) {
                continue;
            }
            CouponEvaluation evaluation = evaluateCoupon(coupon, items, seckillOrder);
            String scopeName = scopeNames.getOrDefault(coupon.getId(), "全场通用");
            CheckoutCouponView view = new CheckoutCouponView(
                    userCoupon.getId(),
                    coupon.getId(),
                    coupon.getName(),
                    coupon.getThresholdAmount(),
                    coupon.getDiscountAmount(),
                    coupon.getValidEnd(),
                    evaluation.usable(),
                    Boolean.TRUE.equals(coupon.getStackable()),
                    scopeTypeOf(coupon).name(),
                    scopeIdOf(coupon),
                    scopeName,
                    Boolean.TRUE.equals(coupon.getExcludeSeckill()),
                    evaluation.eligibleAmount(),
                    evaluation.estimatedDiscount(),
                    evaluation.unusableReason());
            result.add(new EvaluatedCoupon(userCoupon, coupon, evaluation.eligibleAmount(),
                    evaluation.estimatedDiscount(), evaluation.usable(), evaluation.unusableReason(), view));
        }
        return result;
    }

    private CouponEvaluation evaluateCoupon(Coupon coupon, List<OrderItemContext> items, boolean seckillOrder) {
        CouponScopeType scope = scopeTypeOf(coupon);
        if (seckillOrder && Boolean.TRUE.equals(coupon.getExcludeSeckill())) {
            return new CouponEvaluation(ZERO_AMOUNT, ZERO_AMOUNT, false, REASON_SECKILL_EXCLUDED);
        }
        BigDecimal eligible = ZERO_AMOUNT;
        int matchedLines = 0;
        Long scopeId = coupon.getScopeId();
        for (OrderItemContext item : items) {
            boolean matches = switch (scope) {
                case ALL -> true;
                case CATEGORY -> scopeId != null && scopeId.equals(item.categoryId());
                case PRODUCT -> scopeId != null && scopeId.equals(item.productId());
                case SHOP -> scopeId != null && scopeId.equals(item.shopId());
            };
            if (matches) {
                eligible = eligible.add(item.amount());
                matchedLines++;
            }
        }
        if (matchedLines == 0 || eligible.compareTo(BigDecimal.ZERO) <= 0) {
            return new CouponEvaluation(ZERO_AMOUNT, ZERO_AMOUNT, false,
                    scope == CouponScopeType.ALL ? REASON_THRESHOLD_ALL : REASON_SCOPE_MISMATCH);
        }
        if (eligible.compareTo(coupon.getThresholdAmount()) < 0) {
            return new CouponEvaluation(eligible.setScale(2, RoundingMode.HALF_UP), ZERO_AMOUNT, false,
                    scope == CouponScopeType.ALL ? REASON_THRESHOLD_ALL : REASON_THRESHOLD_SCOPE);
        }
        BigDecimal estimated = coupon.getDiscountAmount().min(eligible).setScale(2, RoundingMode.HALF_UP);
        return new CouponEvaluation(eligible.setScale(2, RoundingMode.HALF_UP), estimated, true, "");
    }

    private StackPlan buildPlan(List<Long> sortedIds, Map<Long, EvaluatedCoupon> byUserCoupon,
                                BigDecimal orderAmount) {
        if (sortedIds.isEmpty()) {
            return new StackPlan(List.of(), ZERO_AMOUNT);
        }
        if (sortedIds.size() > MAX_STACKABLE_COUPONS) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_STACK_LIMIT);
        }
        for (Long id : sortedIds) {
            EvaluatedCoupon evaluated = byUserCoupon.get(id);
            if (evaluated == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_COUPON_UNAVAILABLE);
            }
            if (sortedIds.size() > 1 && !Boolean.TRUE.equals(evaluated.coupon().getStackable())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_STACK_NOT_ALLOWED);
            }
            if (!evaluated.usable()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, reserveMessage(evaluated.unusableReason()));
            }
        }
        BigDecimal remaining = orderAmount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = ZERO_AMOUNT;
        List<ReservedCoupon> applied = new ArrayList<>();
        for (Long id : sortedIds) {
            EvaluatedCoupon evaluated = byUserCoupon.get(id);
            BigDecimal discount = evaluated.estimatedDiscount().min(remaining).setScale(2, RoundingMode.HALF_UP);
            if (discount.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            applied.add(new ReservedCoupon(id, evaluated.coupon().getId(), evaluated.coupon().getName(), discount));
            remaining = remaining.subtract(discount);
            total = total.add(discount);
        }
        return new StackPlan(applied, total.setScale(2, RoundingMode.HALF_UP));
    }

    private static String reserveMessage(String reason) {
        if (REASON_SECKILL_EXCLUDED.equals(reason)) {
            return MSG_SECKILL_EXCLUDED;
        }
        if (REASON_SCOPE_MISMATCH.equals(reason)) {
            return MSG_SCOPE;
        }
        if (REASON_THRESHOLD_ALL.equals(reason) || REASON_THRESHOLD_SCOPE.equals(reason)) {
            return MSG_THRESHOLD;
        }
        return MSG_COUPON_UNAVAILABLE;
    }

    @Transactional
    public ReservedCoupons reserveForOrder(Long userId, List<Long> userCouponIds, List<OrderItemContext> items,
                                           boolean seckillOrder, String orderNo) {
        List<Long> ids = normalizeIds(userCouponIds);
        if (ids.isEmpty()) {
            return null;
        }
        if (ids.size() > MAX_STACKABLE_COUPONS) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_STACK_LIMIT);
        }
        BigDecimal originalAmount = items.stream()
                .map(OrderItemContext::amount)
                .reduce(ZERO_AMOUNT, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        List<UserCoupon> userCoupons = userCouponMapper.selectByIds(ids);
        Map<Long, UserCoupon> userCouponMap = userCoupons.stream()
                .collect(Collectors.toMap(UserCoupon::getId, Function.identity()));
        Map<Long, Coupon> couponMap = couponMapper.selectByIds(userCoupons.stream()
                        .map(UserCoupon::getCouponId).distinct().toList()).stream()
                .collect(Collectors.toMap(Coupon::getId, Function.identity()));

        for (Long id : ids) {
            UserCoupon userCoupon = userCouponMap.get(id);
            if (userCoupon == null || !userCoupon.getUserId().equals(userId)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "优惠券不存在，请重新选择");
            }
            if (couponMap.get(userCoupon.getCouponId()) == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "优惠券不存在，请重新选择");
            }
        }
        if (ids.size() > 1) {
            for (Long id : ids) {
                Coupon coupon = couponMap.get(userCouponMap.get(id).getCouponId());
                if (!Boolean.TRUE.equals(coupon.getStackable())) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_STACK_NOT_ALLOWED);
                }
            }
        }

        LocalDateTime now = LocalDateTime.now();
        Map<Long, EvaluatedCoupon> evaluations = new HashMap<>();
        for (Long id : ids) {
            UserCoupon userCoupon = userCouponMap.get(id);
            Coupon coupon = couponMap.get(userCoupon.getCouponId());
            if (!USER_UNUSED.equals(userCoupon.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, MSG_COUPON_USED);
            }
            if (now.isBefore(coupon.getValidStart())) {
                throw new BusinessException(ErrorCode.CONFLICT, "优惠券尚未生效，请稍后再使用");
            }
            if (now.isAfter(coupon.getValidEnd())) {
                throw new BusinessException(ErrorCode.CONFLICT, "优惠券已过期，请重新选择");
            }
            CouponEvaluation evaluation = evaluateCoupon(coupon, items, seckillOrder);
            if (!evaluation.usable()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, reserveMessage(evaluation.unusableReason()));
            }
            evaluations.put(id, new EvaluatedCoupon(userCoupon, coupon, evaluation.eligibleAmount(),
                    evaluation.estimatedDiscount(), true, "", null));
        }

        StackPlan plan = buildPlan(ids, evaluations, originalAmount);
        for (ReservedCoupon reserved : plan.coupons()) {
            int locked = userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                    .eq(UserCoupon::getId, reserved.userCouponId())
                    .eq(UserCoupon::getUserId, userId)
                    .eq(UserCoupon::getStatus, USER_UNUSED)
                    .set(UserCoupon::getStatus, USER_LOCKED)
                    .set(UserCoupon::getLockedOrderNo, orderNo)
                    .set(UserCoupon::getUpdatedAt, now));
            if (locked == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, MSG_COUPON_USED);
            }
        }
        return new ReservedCoupons(plan.coupons(), plan.totalDiscount());
    }

    public void attachOrder(String orderNo, Long orderId) {
        if (orderNo == null || orderId == null) {
            return;
        }
        userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getLockedOrderNo, orderNo)
                .eq(UserCoupon::getStatus, USER_LOCKED)
                .set(UserCoupon::getOrderId, orderId)
                .set(UserCoupon::getUpdatedAt, LocalDateTime.now()));
    }

    public void releaseByOrderNo(String orderNo) {
        if (orderNo == null) {
            return;
        }
        userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getLockedOrderNo, orderNo)
                .eq(UserCoupon::getStatus, USER_LOCKED)
                .set(UserCoupon::getStatus, USER_UNUSED)
                .set(UserCoupon::getOrderId, null)
                .set(UserCoupon::getLockedOrderNo, null)
                .set(UserCoupon::getUpdatedAt, LocalDateTime.now()));
    }

    public void releaseByOrderId(Long orderId, LocalDateTime now) {
        if (orderId == null) {
            return;
        }
        userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getOrderId, orderId)
                .eq(UserCoupon::getStatus, USER_LOCKED)
                .set(UserCoupon::getStatus, USER_UNUSED)
                .set(UserCoupon::getOrderId, null)
                .set(UserCoupon::getLockedOrderNo, null)
                .set(UserCoupon::getUsedAt, null)
                .set(UserCoupon::getUpdatedAt, now));
    }

    public void markUsedByOrder(Long orderId, LocalDateTime now) {
        if (orderId == null) {
            return;
        }
        userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getOrderId, orderId)
                .eq(UserCoupon::getStatus, USER_LOCKED)
                .set(UserCoupon::getStatus, USER_USED)
                .set(UserCoupon::getUsedAt, now)
                .set(UserCoupon::getUpdatedAt, now));
    }

    @Transactional(readOnly = true)
    public PageResult<AdminCouponView> adminPage(long page, long size, String status, String keyword) {
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase();
        if (!normalizedStatus.isEmpty()
                && !STATUS_ENABLED.equals(normalizedStatus)
                && !STATUS_DISABLED.equals(normalizedStatus)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的优惠券状态，请刷新后重试");
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Page<Coupon> result = couponMapper.selectPage(new Page<>(page, size), Wrappers.<Coupon>lambdaQuery()
                .eq(!normalizedStatus.isEmpty(), Coupon::getStatus, normalizedStatus)
                .like(!normalizedKeyword.isEmpty(), Coupon::getName, normalizedKeyword)
                .orderByDesc(Coupon::getId));
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        List<Long> couponIds = result.getRecords().stream().map(Coupon::getId).toList();
        Map<Long, Long> usedCounts = userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                        .in(UserCoupon::getCouponId, couponIds)
                        .eq(UserCoupon::getStatus, USER_USED))
                .stream()
                .collect(Collectors.groupingBy(UserCoupon::getCouponId, Collectors.counting()));
        Map<Long, String> scopeNames = resolveScopeNames(result.getRecords());
        List<AdminCouponView> views = result.getRecords().stream()
                .map(coupon -> AdminCouponView.from(coupon, usedCounts.getOrDefault(coupon.getId(), 0L),
                        scopeNames.getOrDefault(coupon.getId(), "全场通用")))
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional
    public AdminCouponView adminCreate(CouponSaveRequest request) {
        validateCouponRequest(request);
        LocalDateTime now = LocalDateTime.now();
        Coupon coupon = new Coupon();
        applyRequest(coupon, request);
        coupon.setClaimedCount(0);
        coupon.setStatus(STATUS_ENABLED);
        coupon.setCreatedAt(now);
        coupon.setUpdatedAt(now);
        couponMapper.insert(coupon);
        String scopeName = resolveScopeNames(List.of(coupon)).getOrDefault(coupon.getId(), "全场通用");
        return AdminCouponView.from(coupon, 0L, scopeName);
    }

    @Transactional
    public AdminCouponView adminUpdate(Long id, CouponSaveRequest request) {
        validateCouponRequest(request);
        Coupon coupon = requireCoupon(id);
        if (request.totalQuantity() < coupon.getClaimedCount()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "发行数量不能小于已领取数量，请调整");
        }
        if (coupon.getClaimedCount() != null && coupon.getClaimedCount() > 0) {
            validateLockedRuleFields(coupon, request);
        }
        applyRequest(coupon, request);
        coupon.setUpdatedAt(LocalDateTime.now());
        couponMapper.updateById(coupon);
        resetStockCache(coupon.getId());
        return toAdminView(coupon);
    }

    @Transactional
    public AdminCouponView adminUpdateStatus(Long id, String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!STATUS_ENABLED.equals(normalized) && !STATUS_DISABLED.equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的优惠券状态，请刷新后重试");
        }
        Coupon coupon = requireCoupon(id);
        coupon.setStatus(normalized);
        coupon.setUpdatedAt(LocalDateTime.now());
        couponMapper.updateById(coupon);
        resetStockCache(coupon.getId());
        return toAdminView(coupon);
    }

    private AdminCouponView toAdminView(Coupon coupon) {
        Long used = userCouponMapper.selectCount(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getCouponId, coupon.getId())
                .eq(UserCoupon::getStatus, USER_USED));
        String scopeName = resolveScopeNames(List.of(coupon)).getOrDefault(coupon.getId(), "全场通用");
        return AdminCouponView.from(coupon, used == null ? 0L : used, scopeName);
    }

    private Coupon requireCoupon(Long id) {
        Coupon coupon = couponMapper.selectById(id);
        if (coupon == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "优惠券不存在，请刷新后重试");
        }
        return coupon;
    }

    private void validateLockedRuleFields(Coupon existing, CouponSaveRequest request) {
        CouponScopeType requestedScope = CouponScopeType.parse(request.scopeType());
        Long requestedScopeId = requestedScope == CouponScopeType.ALL ? null : request.scopeId();
        boolean unchanged = scopeTypeOf(existing) == requestedScope
                && java.util.Objects.equals(scopeIdOf(existing), requestedScopeId)
                && Boolean.TRUE.equals(existing.getStackable()) == Boolean.TRUE.equals(request.stackable())
                && Boolean.TRUE.equals(existing.getExcludeSeckill()) == Boolean.TRUE.equals(request.excludeSeckill());
        if (!unchanged) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券");
        }
    }

    private void validateCouponRequest(CouponSaveRequest request) {
        if (request.claimStart().isAfter(request.claimEnd())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "领取开始时间不能晚于领取结束时间，请调整");
        }
        if (request.validStart().isAfter(request.validEnd())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "使用开始时间不能晚于使用结束时间，请调整");
        }
        if (request.claimEnd().isAfter(request.validEnd())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "领取结束时间不能晚于使用结束时间，请调整");
        }
        BigDecimal threshold = request.thresholdAmount() == null ? BigDecimal.ZERO : request.thresholdAmount();
        if (threshold.compareTo(BigDecimal.ZERO) > 0
                && request.discountAmount().compareTo(threshold) >= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "满减券的优惠金额需小于使用门槛，请调整");
        }
        CouponScopeType scope = CouponScopeType.parse(request.scopeType());
        if (scope == CouponScopeType.ALL) {
            return;
        }
        String label = scopeLabel(scope);
        if (request.scopeId() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择优惠券适用的" + label);
        }
        boolean exists = switch (scope) {
            case CATEGORY -> categoryMapper.selectById(request.scopeId()) != null;
            case PRODUCT -> productMapper.selectById(request.scopeId()) != null;
            case SHOP -> shopMapper.selectById(request.scopeId()) != null;
            default -> true;
        };
        if (!exists) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "所选适用" + label + "不存在，请重新选择");
        }
    }

    private static String scopeLabel(CouponScopeType scope) {
        return switch (scope) {
            case CATEGORY -> "分类";
            case PRODUCT -> "商品";
            case SHOP -> "店铺";
            default -> "";
        };
    }

    private static void applyRequest(Coupon coupon, CouponSaveRequest request) {
        CouponScopeType scope = CouponScopeType.parse(request.scopeType());
        coupon.setName(request.name().trim());
        coupon.setThresholdAmount(request.thresholdAmount().setScale(2, RoundingMode.HALF_UP));
        coupon.setDiscountAmount(request.discountAmount().setScale(2, RoundingMode.HALF_UP));
        coupon.setScopeType(scope.name());
        coupon.setScopeId(scope == CouponScopeType.ALL ? null : request.scopeId());
        coupon.setStackable(Boolean.TRUE.equals(request.stackable()));
        coupon.setExcludeSeckill(Boolean.TRUE.equals(request.excludeSeckill()));
        coupon.setTotalQuantity(request.totalQuantity());
        coupon.setClaimStart(request.claimStart());
        coupon.setClaimEnd(request.claimEnd());
        coupon.setValidStart(request.validStart());
        coupon.setValidEnd(request.validEnd());
        coupon.setDescription(request.description() == null ? "" : request.description().trim());
    }

    private static UserCouponView toUserCouponView(UserCoupon userCoupon, Coupon coupon, LocalDateTime now,
                                                   String scopeName) {
        String status = userCoupon.getStatus();
        if (USER_UNUSED.equals(status) && now.isAfter(coupon.getValidEnd())) {
            status = USER_EXPIRED;
        }
        return new UserCouponView(
                userCoupon.getId(),
                coupon.getId(),
                coupon.getName(),
                coupon.getThresholdAmount(),
                coupon.getDiscountAmount(),
                coupon.getDescription(),
                status,
                coupon.getValidStart(),
                coupon.getValidEnd(),
                userCoupon.getClaimedAt(),
                userCoupon.getUsedAt(),
                scopeTypeOf(coupon).name(),
                scopeIdOf(coupon),
                scopeName,
                Boolean.TRUE.equals(coupon.getStackable()),
                Boolean.TRUE.equals(coupon.getExcludeSeckill()));
    }

    private Map<Long, String> resolveScopeNames(List<Coupon> coupons) {
        if (coupons == null || coupons.isEmpty()) {
            return Map.of();
        }
        Set<Long> categoryIds = new HashSet<>();
        Set<Long> productIds = new HashSet<>();
        Set<Long> shopIds = new HashSet<>();
        for (Coupon coupon : coupons) {
            Long scopeId = coupon.getScopeId();
            if (scopeId == null) {
                continue;
            }
            switch (scopeTypeOf(coupon)) {
                case CATEGORY -> categoryIds.add(scopeId);
                case PRODUCT -> productIds.add(scopeId);
                case SHOP -> shopIds.add(scopeId);
                default -> {
                }
            }
        }
        Map<Long, String> categoryNames = categoryIds.isEmpty() ? Map.of()
                : categoryMapper.selectByIds(categoryIds).stream()
                        .collect(Collectors.toMap(Category::getId, Category::getName));
        Map<Long, String> productNames = productIds.isEmpty() ? Map.of()
                : productMapper.selectByIds(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Product::getName));
        Map<Long, String> shopNames = shopIds.isEmpty() ? Map.of()
                : shopMapper.selectByIds(shopIds).stream()
                        .collect(Collectors.toMap(Shop::getId, Shop::getName));
        Map<Long, String> result = new HashMap<>();
        for (Coupon coupon : coupons) {
            CouponScopeType scope = scopeTypeOf(coupon);
            Long scopeId = coupon.getScopeId();
            String name = switch (scope) {
                case ALL -> "全场通用";
                case CATEGORY -> {
                    String n = scopeId == null ? null : categoryNames.get(scopeId);
                    yield n == null ? "指定分类" : "分类：" + n;
                }
                case PRODUCT -> {
                    String n = scopeId == null ? null : productNames.get(scopeId);
                    yield n == null ? "指定商品" : "商品：" + n;
                }
                case SHOP -> {
                    String n = scopeId == null ? null : shopNames.get(scopeId);
                    yield n == null ? "指定店铺" : "店铺：" + n;
                }
            };
            result.put(coupon.getId(), name);
        }
        return result;
    }

    private static CouponScopeType scopeTypeOf(Coupon coupon) {
        try {
            return CouponScopeType.parse(coupon.getScopeType());
        } catch (BusinessException ex) {
            return CouponScopeType.ALL;
        }
    }

    private static Long scopeIdOf(Coupon coupon) {
        return scopeTypeOf(coupon) == CouponScopeType.ALL ? null : coupon.getScopeId();
    }

    private static List<Long> normalizeIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream()
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .sorted()
                .toList();
    }

    public record OrderItemContext(Long productId, Long categoryId, Long shopId, BigDecimal amount) {
    }

    public record ReservedCoupon(Long userCouponId, Long couponId, String couponName, BigDecimal discountAmount) {
    }

    public record ReservedCoupons(List<ReservedCoupon> coupons, BigDecimal totalDiscount) {
        public String namesText() {
            return coupons.stream().map(ReservedCoupon::couponName)
                    .collect(Collectors.joining("、"));
        }

        public Long primaryUserCouponId() {
            return coupons.isEmpty() ? null : coupons.get(0).userCouponId();
        }
    }

    private record CouponEvaluation(BigDecimal eligibleAmount, BigDecimal estimatedDiscount,
                                    boolean usable, String unusableReason) {
    }

    private record EvaluatedCoupon(UserCoupon userCoupon, Coupon coupon, BigDecimal eligibleAmount,
                                   BigDecimal estimatedDiscount, boolean usable, String unusableReason,
                                   CheckoutCouponView view) {
    }

    private record StackPlan(List<ReservedCoupon> coupons, BigDecimal totalDiscount) {
    }
}

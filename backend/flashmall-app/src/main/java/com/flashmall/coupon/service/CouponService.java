package com.flashmall.coupon.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.dto.CheckoutCouponPreviewRequest;
import com.flashmall.coupon.dto.ShopCouponSelectionRequest;
import com.flashmall.coupon.entity.Coupon;
import com.flashmall.coupon.entity.UserCoupon;
import com.flashmall.coupon.enums.CouponScopeType;
import com.flashmall.coupon.mapper.CouponMapper;
import com.flashmall.coupon.mapper.UserCouponMapper;
import com.flashmall.coupon.vo.CheckoutCouponApplyView;
import com.flashmall.coupon.vo.CheckoutCouponPreviewView;
import com.flashmall.coupon.vo.CheckoutCouponView;
import com.flashmall.coupon.vo.CheckoutShopCouponGroupView;
import com.flashmall.coupon.vo.CouponView;
import com.flashmall.coupon.vo.UserCouponView;
import com.flashmall.order.service.CheckoutLineResolver;
import com.flashmall.product.entity.Product;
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
import java.util.LinkedHashMap;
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
    public static final String CLAIM_TOKEN = "CLAIM";
    public static final int MAX_STACKABLE_COUPONS = 3;

    private static final Logger log = LoggerFactory.getLogger(CouponService.class);
    public static final String STOCK_KEY_PREFIX = "flashmall:coupon:stock:";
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
    private static final String MSG_MIXED_COUPON_MODE = "请按店铺选择优惠券，请勿同时提交整单优惠券";
    private static final String MSG_MULTI_SHOP_LEGACY = "多店铺订单请按店铺分别选择优惠券";
    private static final String MSG_DUPLICATE_SHOP_SELECTION = "同一店铺只能提交一组优惠券，请重新选择";
    private static final String MSG_UNKNOWN_SHOP_SELECTION = "所选店铺不在当前订单商品中，请重新选择";
    private static final String MSG_COUPON_CROSS_SHOP = "同一张优惠券不能同时用于多个店铺订单，请重新选择";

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
    private final CouponScopeSupport scopeSupport;
    private final CheckoutLineResolver checkoutLineResolver;
    private final ShopMapper shopMapper;
    private final StringRedisTemplate stringRedisTemplate;

    public CouponService(CouponMapper couponMapper, UserCouponMapper userCouponMapper,
                         CouponScopeSupport scopeSupport, CheckoutLineResolver checkoutLineResolver,
                         ShopMapper shopMapper, StringRedisTemplate stringRedisTemplate) {
        this.couponMapper = couponMapper;
        this.userCouponMapper = userCouponMapper;
        this.scopeSupport = scopeSupport;
        this.checkoutLineResolver = checkoutLineResolver;
        this.shopMapper = shopMapper;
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
        Map<Long, String> scopeNames = scopeSupport.resolveScopeNames(coupons);
        Set<Long> claimedCouponIds = userId == null
                ? Set.of()
                : userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                                .eq(UserCoupon::getUserId, userId)
                                .eq(UserCoupon::getClaimToken, CLAIM_TOKEN)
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
                        scopeSupport.scopeTypeOf(coupon).name(),
                        scopeSupport.scopeIdOf(coupon),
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
                .eq(UserCoupon::getCouponId, couponId)
                .eq(UserCoupon::getClaimToken, CLAIM_TOKEN));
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
            userCoupon.setClaimToken(CLAIM_TOKEN);
            userCoupon.setStatus(USER_UNUSED);
            userCoupon.setClaimedAt(now);
            userCoupon.setCreatedAt(now);
            userCoupon.setUpdatedAt(now);
            userCouponMapper.insert(userCoupon);
            String scopeName = scopeSupport.resolveScopeNames(List.of(coupon)).getOrDefault(couponId, "全场通用");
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
        Map<Long, String> scopeNames = scopeSupport.resolveScopeNames(coupons);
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
        for (CheckoutLineResolver.ResolvedLine line : resolved.lines()) {
            Product product = line.product();
            contexts.add(new OrderItemContext(
                    product.getId(), product.getCategoryId(), product.getShopId(), line.subtotal()));
        }
        Map<Long, List<OrderItemContext>> itemsByShop = groupByShop(contexts);
        Map<Long, String> shopNames = resolveShopNames(itemsByShop.keySet());
        List<ShopCouponSelection> shopSelections = request.shopCoupons() == null ? List.of()
                : request.shopCoupons().stream()
                        .map(selection -> new ShopCouponSelection(selection.shopId(),
                                selection.userCouponIds()))
                        .toList();
        Map<Long, List<Long>> selectedByShop = resolveSelections(
                shopSelections, request.selectedUserCouponIds(), itemsByShop.keySet());
        validateCrossShopCouponIds(selectedByShop);
        List<CouponCandidate> candidates = loadCandidates(userId);

        List<CheckoutShopCouponGroupView> groups = new ArrayList<>();
        List<CheckoutCouponView> allCoupons = new ArrayList<>();
        List<CheckoutCouponApplyView> allApplied = new ArrayList<>();
        List<Long> allSelected = new ArrayList<>();
        BigDecimal totalOriginal = ZERO_AMOUNT;
        BigDecimal totalDiscount = ZERO_AMOUNT;
        for (Map.Entry<Long, List<OrderItemContext>> entry : itemsByShop.entrySet()) {
            Long shopId = entry.getKey();
            String shopName = shopNames.getOrDefault(shopId, "");
            List<OrderItemContext> shopItems = entry.getValue();
            BigDecimal shopOriginal = sumAmounts(shopItems);
            List<EvaluatedCoupon> evaluated = evaluateCandidates(candidates, shopItems, seckillOrder);
            Map<Long, EvaluatedCoupon> byUserCoupon = evaluated.stream()
                    .collect(Collectors.toMap(e -> e.userCoupon().getId(), Function.identity(),
                            (left, right) -> left));
            List<Long> selectedIds = selectedByShop.getOrDefault(shopId, List.of());
            StackPlan plan = buildPlan(selectedIds, byUserCoupon, shopOriginal);
            List<CheckoutCouponApplyView> applied = plan.coupons().stream()
                    .map(c -> new CheckoutCouponApplyView(c.userCouponId(), c.couponId(), c.couponName(),
                            c.discountAmount(), shopId, shopName))
                    .toList();
            BigDecimal shopDiscount = plan.totalDiscount();
            BigDecimal shopPayable = shopOriginal.subtract(shopDiscount).max(ZERO_AMOUNT)
                    .setScale(2, RoundingMode.HALF_UP);
            List<CheckoutCouponView> groupCoupons = evaluated.stream()
                    .filter(e -> displayInShop(e.coupon(), shopId))
                    .map(EvaluatedCoupon::view)
                    .sorted(couponViewComparator())
                    .toList();
            List<Long> appliedIds = applied.stream().map(CheckoutCouponApplyView::userCouponId).toList();
            groups.add(new CheckoutShopCouponGroupView(shopId, shopName, shopOriginal, shopDiscount,
                    shopPayable, groupCoupons, applied, appliedIds));
            allCoupons.addAll(groupCoupons);
            allApplied.addAll(applied);
            allSelected.addAll(appliedIds);
            totalOriginal = totalOriginal.add(shopOriginal);
            totalDiscount = totalDiscount.add(shopDiscount);
        }
        totalOriginal = totalOriginal.setScale(2, RoundingMode.HALF_UP);
        totalDiscount = totalDiscount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal payable = totalOriginal.subtract(totalDiscount).max(ZERO_AMOUNT)
                .setScale(2, RoundingMode.HALF_UP);
        return new CheckoutCouponPreviewView(allCoupons, allApplied, allSelected,
                totalOriginal, totalDiscount, payable, MAX_STACKABLE_COUPONS, groups);
    }

    private List<EvaluatedCoupon> evaluateCheckoutCoupons(Long userId, List<OrderItemContext> items,
                                                          boolean seckillOrder) {
        return evaluateCandidates(loadCandidates(userId), items, seckillOrder);
    }

    private List<CouponCandidate> loadCandidates(Long userId) {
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
        if (coupons.isEmpty()) {
            return List.of();
        }
        Map<Long, Coupon> couponMap = coupons.stream()
                .collect(Collectors.toMap(Coupon::getId, Function.identity()));
        Map<Long, String> scopeNames = scopeSupport.resolveScopeNames(coupons);
        List<CouponCandidate> result = new ArrayList<>();
        for (UserCoupon userCoupon : userCoupons) {
            Coupon coupon = couponMap.get(userCoupon.getCouponId());
            if (coupon == null || now.isBefore(coupon.getValidStart()) || now.isAfter(coupon.getValidEnd())) {
                continue;
            }
            result.add(new CouponCandidate(userCoupon, coupon,
                    scopeNames.getOrDefault(coupon.getId(), "全场通用")));
        }
        return result;
    }

    private List<EvaluatedCoupon> evaluateCandidates(List<CouponCandidate> candidates,
                                                     List<OrderItemContext> items,
                                                     boolean seckillOrder) {
        List<EvaluatedCoupon> result = new ArrayList<>();
        for (CouponCandidate candidate : candidates) {
            UserCoupon userCoupon = candidate.userCoupon();
            Coupon coupon = candidate.coupon();
            CouponEvaluation evaluation = evaluateCoupon(coupon, items, seckillOrder);
            CheckoutCouponView view = new CheckoutCouponView(
                    userCoupon.getId(),
                    coupon.getId(),
                    coupon.getName(),
                    coupon.getThresholdAmount(),
                    coupon.getDiscountAmount(),
                    coupon.getValidEnd(),
                    evaluation.usable(),
                    Boolean.TRUE.equals(coupon.getStackable()),
                    scopeSupport.scopeTypeOf(coupon).name(),
                    scopeSupport.scopeIdOf(coupon),
                    candidate.scopeName(),
                    Boolean.TRUE.equals(coupon.getExcludeSeckill()),
                    evaluation.eligibleAmount(),
                    evaluation.estimatedDiscount(),
                    evaluation.unusableReason());
            result.add(new EvaluatedCoupon(userCoupon, coupon, evaluation.eligibleAmount(),
                    evaluation.estimatedDiscount(), evaluation.usable(), evaluation.unusableReason(), view));
        }
        return result;
    }

    private Map<Long, List<OrderItemContext>> groupByShop(List<OrderItemContext> items) {
        Map<Long, List<OrderItemContext>> grouped = new LinkedHashMap<>();
        for (OrderItemContext item : items) {
            grouped.computeIfAbsent(item.shopId(), key -> new ArrayList<>()).add(item);
        }
        return grouped;
    }

    private Map<Long, String> resolveShopNames(Set<Long> shopIds) {
        if (shopIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (Shop shop : shopMapper.selectByIds(shopIds)) {
            names.put(shop.getId(), shop.getName());
        }
        return names;
    }

    private static BigDecimal sumAmounts(List<OrderItemContext> items) {
        return items.stream()
                .map(OrderItemContext::amount)
                .reduce(ZERO_AMOUNT, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private boolean displayInShop(Coupon coupon, Long shopId) {
        return scopeSupport.scopeTypeOf(coupon) != CouponScopeType.SHOP
                || (coupon.getScopeId() != null && coupon.getScopeId().equals(shopId));
    }

    private static Comparator<CheckoutCouponView> couponViewComparator() {
        return Comparator
                .comparing(CheckoutCouponView::usable).reversed()
                .thenComparing(CheckoutCouponView::estimatedDiscount, Comparator.reverseOrder())
                .thenComparing(CheckoutCouponView::userCouponId, Comparator.reverseOrder());
    }

    private Map<Long, List<Long>> resolveSelections(List<ShopCouponSelection> shopSelections,
                                                    List<Long> legacySelectedIds,
                                                    Set<Long> orderShopIds) {
        List<Long> legacyIds = normalizeIds(legacySelectedIds);
        boolean hasShopSelections = shopSelections != null && !shopSelections.isEmpty();
        if (hasShopSelections && !legacyIds.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_MIXED_COUPON_MODE);
        }
        Map<Long, List<Long>> result = new LinkedHashMap<>();
        if (hasShopSelections) {
            Set<Long> seenShops = new HashSet<>();
            for (ShopCouponSelection selection : shopSelections) {
                if (selection == null || selection.shopId() == null) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择优惠券所属店铺");
                }
                if (!orderShopIds.contains(selection.shopId())) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_UNKNOWN_SHOP_SELECTION);
                }
                if (!seenShops.add(selection.shopId())) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_DUPLICATE_SHOP_SELECTION);
                }
                List<Long> ids = normalizeIds(selection.userCouponIds());
                if (ids.size() > MAX_STACKABLE_COUPONS) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_STACK_LIMIT);
                }
                if (!ids.isEmpty()) {
                    result.put(selection.shopId(), ids);
                }
            }
            return result;
        }
        if (!legacyIds.isEmpty()) {
            if (legacyIds.size() > MAX_STACKABLE_COUPONS) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_STACK_LIMIT);
            }
            if (orderShopIds.size() != 1) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_MULTI_SHOP_LEGACY);
            }
            result.put(orderShopIds.iterator().next(), legacyIds);
        }
        return result;
    }

    private static void validateCrossShopCouponIds(Map<Long, List<Long>> selectedByShop) {
        Set<Long> seen = new HashSet<>();
        for (List<Long> ids : selectedByShop.values()) {
            for (Long id : ids) {
                if (!seen.add(id)) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_COUPON_CROSS_SHOP);
                }
            }
        }
    }

    private CouponEvaluation evaluateCoupon(Coupon coupon, List<OrderItemContext> items, boolean seckillOrder) {
        CouponScopeType scope = scopeSupport.scopeTypeOf(coupon);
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
    public ReservedOrderCoupons reserveForOrder(Long userId, List<ShopCouponSelection> shopSelections,
                                                List<OrderItemContext> items, boolean seckillOrder,
                                                String orderNo) {
        Map<Long, List<OrderItemContext>> itemsByShop = groupByShop(items);
        Map<Long, List<Long>> selectedByShop = resolveSelections(shopSelections, List.of(), itemsByShop.keySet());
        validateCrossShopCouponIds(selectedByShop);
        List<Long> allIds = selectedByShop.values().stream().flatMap(List::stream).toList();
        if (allIds.isEmpty()) {
            return null;
        }

        List<UserCoupon> userCoupons = userCouponMapper.selectByIds(allIds);
        Map<Long, UserCoupon> userCouponMap = userCoupons.stream()
                .collect(Collectors.toMap(UserCoupon::getId, Function.identity()));
        Map<Long, Coupon> couponMap = couponMapper.selectByIds(userCoupons.stream()
                        .map(UserCoupon::getCouponId).distinct().toList()).stream()
                .collect(Collectors.toMap(Coupon::getId, Function.identity()));
        for (Long id : allIds) {
            UserCoupon userCoupon = userCouponMap.get(id);
            if (userCoupon == null || !userCoupon.getUserId().equals(userId)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "优惠券不存在，请重新选择");
            }
            if (couponMap.get(userCoupon.getCouponId()) == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "优惠券不存在，请重新选择");
            }
        }

        LocalDateTime now = LocalDateTime.now();
        List<ReservedShopCoupons> shopPlans = new ArrayList<>();
        List<ReservedCoupon> allReserved = new ArrayList<>();
        BigDecimal totalDiscount = ZERO_AMOUNT;
        for (Map.Entry<Long, List<Long>> entry : selectedByShop.entrySet()) {
            Long shopId = entry.getKey();
            List<Long> ids = entry.getValue();
            List<OrderItemContext> shopItems = itemsByShop.getOrDefault(shopId, List.of());
            if (ids.size() > 1) {
                for (Long id : ids) {
                    Coupon coupon = couponMap.get(userCouponMap.get(id).getCouponId());
                    if (!Boolean.TRUE.equals(coupon.getStackable())) {
                        throw new BusinessException(ErrorCode.BAD_REQUEST, MSG_STACK_NOT_ALLOWED);
                    }
                }
            }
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
                CouponEvaluation evaluation = evaluateCoupon(coupon, shopItems, seckillOrder);
                if (!evaluation.usable()) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                            reserveMessage(evaluation.unusableReason()));
                }
                evaluations.put(id, new EvaluatedCoupon(userCoupon, coupon, evaluation.eligibleAmount(),
                        evaluation.estimatedDiscount(), true, "", null));
            }
            StackPlan plan = buildPlan(ids, evaluations, sumAmounts(shopItems));
            if (!plan.coupons().isEmpty()) {
                shopPlans.add(new ReservedShopCoupons(shopId, plan.coupons(), plan.totalDiscount()));
                allReserved.addAll(plan.coupons());
                totalDiscount = totalDiscount.add(plan.totalDiscount());
            }
        }
        if (allReserved.isEmpty()) {
            return null;
        }

        for (ReservedCoupon reserved : allReserved) {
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
        return new ReservedOrderCoupons(shopPlans, totalDiscount.setScale(2, RoundingMode.HALF_UP));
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

    private UserCouponView toUserCouponView(UserCoupon userCoupon, Coupon coupon, LocalDateTime now,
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
                scopeSupport.scopeTypeOf(coupon).name(),
                scopeSupport.scopeIdOf(coupon),
                scopeName,
                Boolean.TRUE.equals(coupon.getStackable()),
                Boolean.TRUE.equals(coupon.getExcludeSeckill()));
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

    public record ShopCouponSelection(Long shopId, List<Long> userCouponIds) {
    }

    public record ReservedCoupon(Long userCouponId, Long couponId, String couponName, BigDecimal discountAmount) {
    }

    public record ReservedShopCoupons(Long shopId, List<ReservedCoupon> coupons, BigDecimal totalDiscount) {
        public String namesText() {
            return coupons.stream().map(ReservedCoupon::couponName)
                    .collect(Collectors.joining("、"));
        }
    }

    public record ReservedOrderCoupons(List<ReservedShopCoupons> shops, BigDecimal totalDiscount) {
        public String namesText() {
            return shops.stream()
                    .map(ReservedShopCoupons::namesText)
                    .filter(text -> !text.isBlank())
                    .collect(Collectors.joining("、"));
        }

        public Long primaryUserCouponId() {
            return coupons().stream().map(ReservedCoupon::userCouponId).findFirst().orElse(null);
        }

        public List<ReservedCoupon> coupons() {
            return shops.stream().flatMap(shop -> shop.coupons().stream()).toList();
        }
    }

    private record CouponCandidate(UserCoupon userCoupon, Coupon coupon, String scopeName) {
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

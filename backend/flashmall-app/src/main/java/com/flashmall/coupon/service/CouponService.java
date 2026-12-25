package com.flashmall.coupon.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.dto.CouponSaveRequest;
import com.flashmall.coupon.entity.Coupon;
import com.flashmall.coupon.entity.UserCoupon;
import com.flashmall.coupon.mapper.CouponMapper;
import com.flashmall.coupon.mapper.UserCouponMapper;
import com.flashmall.coupon.vo.AdminCouponView;
import com.flashmall.coupon.vo.CheckoutCouponView;
import com.flashmall.coupon.vo.CouponView;
import com.flashmall.coupon.vo.UserCouponView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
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

    private static final Logger log = LoggerFactory.getLogger(CouponService.class);
    private static final String STOCK_KEY_PREFIX = "flashmall:coupon:stock:";
    private static final String CLAIMED_KEY_PREFIX = "flashmall:coupon:claimed:";
    private static final int REDIS_UNAVAILABLE = Integer.MIN_VALUE;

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
    private final StringRedisTemplate stringRedisTemplate;

    public CouponService(CouponMapper couponMapper, UserCouponMapper userCouponMapper,
                         StringRedisTemplate stringRedisTemplate) {
        this.couponMapper = couponMapper;
        this.userCouponMapper = userCouponMapper;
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
                        claimStateOf(coupon, claimedCouponIds.contains(coupon.getId()), now)))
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
        boolean redisReserved = false;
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
            return toUserCouponView(userCoupon, coupon, now);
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
        Map<Long, Coupon> coupons = couponMapper.selectByIds(userCoupons.stream()
                        .map(UserCoupon::getCouponId)
                        .distinct()
                        .toList())
                .stream()
                .collect(Collectors.toMap(Coupon::getId, Function.identity()));
        List<UserCouponView> views = new ArrayList<>();
        for (UserCoupon userCoupon : userCoupons) {
            Coupon coupon = coupons.get(userCoupon.getCouponId());
            if (coupon == null) {
                continue;
            }
            views.add(toUserCouponView(userCoupon, coupon, now));
        }
        return views;
    }

    @Transactional(readOnly = true)
    public List<CheckoutCouponView> checkoutCoupons(Long userId, BigDecimal amount) {
        BigDecimal safeAmount = amount == null ? BigDecimal.ZERO : amount;
        LocalDateTime now = LocalDateTime.now();
        List<UserCoupon> userCoupons = userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .eq(UserCoupon::getStatus, USER_UNUSED));
        if (userCoupons.isEmpty()) {
            return List.of();
        }
        Map<Long, Coupon> coupons = couponMapper.selectByIds(userCoupons.stream()
                        .map(UserCoupon::getCouponId)
                        .distinct()
                        .toList())
                .stream()
                .collect(Collectors.toMap(Coupon::getId, Function.identity()));
        List<CheckoutCouponView> views = new ArrayList<>();
        for (UserCoupon userCoupon : userCoupons) {
            Coupon coupon = coupons.get(userCoupon.getCouponId());
            if (coupon == null || now.isBefore(coupon.getValidStart()) || now.isAfter(coupon.getValidEnd())) {
                continue;
            }
            boolean usable = safeAmount.compareTo(coupon.getThresholdAmount()) >= 0;
            views.add(new CheckoutCouponView(
                    userCoupon.getId(),
                    coupon.getId(),
                    coupon.getName(),
                    coupon.getThresholdAmount(),
                    coupon.getDiscountAmount(),
                    coupon.getValidEnd(),
                    usable));
        }
        views.sort(Comparator
                .comparing(CheckoutCouponView::usable).reversed()
                .thenComparing(CheckoutCouponView::discountAmount, Comparator.reverseOrder())
                .thenComparing(CheckoutCouponView::userCouponId, Comparator.reverseOrder()));
        return views;
    }

    @Transactional
    public ReservedCoupon reserveForOrder(Long userId, Long userCouponId, BigDecimal originalAmount,
                                          String orderNo) {
        UserCoupon userCoupon = userCouponMapper.selectById(userCouponId);
        if (userCoupon == null || !userCoupon.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "优惠券不存在，请重新选择");
        }
        if (!USER_UNUSED.equals(userCoupon.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券已被使用或暂不可用，请重新选择");
        }
        Coupon coupon = couponMapper.selectById(userCoupon.getCouponId());
        if (coupon == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "优惠券不存在，请重新选择");
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(coupon.getValidStart())) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券尚未生效，请稍后再使用");
        }
        if (now.isAfter(coupon.getValidEnd())) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券已过期，请重新选择");
        }
        if (originalAmount.compareTo(coupon.getThresholdAmount()) < 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "订单金额还未达到使用门槛，请重新选择优惠券");
        }
        int locked = userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getId, userCouponId)
                .eq(UserCoupon::getUserId, userId)
                .eq(UserCoupon::getStatus, USER_UNUSED)
                .set(UserCoupon::getStatus, USER_LOCKED)
                .set(UserCoupon::getLockedOrderNo, orderNo)
                .set(UserCoupon::getUpdatedAt, now));
        if (locked == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券已被使用或暂不可用，请重新选择");
        }
        BigDecimal discount = coupon.getDiscountAmount().min(originalAmount).setScale(2, RoundingMode.HALF_UP);
        return new ReservedCoupon(userCouponId, coupon.getName(), discount);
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

    public void markUsed(Long userCouponId, Long orderId, LocalDateTime now) {
        if (userCouponId == null) {
            return;
        }
        int updated = userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getId, userCouponId)
                .eq(UserCoupon::getStatus, USER_LOCKED)
                .set(UserCoupon::getStatus, USER_USED)
                .set(UserCoupon::getOrderId, orderId)
                .set(UserCoupon::getUsedAt, now)
                .set(UserCoupon::getUpdatedAt, now));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "优惠券状态异常，请稍后重试");
        }
    }

    public void releaseOnCancel(Long userCouponId, Long orderId, LocalDateTime now) {
        if (userCouponId == null) {
            return;
        }
        userCouponMapper.update(null, Wrappers.<UserCoupon>lambdaUpdate()
                .eq(UserCoupon::getId, userCouponId)
                .eq(UserCoupon::getStatus, USER_LOCKED)
                .eq(UserCoupon::getOrderId, orderId)
                .set(UserCoupon::getStatus, USER_UNUSED)
                .set(UserCoupon::getOrderId, null)
                .set(UserCoupon::getLockedOrderNo, null)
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
        List<AdminCouponView> views = result.getRecords().stream()
                .map(coupon -> AdminCouponView.from(coupon, usedCounts.getOrDefault(coupon.getId(), 0L)))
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
        return AdminCouponView.from(coupon, 0L);
    }

    @Transactional
    public AdminCouponView adminUpdate(Long id, CouponSaveRequest request) {
        validateCouponRequest(request);
        Coupon coupon = requireCoupon(id);
        if (request.totalQuantity() < coupon.getClaimedCount()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "发行数量不能小于已领取数量，请调整");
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
        return AdminCouponView.from(coupon, used == null ? 0L : used);
    }

    private Coupon requireCoupon(Long id) {
        Coupon coupon = couponMapper.selectById(id);
        if (coupon == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "优惠券不存在，请刷新后重试");
        }
        return coupon;
    }

    private static void validateCouponRequest(CouponSaveRequest request) {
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
    }

    private static void applyRequest(Coupon coupon, CouponSaveRequest request) {
        coupon.setName(request.name().trim());
        coupon.setThresholdAmount(request.thresholdAmount().setScale(2, RoundingMode.HALF_UP));
        coupon.setDiscountAmount(request.discountAmount().setScale(2, RoundingMode.HALF_UP));
        coupon.setTotalQuantity(request.totalQuantity());
        coupon.setClaimStart(request.claimStart());
        coupon.setClaimEnd(request.claimEnd());
        coupon.setValidStart(request.validStart());
        coupon.setValidEnd(request.validEnd());
        coupon.setDescription(request.description() == null ? "" : request.description().trim());
    }

    private static UserCouponView toUserCouponView(UserCoupon userCoupon, Coupon coupon, LocalDateTime now) {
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
                userCoupon.getUsedAt());
    }

    public record ReservedCoupon(Long userCouponId, String couponName, BigDecimal discountAmount) {
    }
}

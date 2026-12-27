package com.flashmall.coupon.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.dto.CouponSaveRequest;
import com.flashmall.coupon.entity.Coupon;
import com.flashmall.coupon.entity.UserCoupon;
import com.flashmall.coupon.enums.CouponScopeType;
import com.flashmall.coupon.mapper.CouponMapper;
import com.flashmall.coupon.mapper.UserCouponMapper;
import com.flashmall.coupon.vo.AdminCouponView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin-facing coupon management (paging, create, update, status toggles).
 */
@Service
public class CouponAdminService {

    private static final Logger log = LoggerFactory.getLogger(CouponAdminService.class);

    private final CouponMapper couponMapper;
    private final UserCouponMapper userCouponMapper;
    private final CouponScopeSupport scopeSupport;
    private final StringRedisTemplate stringRedisTemplate;

    public CouponAdminService(CouponMapper couponMapper, UserCouponMapper userCouponMapper,
                              CouponScopeSupport scopeSupport, StringRedisTemplate stringRedisTemplate) {
        this.couponMapper = couponMapper;
        this.userCouponMapper = userCouponMapper;
        this.scopeSupport = scopeSupport;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Transactional(readOnly = true)
    public PageResult<AdminCouponView> adminPage(long page, long size, String status, String keyword,
                                                 String scopeType, Boolean stackable) {
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase();
        if (!normalizedStatus.isEmpty()
                && !CouponService.STATUS_ENABLED.equals(normalizedStatus)
                && !CouponService.STATUS_DISABLED.equals(normalizedStatus)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的优惠券状态，请刷新后重试");
        }
        String normalizedScope = "";
        if (scopeType != null && !scopeType.isBlank()) {
            normalizedScope = scopeSupport.parseScope(scopeType).name();
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Page<Coupon> result = couponMapper.selectPage(new Page<>(page, size), Wrappers.<Coupon>lambdaQuery()
                .eq(!normalizedStatus.isEmpty(), Coupon::getStatus, normalizedStatus)
                .eq(!normalizedScope.isEmpty(), Coupon::getScopeType, normalizedScope)
                .eq(stackable != null, Coupon::getStackable, stackable)
                .like(!normalizedKeyword.isEmpty(), Coupon::getName, normalizedKeyword)
                .orderByDesc(Coupon::getId));
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        List<Long> couponIds = result.getRecords().stream().map(Coupon::getId).toList();
        Map<Long, Long> usedCounts = userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                        .in(UserCoupon::getCouponId, couponIds)
                        .eq(UserCoupon::getStatus, CouponService.USER_USED))
                .stream()
                .collect(Collectors.groupingBy(UserCoupon::getCouponId, Collectors.counting()));
        Map<Long, String> scopeNames = scopeSupport.resolveScopeNames(result.getRecords());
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
        coupon.setStatus(CouponService.STATUS_ENABLED);
        coupon.setCreatedAt(now);
        coupon.setUpdatedAt(now);
        couponMapper.insert(coupon);
        String scopeName = scopeSupport.resolveScopeNames(List.of(coupon))
                .getOrDefault(coupon.getId(), "全场通用");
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
            scopeSupport.validateLockedRuleFields(coupon, request);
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
        if (!CouponService.STATUS_ENABLED.equals(normalized)
                && !CouponService.STATUS_DISABLED.equals(normalized)) {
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
                .eq(UserCoupon::getStatus, CouponService.USER_USED));
        String scopeName = scopeSupport.resolveScopeNames(List.of(coupon))
                .getOrDefault(coupon.getId(), "全场通用");
        return AdminCouponView.from(coupon, used == null ? 0L : used, scopeName);
    }

    private Coupon requireCoupon(Long id) {
        Coupon coupon = couponMapper.selectById(id);
        if (coupon == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "优惠券不存在，请刷新后重试");
        }
        return coupon;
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
        scopeSupport.validateRequestScope(request);
    }

    private void applyRequest(Coupon coupon, CouponSaveRequest request) {
        CouponScopeType scope = scopeSupport.parseScope(request.scopeType());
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

    private void resetStockCache(Long couponId) {
        try {
            stringRedisTemplate.delete(CouponService.STOCK_KEY_PREFIX + couponId);
        } catch (RuntimeException ex) {
            log.warn("Failed to reset coupon stock cache for couponId={}: {}", couponId, ex.getMessage());
        }
    }
}

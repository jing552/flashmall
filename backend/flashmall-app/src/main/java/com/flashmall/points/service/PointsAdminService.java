package com.flashmall.points.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.entity.Coupon;
import com.flashmall.coupon.mapper.CouponMapper;
import com.flashmall.points.dto.PointsAdminAdjustRequest;
import com.flashmall.points.dto.PointsRewardSaveRequest;
import com.flashmall.points.entity.PointsRedemption;
import com.flashmall.points.entity.PointsReward;
import com.flashmall.points.mapper.PointsRedemptionMapper;
import com.flashmall.points.mapper.PointsRewardMapper;
import com.flashmall.points.vo.AdminPointsRedemptionView;
import com.flashmall.points.vo.AdminPointsRewardView;
import com.flashmall.points.vo.PointsAdjustView;
import com.flashmall.points.vo.PointsOverviewView;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointsAdminService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String STATUS_ENABLED = PointsMallService.STATUS_ENABLED;
    private static final String STATUS_DISABLED = PointsMallService.STATUS_DISABLED;

    private final PointsRewardMapper rewardMapper;
    private final PointsRedemptionMapper redemptionMapper;
    private final CouponMapper couponMapper;
    private final ProductMapper productMapper;
    private final UserMapper userMapper;
    private final PointsService pointsService;

    public PointsAdminService(PointsRewardMapper rewardMapper, PointsRedemptionMapper redemptionMapper,
                              CouponMapper couponMapper, ProductMapper productMapper,
                              UserMapper userMapper, PointsService pointsService) {
        this.rewardMapper = rewardMapper;
        this.redemptionMapper = redemptionMapper;
        this.couponMapper = couponMapper;
        this.productMapper = productMapper;
        this.userMapper = userMapper;
        this.pointsService = pointsService;
    }

    @Transactional(readOnly = true)
    public PageResult<AdminPointsRewardView> rewardPage(long page, long size, String status,
                                                        String rewardType, String keyword) {
        String normalizedStatus = normalizeStatus(status);
        String normalizedType = normalizeTypeFilter(rewardType);
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Page<PointsReward> result = rewardMapper.selectPage(new Page<>(page, size),
                Wrappers.<PointsReward>lambdaQuery()
                        .eq(!normalizedStatus.isEmpty(), PointsReward::getStatus, normalizedStatus)
                        .eq(!normalizedType.isEmpty(), PointsReward::getRewardType, normalizedType)
                        .like(!normalizedKeyword.isEmpty(), PointsReward::getName, normalizedKeyword)
                        .orderByDesc(PointsReward::getId));
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        return new PageResult<>(toRewardViews(result.getRecords()), result.getTotal(), page, size);
    }

    @Transactional
    public AdminPointsRewardView createReward(PointsRewardSaveRequest request) {
        RewardTarget target = resolveTarget(request.rewardType(), request.couponId(), request.productId());
        LocalDateTime now = LocalDateTime.now(ZONE);
        PointsReward reward = new PointsReward();
        applyReward(reward, request, target);
        reward.setExchangedCount(0);
        reward.setStatus(STATUS_ENABLED);
        reward.setCreatedAt(now);
        reward.setUpdatedAt(now);
        rewardMapper.insert(reward);
        return toRewardView(reward, target.coupon(), target.product());
    }

    @Transactional
    public AdminPointsRewardView updateReward(Long id, PointsRewardSaveRequest request) {
        PointsReward reward = requireReward(id);
        RewardTarget target = resolveTarget(request.rewardType(), request.couponId(), request.productId());
        if (value(reward.getExchangedCount()) > 0
                && (!Objects.equals(reward.getRewardType(), target.type())
                || !Objects.equals(reward.getCouponId(), target.coupon() == null ? null : target.coupon().getId())
                || !Objects.equals(reward.getProductId(), target.product() == null ? null : target.product().getId()))) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "奖励已被兑换，兑换目标不可修改，请新建奖励");
        }
        applyReward(reward, request, target);
        reward.setUpdatedAt(LocalDateTime.now(ZONE));
        rewardMapper.updateById(reward);
        return toRewardView(reward, target.coupon(), target.product());
    }

    @Transactional
    public AdminPointsRewardView updateRewardStatus(Long id, String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!STATUS_ENABLED.equals(normalized) && !STATUS_DISABLED.equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的奖励状态，请刷新后重试");
        }
        PointsReward reward = requireReward(id);
        reward.setStatus(normalized);
        reward.setUpdatedAt(LocalDateTime.now(ZONE));
        rewardMapper.updateById(reward);
        return toRewardViews(List.of(reward)).get(0);
    }

    @Transactional(readOnly = true)
    public PageResult<AdminPointsRedemptionView> redemptionPage(long page, long size, String status,
                                                               String keyword) {
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase();
        if (!normalizedStatus.isEmpty()
                && !PointsMallService.REDEMPTION_COMPLETED.equals(normalizedStatus)
                && !PointsMallService.REDEMPTION_PENDING_SHIPMENT.equals(normalizedStatus)
                && !PointsMallService.REDEMPTION_SHIPPED.equals(normalizedStatus)
                && !PointsMallService.REDEMPTION_RECEIVED.equals(normalizedStatus)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的兑换记录状态，请刷新后重试");
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Page<PointsRedemption> result = redemptionMapper.selectPage(new Page<>(page, size),
                Wrappers.<PointsRedemption>lambdaQuery()
                        .eq(!normalizedStatus.isEmpty(), PointsRedemption::getStatus, normalizedStatus)
                        .and(!normalizedKeyword.isEmpty(), wrapper -> wrapper
                                .like(PointsRedemption::getRewardName, normalizedKeyword)
                                .or()
                                .like(PointsRedemption::getReceiverName, normalizedKeyword)
                                .or()
                                .like(PointsRedemption::getReceiverPhone, normalizedKeyword))
                        .orderByDesc(PointsRedemption::getCreatedAt)
                        .orderByDesc(PointsRedemption::getId));
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        Map<Long, String> usernames = userMapper.selectByIds(result.getRecords().stream()
                        .map(PointsRedemption::getUserId)
                        .distinct()
                        .toList())
                .stream()
                .collect(Collectors.toMap(User::getId, User::getUsername));
        List<AdminPointsRedemptionView> views = result.getRecords().stream()
                .map(item -> toAdminRedemptionView(item, usernames.getOrDefault(item.getUserId(), "")))
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional
    public AdminPointsRedemptionView shipRedemption(Long id) {
        PointsRedemption redemption = redemptionMapper.selectById(id);
        if (redemption == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "兑换记录不存在，请刷新后重试");
        }
        if (!PointsMallService.REDEMPTION_PENDING_SHIPMENT.equals(redemption.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该兑换记录当前不可发货，请刷新后重试");
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        int updated = redemptionMapper.update(null, Wrappers.<PointsRedemption>lambdaUpdate()
                .eq(PointsRedemption::getId, id)
                .eq(PointsRedemption::getStatus, PointsMallService.REDEMPTION_PENDING_SHIPMENT)
                .set(PointsRedemption::getStatus, PointsMallService.REDEMPTION_SHIPPED)
                .set(PointsRedemption::getShippedAt, now)
                .set(PointsRedemption::getUpdatedAt, now));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该兑换记录当前不可发货，请刷新后重试");
        }
        PointsRedemption latest = redemptionMapper.selectById(id);
        User user = userMapper.selectById(latest.getUserId());
        return toAdminRedemptionView(latest, user == null ? "" : user.getUsername());
    }

    @Transactional
    public PointsAdjustView adjustPoints(PointsAdminAdjustRequest request) {
        String username = request.username() == null ? "" : request.username().trim();
        User user = userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在，请检查账号");
        }
        if (request.points() == null || request.points() == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "调整积分不能为 0，请填写正数或负数");
        }
        PointsOverviewView overview = pointsService.adjustByAdmin(user.getId(), request.points(),
                request.reason());
        return new PointsAdjustView(user.getUsername(), request.points(), overview.balance(),
                overview.totalEarned(), overview.totalSpent());
    }

    private PointsReward requireReward(Long id) {
        PointsReward reward = rewardMapper.selectById(id);
        if (reward == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "奖励不存在，请刷新后重试");
        }
        return reward;
    }

    private RewardTarget resolveTarget(String rewardType, Long couponId, Long productId) {
        String type = rewardType == null ? "" : rewardType.trim().toUpperCase();
        if (PointsMallService.REWARD_COUPON.equals(type)) {
            if (couponId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择兑换的优惠券");
            }
            Coupon coupon = couponMapper.selectById(couponId);
            if (coupon == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "所选优惠券不存在，请重新选择");
            }
            return new RewardTarget(PointsMallService.REWARD_COUPON, coupon, null);
        }
        if (PointsMallService.REWARD_PRODUCT.equals(type)) {
            if (productId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择兑换的商品");
            }
            Product product = productMapper.selectById(productId);
            if (product == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "所选商品不存在，请重新选择");
            }
            return new RewardTarget(PointsMallService.REWARD_PRODUCT, null, product);
        }
        throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择正确的奖励类型（优惠券或商品）");
    }

    private void applyReward(PointsReward reward, PointsRewardSaveRequest request, RewardTarget target) {
        String description = request.description() == null ? "" : request.description().trim();
        if (description.isEmpty()) {
            if (target.coupon() != null && target.coupon().getDescription() != null) {
                description = target.coupon().getDescription().trim();
            } else if (target.product() != null && target.product().getDescription() != null) {
                description = target.product().getDescription().trim();
            }
            if (description.length() > 255) {
                description = description.substring(0, 255);
            }
        }
        reward.setName(request.name().trim());
        reward.setRewardType(target.type());
        reward.setCouponId(target.coupon() == null ? null : target.coupon().getId());
        reward.setProductId(target.product() == null ? null : target.product().getId());
        reward.setDescription(description);
        reward.setImageUrl(target.product() == null || target.product().getImageUrl() == null
                ? "" : target.product().getImageUrl());
        reward.setPointsCost(request.pointsCost());
        reward.setStock(request.stock());
        reward.setPerUserLimit(request.perUserLimit());
        reward.setLimitPeriod(normalizeLimitPeriod(request.limitPeriod()));
        reward.setSortOrder(request.sortOrder());
    }

    static String normalizeLimitPeriod(String limitPeriod) {
        if (limitPeriod == null || limitPeriod.isBlank()) {
            return PointsMallService.LIMIT_DAILY;
        }
        String normalized = limitPeriod.trim().toUpperCase();
        if (!PointsMallService.LIMIT_NONE.equals(normalized)
                && !PointsMallService.LIMIT_DAILY.equals(normalized)
                && !PointsMallService.LIMIT_WEEKLY.equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择正确的兑换频率（不限制、每日或每周）");
        }
        return normalized;
    }

    private List<AdminPointsRewardView> toRewardViews(List<PointsReward> rewards) {
        Map<Long, Coupon> coupons = loadByIds(rewards.stream()
                        .map(PointsReward::getCouponId).filter(Objects::nonNull).distinct().toList(),
                couponMapper::selectByIds, Coupon::getId);
        Map<Long, Product> products = loadByIds(rewards.stream()
                        .map(PointsReward::getProductId).filter(Objects::nonNull).distinct().toList(),
                productMapper::selectByIds, Product::getId);
        return rewards.stream()
                .map(reward -> toRewardView(reward,
                        reward.getCouponId() == null ? null : coupons.get(reward.getCouponId()),
                        reward.getProductId() == null ? null : products.get(reward.getProductId())))
                .toList();
    }

    private AdminPointsRewardView toRewardView(PointsReward reward, Coupon coupon, Product product) {
        String targetName = coupon != null ? coupon.getName()
                : product != null ? product.getName() : "";
        return new AdminPointsRewardView(
                reward.getId(),
                reward.getName(),
                reward.getRewardType(),
                reward.getCouponId(),
                reward.getProductId(),
                targetName,
                reward.getDescription() == null ? "" : reward.getDescription(),
                reward.getImageUrl() == null ? "" : reward.getImageUrl(),
                value(reward.getPointsCost()),
                value(reward.getStock()),
                value(reward.getExchangedCount()),
                value(reward.getPerUserLimit()),
                reward.getLimitPeriod() == null ? PointsMallService.LIMIT_DAILY : reward.getLimitPeriod(),
                value(reward.getSortOrder()),
                reward.getStatus(),
                reward.getCreatedAt(),
                reward.getUpdatedAt());
    }

    private static AdminPointsRedemptionView toAdminRedemptionView(PointsRedemption item, String username) {
        return new AdminPointsRedemptionView(
                item.getId(),
                item.getUserId(),
                username,
                item.getRewardId(),
                item.getRewardName(),
                item.getRewardType(),
                item.getProductId(),
                item.getCouponId(),
                item.getUserCouponId(),
                value(item.getPointsCost()),
                item.getStatus(),
                item.getReceiverName() == null ? "" : item.getReceiverName(),
                item.getReceiverPhone() == null ? "" : item.getReceiverPhone(),
                item.getReceiverAddress() == null ? "" : item.getReceiverAddress(),
                item.getShippedAt(),
                item.getCreatedAt());
    }

    private static <T> Map<Long, T> loadByIds(List<Long> ids,
                                              Function<List<Long>, List<T>> loader,
                                              Function<T, Long> idGetter) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return loader.apply(ids).stream().collect(Collectors.toMap(idGetter, Function.identity()));
    }

    private static String normalizeStatus(String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!normalized.isEmpty() && !STATUS_ENABLED.equals(normalized) && !STATUS_DISABLED.equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的奖励状态，请刷新后重试");
        }
        return normalized;
    }

    private static String normalizeTypeFilter(String rewardType) {
        String normalized = rewardType == null ? "" : rewardType.trim().toUpperCase();
        if (!normalized.isEmpty()
                && !PointsMallService.REWARD_COUPON.equals(normalized)
                && !PointsMallService.REWARD_PRODUCT.equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的奖励类型，请刷新后重试");
        }
        return normalized;
    }

    private static int value(Integer number) {
        return number == null ? 0 : number;
    }

    private record RewardTarget(String type, Coupon coupon, Product product) {
    }
}

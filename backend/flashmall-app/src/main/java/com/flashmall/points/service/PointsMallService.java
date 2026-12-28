package com.flashmall.points.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.entity.Coupon;
import com.flashmall.coupon.entity.UserCoupon;
import com.flashmall.coupon.mapper.CouponMapper;
import com.flashmall.coupon.mapper.UserCouponMapper;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.points.dto.PointsRedeemRequest;
import com.flashmall.points.entity.PointsAccount;
import com.flashmall.points.entity.PointsRedemption;
import com.flashmall.points.entity.PointsReward;
import com.flashmall.points.mapper.PointsRedemptionMapper;
import com.flashmall.points.mapper.PointsRewardMapper;
import com.flashmall.points.vo.PointsRedeemResult;
import com.flashmall.points.vo.PointsRedemptionView;
import com.flashmall.points.vo.PointsRewardView;
import com.flashmall.user.entity.UserAddress;
import com.flashmall.user.mapper.UserAddressMapper;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class PointsMallService {

    public static final String REWARD_COUPON = "COUPON";
    public static final String REWARD_PRODUCT = "PRODUCT";
    public static final String STATUS_ENABLED = "ENABLED";
    public static final String STATUS_DISABLED = "DISABLED";
    public static final String REDEMPTION_COMPLETED = "COMPLETED";
    public static final String REDEMPTION_PENDING_SHIPMENT = "PENDING_SHIPMENT";
    public static final String REDEMPTION_SHIPPED = "SHIPPED";
    public static final String REDEMPTION_RECEIVED = "RECEIVED";
    public static final String LIMIT_NONE = "NONE";
    public static final String LIMIT_DAILY = "DAILY";
    public static final String LIMIT_WEEKLY = "WEEKLY";

    private static final Logger log = LoggerFactory.getLogger(PointsMallService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+\\- ]{6,20}$");

    private final PointsRewardMapper rewardMapper;
    private final PointsRedemptionMapper redemptionMapper;
    private final PointsService pointsService;
    private final CouponMapper couponMapper;
    private final UserCouponMapper userCouponMapper;
    private final UserAddressMapper userAddressMapper;
    private final StringRedisTemplate stringRedisTemplate;

    public PointsMallService(PointsRewardMapper rewardMapper, PointsRedemptionMapper redemptionMapper,
                             PointsService pointsService, CouponMapper couponMapper,
                             UserCouponMapper userCouponMapper, UserAddressMapper userAddressMapper,
                             StringRedisTemplate stringRedisTemplate) {
        this.rewardMapper = rewardMapper;
        this.redemptionMapper = redemptionMapper;
        this.pointsService = pointsService;
        this.couponMapper = couponMapper;
        this.userCouponMapper = userCouponMapper;
        this.userAddressMapper = userAddressMapper;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Transactional(readOnly = true)
    public List<PointsRewardView> rewards(Long userId) {
        List<PointsReward> rewards = rewardMapper.selectList(Wrappers.<PointsReward>lambdaQuery()
                .eq(PointsReward::getStatus, STATUS_ENABLED)
                .orderByAsc(PointsReward::getSortOrder)
                .orderByAsc(PointsReward::getId));
        if (rewards.isEmpty()) {
            return List.of();
        }
        Map<Long, List<PointsRedemption>> byReward = redemptionMapper.selectList(
                        Wrappers.<PointsRedemption>lambdaQuery()
                                .eq(PointsRedemption::getUserId, userId)
                                .in(PointsRedemption::getRewardId, rewards.stream().map(PointsReward::getId).toList()))
                .stream()
                .collect(Collectors.groupingBy(PointsRedemption::getRewardId));
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDateTime dayStart = now.toLocalDate().atStartOfDay();
        LocalDateTime weekStart = now.toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay();
        return rewards.stream()
                .map(reward -> {
                    List<PointsRedemption> items = byReward.getOrDefault(reward.getId(), List.of());
                    String limitPeriod = reward.getLimitPeriod() == null
                            ? LIMIT_DAILY : reward.getLimitPeriod();
                    int periodRedeemed = 0;
                    if (!LIMIT_NONE.equals(limitPeriod)) {
                        LocalDateTime periodStart = LIMIT_WEEKLY.equals(limitPeriod) ? weekStart : dayStart;
                        periodRedeemed = (int) items.stream()
                                .filter(item -> item.getCreatedAt() != null
                                        && !item.getCreatedAt().isBefore(periodStart))
                                .count();
                    }
                    boolean limitReached = !LIMIT_NONE.equals(limitPeriod)
                            && periodRedeemed >= value(reward.getPerUserLimit());
                    return new PointsRewardView(
                            reward.getId(),
                            reward.getName(),
                            reward.getRewardType(),
                            reward.getDescription() == null ? "" : reward.getDescription(),
                            reward.getImageUrl() == null ? "" : reward.getImageUrl(),
                            value(reward.getPointsCost()),
                            value(reward.getPerUserLimit()),
                            limitPeriod,
                            items.size(),
                            periodRedeemed,
                            value(reward.getStock()) > 0,
                            limitReached);
                })
                .sorted(Comparator.comparing(PointsRewardView::limitReached))
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResult<PointsRedemptionView> myRedemptions(Long userId, long page, long size) {
        Page<PointsRedemption> result = redemptionMapper.selectPage(new Page<>(page, size),
                Wrappers.<PointsRedemption>lambdaQuery()
                        .eq(PointsRedemption::getUserId, userId)
                        .orderByDesc(PointsRedemption::getCreatedAt)
                        .orderByDesc(PointsRedemption::getId));
        List<PointsRedemptionView> records = result.getRecords().stream()
                .map(PointsMallService::toView)
                .toList();
        return new PageResult<>(records, result.getTotal(), page, size);
    }

    @Transactional
    public PointsRedeemResult redeem(Long userId, PointsRedeemRequest request) {
        PointsReward reward = rewardMapper.selectById(request.rewardId());
        if (reward == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "兑换奖励不存在，请刷新后重试");
        }
        if (!STATUS_ENABLED.equals(reward.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该奖励暂未开放兑换，请选择其他奖励");
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        PointsAccount account = pointsService.lockAccount(userId);

        String limitPeriod = reward.getLimitPeriod() == null ? LIMIT_DAILY : reward.getLimitPeriod();
        if (!LIMIT_NONE.equals(limitPeriod)) {
            LocalDateTime periodFrom = periodStart(limitPeriod, now);
            Long periodCount = redemptionMapper.selectCount(Wrappers.<PointsRedemption>lambdaQuery()
                    .eq(PointsRedemption::getUserId, userId)
                    .eq(PointsRedemption::getRewardId, reward.getId())
                    .ge(PointsRedemption::getCreatedAt, periodFrom));
            if (periodCount != null && periodCount >= value(reward.getPerUserLimit())) {
                throw new BusinessException(ErrorCode.CONFLICT, periodLimitMessage(limitPeriod));
            }
        }
        int cost = value(reward.getPointsCost());
        if (cost <= 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该奖励暂不可兑换，请选择其他奖励");
        }
        if (value(account.getBalance()) < cost) {
            throw new BusinessException(ErrorCode.CONFLICT, "积分不足，请先赚取更多积分");
        }

        String receiverName = "";
        String receiverPhone = "";
        String receiverAddress = "";
        Coupon coupon = null;
        if (REWARD_COUPON.equals(reward.getRewardType())) {
            if (reward.getCouponId() == null) {
                throw new BusinessException(ErrorCode.CONFLICT, "该奖励暂不可兑换，请选择其他奖励");
            }
            coupon = couponMapper.selectById(reward.getCouponId());
            if (coupon == null || !CouponService.STATUS_ENABLED.equals(coupon.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "兑换优惠券已下架，请选择其他奖励");
            }
            if (now.isAfter(coupon.getValidEnd())) {
                throw new BusinessException(ErrorCode.CONFLICT, "兑换优惠券已过期，请选择其他奖励");
            }
        } else if (REWARD_PRODUCT.equals(reward.getRewardType())) {
            if (reward.getProductId() == null) {
                throw new BusinessException(ErrorCode.CONFLICT, "该奖励暂不可兑换，请选择其他奖励");
            }
            if (request.addressId() != null) {
                UserAddress address = userAddressMapper.selectById(request.addressId());
                if (address == null || !userId.equals(address.getUserId())) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "收货地址不存在，请重新选择");
                }
                receiverName = address.getReceiverName();
                receiverPhone = address.getReceiverPhone();
                receiverAddress = address.getReceiverAddress();
            } else {
                receiverName = trim(request.receiverName());
                receiverPhone = trim(request.receiverPhone());
                receiverAddress = trim(request.receiverAddress());
                if (receiverName.isEmpty() || receiverPhone.isEmpty() || receiverAddress.isEmpty()) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写完整的收货信息");
                }
                if (receiverName.length() > 50 || receiverPhone.length() > 20
                        || receiverAddress.length() > 255) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "收货信息过长，请精简后再试");
                }
                if (!PHONE_PATTERN.matcher(receiverPhone).matches()) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                            "请填写正确的联系电话（6-20 位数字、+、- 或空格）");
                }
            }
        } else {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "奖励类型暂不支持，请刷新后重试");
        }

        if (rewardMapper.consumeStock(reward.getId()) == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该奖励已兑完，请选择其他奖励");
        }

        PointsRedemption redemption = new PointsRedemption();
        redemption.setUserId(userId);
        redemption.setRewardId(reward.getId());
        redemption.setRewardName(reward.getName());
        redemption.setRewardType(reward.getRewardType());
        redemption.setPointsCost(cost);
        redemption.setStatus(REWARD_COUPON.equals(reward.getRewardType())
                ? REDEMPTION_COMPLETED : REDEMPTION_PENDING_SHIPMENT);
        redemption.setCouponId(reward.getCouponId());
        redemption.setProductId(reward.getProductId());
        redemption.setReceiverName(receiverName);
        redemption.setReceiverPhone(receiverPhone);
        redemption.setReceiverAddress(receiverAddress);
        redemption.setCreatedAt(now);
        redemption.setUpdatedAt(now);
        redemptionMapper.insert(redemption);

        if (coupon != null) {
            if (couponMapper.incrementClaimed(coupon.getId()) == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, "该优惠券已被兑完，请选择其他奖励");
            }
            UserCoupon userCoupon = new UserCoupon();
            userCoupon.setUserId(userId);
            userCoupon.setCouponId(coupon.getId());
            userCoupon.setStatus(CouponService.USER_UNUSED);
            userCoupon.setClaimedAt(now);
            userCoupon.setCreatedAt(now);
            userCoupon.setUpdatedAt(now);
            userCouponMapper.insert(userCoupon);
            redemption.setUserCouponId(userCoupon.getId());
            redemption.setUpdatedAt(now);
            redemptionMapper.updateById(redemption);
            evictCouponStockAfterCommit(coupon.getId());
        }

        pointsService.applyChange(account, -cost, PointsService.BIZ_POINTS_EXCHANGE,
                String.valueOf(redemption.getId()), "积分兑换：" + reward.getName(), now);
        return new PointsRedeemResult(toView(redemption), pointsService.overview(userId));
    }

    @Transactional
    public PointsRedemptionView confirmReceipt(Long userId, Long id) {
        PointsRedemption redemption = redemptionMapper.selectById(id);
        if (redemption == null || !userId.equals(redemption.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "兑换记录不存在，请刷新后重试");
        }
        if (!REDEMPTION_SHIPPED.equals(redemption.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该兑换记录当前不可确认收货，请刷新后重试");
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        int updated = redemptionMapper.update(null, Wrappers.<PointsRedemption>lambdaUpdate()
                .eq(PointsRedemption::getId, id)
                .eq(PointsRedemption::getUserId, userId)
                .eq(PointsRedemption::getStatus, REDEMPTION_SHIPPED)
                .set(PointsRedemption::getStatus, REDEMPTION_RECEIVED)
                .set(PointsRedemption::getUpdatedAt, now));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该兑换记录当前不可确认收货，请刷新后重试");
        }
        return toView(redemptionMapper.selectById(id));
    }

    static PointsRedemptionView toView(PointsRedemption redemption) {
        return new PointsRedemptionView(
                redemption.getId(),
                redemption.getRewardId(),
                redemption.getRewardName(),
                redemption.getRewardType(),
                value(redemption.getPointsCost()),
                redemption.getStatus(),
                redemption.getReceiverName() == null ? "" : redemption.getReceiverName(),
                redemption.getReceiverPhone() == null ? "" : redemption.getReceiverPhone(),
                redemption.getReceiverAddress() == null ? "" : redemption.getReceiverAddress(),
                redemption.getShippedAt(),
                redemption.getCreatedAt());
    }

    private void evictCouponStockAfterCommit(Long couponId) {
        String key = CouponService.STOCK_KEY_PREFIX + couponId;
        Runnable evict = () -> {
            try {
                stringRedisTemplate.delete(key);
            } catch (RuntimeException ex) {
                log.warn("Failed to evict coupon stock cache for couponId={}: {}", couponId, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict.run();
                }
            });
        } else {
            evict.run();
        }
    }

    private static LocalDateTime periodStart(String limitPeriod, LocalDateTime now) {
        if (LIMIT_WEEKLY.equals(limitPeriod)) {
            return now.toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay();
        }
        return now.toLocalDate().atStartOfDay();
    }

    private static String periodLimitMessage(String limitPeriod) {
        if (LIMIT_WEEKLY.equals(limitPeriod)) {
            return "该奖励本周兑换次数已用完，请下周再来";
        }
        return "该奖励今日兑换次数已用完，请明天再来";
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static int value(Integer number) {
        return number == null ? 0 : number;
    }
}

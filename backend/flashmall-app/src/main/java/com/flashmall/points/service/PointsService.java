package com.flashmall.points.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.order.entity.Order;
import com.flashmall.points.entity.PointsAccount;
import com.flashmall.points.entity.PointsCheckin;
import com.flashmall.points.entity.PointsLedger;
import com.flashmall.points.mapper.PointsAccountMapper;
import com.flashmall.points.mapper.PointsCheckinMapper;
import com.flashmall.points.mapper.PointsLedgerMapper;
import com.flashmall.points.vo.PointsActionView;
import com.flashmall.points.vo.PointsCheckinOverviewView;
import com.flashmall.points.vo.PointsGameOverviewView;
import com.flashmall.points.vo.PointsGameSpinView;
import com.flashmall.points.vo.PointsLedgerView;
import com.flashmall.points.vo.PointsOverviewView;
import com.flashmall.points.vo.PointsRulesView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointsService {

    public static final String BIZ_ORDER_REWARD = "ORDER_REWARD";
    public static final String BIZ_CHECKIN = "CHECKIN";
    public static final String BIZ_GAME_SPIN = "GAME_SPIN";
    public static final String BIZ_POINTS_EXCHANGE = "POINTS_EXCHANGE";
    public static final String BIZ_ADMIN_ADJUST = "ADMIN_ADJUST";
    public static final String BIZ_ORDER_REFUND = "ORDER_REFUND";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final PointsAccountMapper accountMapper;
    private final PointsLedgerMapper ledgerMapper;
    private final PointsCheckinMapper checkinMapper;
    private final PointsRuleService ruleService;

    public PointsService(PointsAccountMapper accountMapper, PointsLedgerMapper ledgerMapper,
                         PointsCheckinMapper checkinMapper, PointsRuleService ruleService) {
        this.accountMapper = accountMapper;
        this.ledgerMapper = ledgerMapper;
        this.checkinMapper = checkinMapper;
        this.ruleService = ruleService;
    }

    @Transactional
    public int awardOrderPaid(Long userId, Order order) {
        if (userId == null || order == null || order.getTotalAmount() == null) {
            return 0;
        }
        PointsRulesView rules = ruleService.current();
        BigDecimal computed = order.getTotalAmount()
                .multiply(BigDecimal.valueOf(rules.orderPointsPerYuan()))
                .setScale(0, RoundingMode.FLOOR);
        if (computed.signum() <= 0) {
            return 0;
        }
        int points = computed.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0
                ? Integer.MAX_VALUE : computed.intValue();
        String bizId = String.valueOf(order.getId());
        PointsAccount account = lockAccount(userId);
        if (ledgerExists(userId, BIZ_ORDER_REWARD, bizId)) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        applyChange(account, points, BIZ_ORDER_REWARD, bizId,
                "购物返积分：订单 " + order.getOrderNo(), now);
        return points;
    }

    @Transactional(readOnly = true)
    public int orderRewardPoints(Long userId, Long orderId) {
        if (userId == null || orderId == null) {
            return 0;
        }
        PointsLedger ledger = ledgerMapper.selectOne(Wrappers.<PointsLedger>lambdaQuery()
                .eq(PointsLedger::getUserId, userId)
                .eq(PointsLedger::getBizType, BIZ_ORDER_REWARD)
                .eq(PointsLedger::getBizId, String.valueOf(orderId))
                .last("LIMIT 1"));
        return ledger == null || ledger.getChangeAmount() == null ? 0 : ledger.getChangeAmount();
    }

    @Transactional
    public int deductOrderRefundPoints(Long userId, Long returnId, int points, String description) {
        if (userId == null || returnId == null || points <= 0) {
            return 0;
        }
        PointsAccount account = lockAccount(userId);
        String bizId = String.valueOf(returnId);
        if (ledgerExists(userId, BIZ_ORDER_REFUND, bizId)) {
            return 0;
        }
        int actual = Math.min(points, value(account.getBalance()));
        if (actual <= 0) {
            return 0;
        }
        applyChange(account, -actual, BIZ_ORDER_REFUND, bizId,
                description == null ? "售后退款扣回积分" : description, LocalDateTime.now(ZONE));
        return actual;
    }

    @Transactional(readOnly = true)
    public PointsOverviewView overview(Long userId) {
        PointsAccount account = accountMapper.selectById(userId);
        return buildOverview(userId, account, LocalDate.now(ZONE));
    }

    @Transactional(readOnly = true)
    public PageResult<PointsLedgerView> ledger(Long userId, long page, long size) {
        Page<PointsLedger> result = ledgerMapper.selectPage(new Page<>(page, size),
                Wrappers.<PointsLedger>lambdaQuery()
                        .eq(PointsLedger::getUserId, userId)
                        .orderByDesc(PointsLedger::getCreatedAt)
                        .orderByDesc(PointsLedger::getId));
        List<PointsLedgerView> records = result.getRecords().stream()
                .map(item -> new PointsLedgerView(
                        item.getId(),
                        value(item.getChangeAmount()),
                        value(item.getBalanceAfter()),
                        item.getBizType(),
                        item.getDescription(),
                        item.getCreatedAt()))
                .toList();
        return new PageResult<>(records, result.getTotal(), page, size);
    }

    @Transactional
    public PointsActionView checkIn(Long userId) {
        LocalDate today = LocalDate.now(ZONE);
        PointsAccount account = lockAccount(userId);
        PointsCheckin existing = checkinMapper.selectOne(Wrappers.<PointsCheckin>lambdaQuery()
                .eq(PointsCheckin::getUserId, userId)
                .eq(PointsCheckin::getCheckinDate, today));
        if (existing != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "今日已签到，请明天再来");
        }
        PointsCheckin last = checkinMapper.selectOne(Wrappers.<PointsCheckin>lambdaQuery()
                .eq(PointsCheckin::getUserId, userId)
                .orderByDesc(PointsCheckin::getCheckinDate)
                .last("LIMIT 1"));
        int streak = last != null && today.minusDays(1).equals(last.getCheckinDate())
                ? last.getStreakDays() + 1 : 1;
        List<Integer> rewards = ruleService.current().checkinRewards();
        int cycleDay = ((streak - 1) % rewards.size()) + 1;
        int points = rewards.get(cycleDay - 1);
        LocalDateTime now = LocalDateTime.now(ZONE);
        PointsCheckin checkin = new PointsCheckin();
        checkin.setUserId(userId);
        checkin.setCheckinDate(today);
        checkin.setStreakDays(streak);
        checkin.setPoints(points);
        checkin.setCreatedAt(now);
        try {
            checkinMapper.insert(checkin);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "今日已签到，请明天再来");
        }
        applyChange(account, points, BIZ_CHECKIN, today.toString(),
                "每日签到（连续 " + streak + " 天）", now);
        return new PointsActionView(points, buildOverview(userId, account, today));
    }

    @Transactional
    public PointsGameSpinView spin(Long userId) {
        LocalDate today = LocalDate.now(ZONE);
        PointsAccount account = lockAccount(userId);
        String datePrefix = today + "-";
        List<Long> playedIds = ledgerMapper.lockIdsByBizPrefix(userId, BIZ_GAME_SPIN, datePrefix);
        int played = playedIds == null ? 0 : playedIds.size();
        PointsRulesView rules = ruleService.current();
        int limit = rules.gameDailyLimit();
        if (played >= limit) {
            throw new BusinessException(ErrorCode.CONFLICT, "今日抽奖次数已用完，请明天再来");
        }
        List<Integer> rewards = rules.gameRewards();
        int index = ThreadLocalRandom.current().nextInt(rewards.size());
        int points = rewards.get(index);
        LocalDateTime now = LocalDateTime.now(ZONE);
        applyChange(account, points, BIZ_GAME_SPIN, datePrefix + (played + 1), "幸运转盘抽奖", now);
        return new PointsGameSpinView(points, index, buildOverview(userId, account, today));
    }

    @Transactional
    public PointsOverviewView adjustByAdmin(Long userId, int delta, String reason) {
        if (delta == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "调整积分不能为 0，请填写正数或负数");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写调整原因");
        }
        PointsAccount account = lockAccount(userId);
        applyChange(account, delta, BIZ_ADMIN_ADJUST, UUID.randomUUID().toString(),
                "管理员调整：" + reason.trim(), LocalDateTime.now(ZONE));
        return buildOverview(userId, account, LocalDate.now(ZONE));
    }

    public PointsAccount lockAccount(Long userId) {
        accountMapper.ensureExists(userId);
        PointsAccount account = accountMapper.lockByUserId(userId);
        if (account == null) {
            throw new IllegalStateException("Points account unavailable for user " + userId);
        }
        return account;
    }

    private boolean ledgerExists(Long userId, String bizType, String bizId) {
        Long count = ledgerMapper.selectCount(Wrappers.<PointsLedger>lambdaQuery()
                .eq(PointsLedger::getUserId, userId)
                .eq(PointsLedger::getBizType, bizType)
                .eq(PointsLedger::getBizId, bizId));
        return count != null && count > 0;
    }

    public void applyChange(PointsAccount account, int delta, String bizType, String bizId,
                            String description, LocalDateTime now) {
        int balanceAfter = Math.addExact(value(account.getBalance()), delta);
        if (balanceAfter < 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "积分余额不足，请重新选择");
        }
        int totalEarned = value(account.getTotalEarned());
        int totalSpent = value(account.getTotalSpent());
        if (delta > 0) {
            totalEarned = Math.addExact(totalEarned, delta);
        } else {
            totalSpent = Math.addExact(totalSpent, -delta);
        }
        account.setBalance(balanceAfter);
        account.setTotalEarned(totalEarned);
        account.setTotalSpent(totalSpent);
        account.setUpdatedAt(now);
        accountMapper.updateById(account);

        PointsLedger ledger = new PointsLedger();
        ledger.setUserId(account.getUserId());
        ledger.setChangeAmount(delta);
        ledger.setBalanceAfter(balanceAfter);
        ledger.setBizType(bizType);
        ledger.setBizId(bizId);
        ledger.setDescription(description == null ? "" : description);
        ledger.setCreatedAt(now);
        ledgerMapper.insert(ledger);
    }

    private PointsOverviewView buildOverview(Long userId, PointsAccount account, LocalDate today) {
        int balance = account == null ? 0 : value(account.getBalance());
        int totalEarned = account == null ? 0 : value(account.getTotalEarned());
        int totalSpent = account == null ? 0 : value(account.getTotalSpent());
        PointsRulesView rules = ruleService.current();

        List<Integer> checkinRewards = rules.checkinRewards();
        PointsCheckin last = checkinMapper.selectOne(Wrappers.<PointsCheckin>lambdaQuery()
                .eq(PointsCheckin::getUserId, userId)
                .orderByDesc(PointsCheckin::getCheckinDate)
                .last("LIMIT 1"));
        boolean checkedToday = last != null && today.equals(last.getCheckinDate());
        int streakDays = 0;
        if (last != null && (today.equals(last.getCheckinDate())
                || today.minusDays(1).equals(last.getCheckinDate()))) {
            streakDays = value(last.getStreakDays());
        }
        int cycleDay = checkedToday
                ? ((streakDays - 1) % checkinRewards.size()) + 1
                : (streakDays % checkinRewards.size()) + 1;
        int todayPoints = checkedToday
                ? value(last.getPoints()) : checkinRewards.get(cycleDay - 1);
        PointsCheckinOverviewView checkin = new PointsCheckinOverviewView(
                checkedToday, streakDays, cycleDay, todayPoints, checkinRewards);

        Long playedCount = ledgerMapper.selectCount(Wrappers.<PointsLedger>lambdaQuery()
                .eq(PointsLedger::getUserId, userId)
                .eq(PointsLedger::getBizType, BIZ_GAME_SPIN)
                .likeRight(PointsLedger::getBizId, today + "-"));
        int playedToday = playedCount == null ? 0 : playedCount.intValue();
        List<Integer> gameRewards = rules.gameRewards();
        PointsGameOverviewView game = new PointsGameOverviewView(
                rules.gameDailyLimit(), playedToday,
                Math.max(0, rules.gameDailyLimit() - playedToday), gameRewards);
        return new PointsOverviewView(balance, totalEarned, totalSpent,
                rules.orderPointsPerYuan(), checkin, game);
    }

    private static int value(Integer number) {
        return number == null ? 0 : number;
    }
}

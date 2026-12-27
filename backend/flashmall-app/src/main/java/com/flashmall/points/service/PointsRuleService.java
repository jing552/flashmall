package com.flashmall.points.service;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.points.config.PointsProperties;
import com.flashmall.points.dto.PointsRulesSaveRequest;
import com.flashmall.points.entity.PointsRule;
import com.flashmall.points.mapper.PointsRuleMapper;
import com.flashmall.points.vo.PointsRulesView;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointsRuleService {

    private static final int RULE_ID = 1;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final PointsRuleMapper ruleMapper;
    private final PointsProperties properties;

    public PointsRuleService(PointsRuleMapper ruleMapper, PointsProperties properties) {
        this.ruleMapper = ruleMapper;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PointsRulesView current() {
        PointsRule row = ruleMapper.selectById(RULE_ID);
        if (row == null) {
            return fromProperties();
        }
        List<Integer> checkin = parseList(row.getCheckinRewards());
        List<Integer> game = parseList(row.getGameRewards());
        if (row.getOrderPointsPerYuan() == null || row.getOrderPointsPerYuan() < 0
                || row.getGameDailyLimit() == null || row.getGameDailyLimit() < 1
                || checkin.isEmpty() || game.isEmpty()) {
            return fromProperties();
        }
        return new PointsRulesView(row.getOrderPointsPerYuan(), List.copyOf(checkin),
                List.copyOf(game), row.getGameDailyLimit());
    }

    @Transactional
    public PointsRulesView update(PointsRulesSaveRequest request, Long adminId) {
        PointsRule row = ruleMapper.selectById(RULE_ID);
        LocalDateTime now = LocalDateTime.now(ZONE);
        if (row == null) {
            row = new PointsRule();
            row.setId(RULE_ID);
            row.setOrderPointsPerYuan(request.orderPointsPerYuan());
            row.setCheckinRewards(formatList(request.checkinRewards()));
            row.setGameRewards(formatList(request.gameRewards()));
            row.setGameDailyLimit(request.gameDailyLimit());
            row.setUpdatedBy(adminId);
            row.setUpdatedAt(now);
            ruleMapper.insert(row);
        } else {
            row.setOrderPointsPerYuan(request.orderPointsPerYuan());
            row.setCheckinRewards(formatList(request.checkinRewards()));
            row.setGameRewards(formatList(request.gameRewards()));
            row.setGameDailyLimit(request.gameDailyLimit());
            row.setUpdatedBy(adminId);
            row.setUpdatedAt(now);
            ruleMapper.updateById(row);
        }
        return current();
    }

    private PointsRulesView fromProperties() {
        return new PointsRulesView(properties.orderPointsPerYuan(),
                properties.checkinRewards(), properties.gameRewards(), properties.gameDailyLimit());
    }

    private static List<Integer> parseList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<Integer> values = new ArrayList<>();
            for (String part : raw.split(",")) {
                int value = Integer.parseInt(part.trim());
                if (value <= 0) {
                    return List.of();
                }
                values.add(value);
            }
            return values;
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "积分规则配置格式不正确，请检查后重试");
        }
    }

    private static String formatList(List<Integer> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(","));
    }
}

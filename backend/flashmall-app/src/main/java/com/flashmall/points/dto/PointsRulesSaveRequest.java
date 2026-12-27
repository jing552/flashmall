package com.flashmall.points.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record PointsRulesSaveRequest(
        @NotNull(message = "请填写每元获得积分")
        @Min(value = 0, message = "每元获得积分不能小于 0")
        @Max(value = 1000, message = "每元获得积分不能超过 1000") Integer orderPointsPerYuan,
        @NotEmpty(message = "请配置签到奖励")
        @Size(max = 14, message = "签到奖励周期最多 14 天")
        @Valid List<@NotNull(message = "签到奖励不能为空") @Min(value = 1, message = "签到奖励必须大于 0")
        @Max(value = 100000, message = "签到奖励不能超过 100000") Integer> checkinRewards,
        @NotEmpty(message = "请配置转盘奖池")
        @Size(max = 12, message = "转盘奖池最多 12 个奖项")
        @Valid List<@NotNull(message = "转盘奖励不能为空") @Min(value = 1, message = "转盘奖励必须大于 0")
        @Max(value = 100000, message = "转盘奖励不能超过 100000") Integer> gameRewards,
        @NotNull(message = "请填写每日抽奖次数")
        @Min(value = 1, message = "每日抽奖次数至少为 1")
        @Max(value = 100, message = "每日抽奖次数不能超过 100") Integer gameDailyLimit) {
}

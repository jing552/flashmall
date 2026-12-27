package com.flashmall.points.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("points_rules")
public class PointsRule {

    @TableId(value = "id", type = IdType.INPUT)
    private Integer id;
    private Integer orderPointsPerYuan;
    private String checkinRewards;
    private String gameRewards;
    private Integer gameDailyLimit;
    private Long updatedBy;
    private LocalDateTime updatedAt;

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public Integer getOrderPointsPerYuan() { return orderPointsPerYuan; }
    public void setOrderPointsPerYuan(Integer orderPointsPerYuan) { this.orderPointsPerYuan = orderPointsPerYuan; }
    public String getCheckinRewards() { return checkinRewards; }
    public void setCheckinRewards(String checkinRewards) { this.checkinRewards = checkinRewards; }
    public String getGameRewards() { return gameRewards; }
    public void setGameRewards(String gameRewards) { this.gameRewards = gameRewards; }
    public Integer getGameDailyLimit() { return gameDailyLimit; }
    public void setGameDailyLimit(Integer gameDailyLimit) { this.gameDailyLimit = gameDailyLimit; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}

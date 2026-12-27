package com.flashmall.points.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PointsRedeemRequest(
        @NotNull(message = "请选择要兑换的奖励") Long rewardId,
        Long addressId,
        @Size(max = 50, message = "收货人不能超过 50 个字符，请精简一下") String receiverName,
        @Size(max = 20, message = "收货电话不能超过 20 个字符，请精简一下") String receiverPhone,
        @Size(max = 255, message = "收货地址不能超过 255 个字符，请精简一下") String receiverAddress) {
}

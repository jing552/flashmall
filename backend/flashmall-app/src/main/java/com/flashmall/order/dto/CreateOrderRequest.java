package com.flashmall.order.dto;

import com.flashmall.coupon.dto.ShopCouponSelectionRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateOrderRequest(
        @NotEmpty(message = "订单商品不能为空")
        @Size(max = 50, message = "单次下单商品种类不能超过 50")
        @Valid
        List<OrderItemRequest> items,
        @NotBlank(message = "收货人不能为空")
        @Size(max = 50, message = "收货人不能超过 50 个字符")
        String receiverName,
        @NotBlank(message = "收货电话不能为空")
        @Pattern(regexp = "^[0-9+\\- ]{6,20}$", message = "收货电话格式不正确")
        String receiverPhone,
        @NotBlank(message = "收货地址不能为空")
        @Size(max = 255, message = "收货地址不能超过 255 个字符")
        String receiverAddress,
        Long userCouponId,
        @Size(max = 3, message = "每单最多叠加使用 3 张可叠加优惠券，请减少选择")
        List<@NotNull(message = "优惠券不能为空") Long> userCouponIds,
        @Valid
        List<ShopCouponSelectionRequest> shopCoupons,
        Long seckillId) {
}

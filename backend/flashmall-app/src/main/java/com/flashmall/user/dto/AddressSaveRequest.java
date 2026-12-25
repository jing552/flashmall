package com.flashmall.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AddressSaveRequest(
        @NotBlank(message = "收货人不能为空")
        @Size(max = 50, message = "收货人不能超过 50 个字符")
        String receiverName,
        @NotBlank(message = "收货电话不能为空")
        @Pattern(regexp = "^[0-9+\\- ]{6,20}$", message = "收货电话格式不正确")
        String receiverPhone,
        @NotBlank(message = "收货地址不能为空")
        @Size(max = 255, message = "收货地址不能超过 255 个字符")
        String receiverAddress,
        @Size(max = 20, message = "地址标签不能超过 20 个字符")
        String tag,
        Boolean isDefault) {
}

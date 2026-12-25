package com.flashmall.user.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.flashmall.user.entity.UserAddress;
import java.time.LocalDateTime;

public record AddressView(
        Long id,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        String tag,
        @JsonProperty("isDefault") boolean isDefault,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static AddressView from(UserAddress address) {
        return new AddressView(
                address.getId(),
                address.getReceiverName(),
                address.getReceiverPhone(),
                address.getReceiverAddress(),
                address.getTag() == null ? "" : address.getTag(),
                address.getIsDefault() != null && address.getIsDefault() == 1,
                address.getCreatedAt(),
                address.getUpdatedAt());
    }
}

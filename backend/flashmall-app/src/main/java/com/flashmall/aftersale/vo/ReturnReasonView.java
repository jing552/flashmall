package com.flashmall.aftersale.vo;

public record ReturnReasonView(
        Long id,
        String label,
        int sortOrder,
        boolean enabled) {
}

package com.flashmall.admin.vo;

import java.math.BigDecimal;

public record DailySalesPointView(
        String date,
        long orderCount,
        BigDecimal salesAmount) {
}

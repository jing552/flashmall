package com.flashmall.admin.vo;

import java.math.BigDecimal;

public record DailyRefundPointView(
        String date,
        long refundCount,
        BigDecimal refundAmount) {
}

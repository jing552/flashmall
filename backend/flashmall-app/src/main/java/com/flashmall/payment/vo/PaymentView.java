package com.flashmall.payment.vo;

import com.flashmall.payment.entity.Payment;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PaymentView(
        Long id,
        String paymentNo,
        Long orderId,
        String orderNo,
        BigDecimal amount,
        String channel,
        String status,
        LocalDateTime paidAt) {

    public static PaymentView from(Payment payment) {
        return new PaymentView(
                payment.getId(),
                payment.getPaymentNo(),
                payment.getOrderId(),
                payment.getOrderNo(),
                payment.getAmount(),
                payment.getChannel(),
                payment.getStatus(),
                payment.getPaidAt());
    }
}

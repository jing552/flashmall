package com.flashmall.payment.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.order.config.OrderProperties;
import com.flashmall.order.entity.Order;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.service.OrderCancellationService;
import com.flashmall.order.service.OrderQueryService;
import com.flashmall.payment.entity.Payment;
import com.flashmall.payment.mapper.PaymentMapper;
import com.flashmall.payment.vo.PaymentView;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PaymentService {

    private static final DateTimeFormatter NO_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final String CHANNEL_MOCK = "MOCK";
    private static final String STATUS_SUCCESS = "SUCCESS";

    private final OrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final OrderQueryService orderQueryService;
    private final OrderCancellationService orderCancellationService;
    private final OrderProperties orderProperties;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(OrderMapper orderMapper, PaymentMapper paymentMapper, OrderQueryService orderQueryService,
                          OrderCancellationService orderCancellationService, OrderProperties orderProperties,
                          PlatformTransactionManager transactionManager) {
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.orderQueryService = orderQueryService;
        this.orderCancellationService = orderCancellationService;
        this.orderProperties = orderProperties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public PaymentView pay(Long userId, Long orderId) {
        Order order = orderQueryService.requireOwnedEntity(userId, orderId);
        if (OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())
                && isExpired(order, LocalDateTime.now())) {
            orderCancellationService.cancelExpired(orderId);
            throw new BusinessException(ErrorCode.CONFLICT, "订单已超时取消，无法支付");
        }
        PaymentView result = transactionTemplate.execute(status -> doPay(userId, orderId));
        if (result == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "支付处理失败");
        }
        return result;
    }

    private PaymentView doPay(Long userId, Long orderId) {
        LocalDateTime now = LocalDateTime.now();
        int updated = orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                .eq(Order::getId, orderId)
                .eq(Order::getUserId, userId)
                .eq(Order::getStatus, OrderStatus.PENDING_PAYMENT.name())
                .set(Order::getStatus, OrderStatus.PAID.name())
                .set(Order::getPaidAt, now)
                .set(Order::getUpdatedAt, now));
        if (updated == 1) {
            Order order = orderMapper.selectById(orderId);
            Payment payment = new Payment();
            payment.setPaymentNo(generatePaymentNo(now));
            payment.setOrderId(orderId);
            payment.setOrderNo(order.getOrderNo());
            payment.setUserId(userId);
            payment.setAmount(order.getTotalAmount());
            payment.setChannel(CHANNEL_MOCK);
            payment.setStatus(STATUS_SUCCESS);
            payment.setPaidAt(now);
            payment.setCreatedAt(now);
            payment.setUpdatedAt(now);
            paymentMapper.insert(payment);
            return PaymentView.from(payment);
        }

        Order current = orderQueryService.requireOwnedEntity(userId, orderId);
        if (OrderStatus.CANCELLED.name().equals(current.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "订单已取消，无法支付");
        }
        if (OrderStatus.PAID.name().equals(current.getStatus())
                || OrderStatus.SHIPPED.name().equals(current.getStatus())
                || OrderStatus.COMPLETED.name().equals(current.getStatus())) {
            Payment payment = paymentMapper.selectOne(Wrappers.<Payment>lambdaQuery()
                    .eq(Payment::getOrderId, orderId));
            if (payment == null) {
                throw new BusinessException(ErrorCode.CONFLICT, "订单已支付，请稍后查看支付记录");
            }
            return PaymentView.from(payment);
        }
        throw new BusinessException(ErrorCode.CONFLICT, "当前订单状态不可支付");
    }

    private boolean isExpired(Order order, LocalDateTime now) {
        return !order.getCreatedAt().plus(orderProperties.paymentTimeout()).isAfter(now);
    }

    private static String generatePaymentNo(LocalDateTime now) {
        return "PAY" + now.format(NO_FORMATTER)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }
}

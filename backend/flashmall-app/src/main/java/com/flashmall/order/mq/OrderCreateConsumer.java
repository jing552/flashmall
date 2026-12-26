package com.flashmall.order.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.order.entity.Order;
import com.flashmall.order.service.OrderPersistenceService;
import com.flashmall.order.service.OrderSubmissionTracker;
import com.flashmall.order.service.OrderSubmissionTracker.CreateOrderState;
import com.flashmall.product.service.StockService;
import com.flashmall.seckill.service.SeckillService;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

@Component
public class OrderCreateConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderCreateConsumer.class);

    private final ObjectMapper objectMapper;
    private final OrderPersistenceService orderPersistenceService;
    private final OrderSubmissionTracker submissionTracker;
    private final StockService stockService;
    private final MeterRegistry meterRegistry;
    private final CouponService couponService;
    private final SeckillService seckillService;

    public OrderCreateConsumer(ObjectMapper objectMapper, OrderPersistenceService orderPersistenceService,
                               OrderSubmissionTracker submissionTracker, StockService stockService,
                               MeterRegistry meterRegistry, CouponService couponService,
                               SeckillService seckillService) {
        this.objectMapper = objectMapper;
        this.orderPersistenceService = orderPersistenceService;
        this.submissionTracker = submissionTracker;
        this.stockService = stockService;
        this.meterRegistry = meterRegistry;
        this.couponService = couponService;
        this.seckillService = seckillService;
    }

    @RabbitListener(queues = RabbitOrderConfig.CREATE_QUEUE, containerFactory = "orderCreateContainerFactory")
    public void onOrderCreate(List<String> payloads) {
        if (payloads == null || payloads.isEmpty()) {
            return;
        }
        for (String payload : payloads) {
            handleSingle(payload);
        }
    }

    private void handleSingle(String payload) {
        OrderCreateMessage message;
        try {
            message = objectMapper.readValue(payload, OrderCreateMessage.class);
        } catch (Exception ex) {
            log.warn("Ignored malformed order create message: {}", ex.getMessage());
            return;
        }
        try {
            CreateOrderState state = safeGetState(message.orderNo());
            if (state != null && OrderSubmissionTracker.STATUS_CREATED.equals(state.status())) {
                markDone(message, state.orderId());
                log.info("Duplicate order create message ignored, orderNo={}, orderId={}",
                        message.orderNo(), state.orderId());
                return;
            }
            Order order = orderPersistenceService.createFromMessage(message);
            markDone(message, order.getId());
            recordCreated("success");
            log.debug("Order created asynchronously, orderId={}, orderNo={}", order.getId(), order.getOrderNo());
        } catch (DuplicateKeyException ex) {
            Order existing = orderPersistenceService.findByOrderNo(message.orderNo());
            if (existing != null) {
                markDone(message, existing.getId());
                log.info("Duplicate order create message ignored after unique conflict, orderNo={}, orderId={}",
                        message.orderNo(), existing.getId());
            } else {
                fail(message, "下单失败，请稍后重试", ex);
            }
        } catch (BusinessException ex) {
            fail(message, ex.getMessage(), ex);
        } catch (Exception ex) {
            fail(message, "下单失败，请稍后重试", ex);
        }
    }

    private void markDone(OrderCreateMessage message, Long orderId) {
        try {
            submissionTracker.markCreated(message.orderNo(), message.userId(), orderId);
        } catch (RuntimeException ex) {
            log.error("Order was created but submission state update failed, orderNo={}: {}",
                    message.orderNo(), ex.getMessage());
        }
        try {
            submissionTracker.markIdempotencyDone(message.userId(), message.idempotencyKey(), orderId);
        } catch (RuntimeException ex) {
            log.error("Order was created but idempotency update failed, orderNo={}: {}",
                    message.orderNo(), ex.getMessage());
        }
    }

    private void fail(OrderCreateMessage message, String reason, Exception ex) {
        log.warn("Async order creation failed, orderNo={}, reason={}: {}",
                message.orderNo(), reason, ex.getMessage());
        TreeMap<Long, Integer> quantities = new TreeMap<>();
        if (message.items() != null) {
            for (OrderCreateItem item : message.items()) {
                if (item.skuId() != null) {
                    quantities.merge(item.skuId(), item.quantity(), Integer::sum);
                }
            }
        }
        stockService.compensate(quantities);
        if (message.userCouponId() != null
                || (message.coupons() != null && !message.coupons().isEmpty())) {
            try {
                couponService.releaseByOrderNo(message.orderNo());
            } catch (RuntimeException couponEx) {
                log.warn("Failed to release coupon after async order failure, orderNo={}: {}",
                        message.orderNo(), couponEx.getMessage());
            }
        }
        if (message.seckillActivityId() != null) {
            try {
                seckillService.releaseByOrderNo(message.orderNo());
            } catch (RuntimeException seckillEx) {
                log.warn("Failed to release seckill quota after async order failure, orderNo={}: {}",
                        message.orderNo(), seckillEx.getMessage());
            }
        }
        try {
            submissionTracker.markFailed(message.orderNo(), message.userId(), reason);
        } catch (RuntimeException trackingEx) {
            log.error("Failed to mark submission failed, orderNo={}: {}",
                    message.orderNo(), trackingEx.getMessage());
        }
        try {
            submissionTracker.releaseIdempotency(message.userId(), message.idempotencyKey(),
                    message.idempotencyToken(), message.orderNo());
        } catch (RuntimeException trackingEx) {
            log.error("Failed to release idempotency key after failure, orderNo={}: {}",
                    message.orderNo(), trackingEx.getMessage());
        }
        recordCreated("failed");
    }

    private CreateOrderState safeGetState(String orderNo) {
        try {
            return submissionTracker.getState(orderNo);
        } catch (RuntimeException ex) {
            log.warn("Failed to read submission state for {}, continuing: {}", orderNo, ex.getMessage());
            return null;
        }
    }

    private void recordCreated(String result) {
        try {
            meterRegistry.counter("flashmall.orders.created", "result", result).increment();
        } catch (RuntimeException ignored) {
            // metrics must never break order processing
        }
    }
}

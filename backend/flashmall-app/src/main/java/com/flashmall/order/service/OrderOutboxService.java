package com.flashmall.order.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.order.entity.OrderOutbox;
import com.flashmall.order.mapper.OrderOutboxMapper;
import com.flashmall.order.mq.OrderCreateItem;
import com.flashmall.order.mq.OrderCreateMessage;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.product.service.StockService;
import com.flashmall.seckill.service.SeckillService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDateTime;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class OrderOutboxService {

    private static final Logger log = LoggerFactory.getLogger(OrderOutboxService.class);
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_SENDING = "SENDING";
    public static final String STATUS_SENT = "SENT";
    public static final String STATUS_DEAD = "DEAD";

    private final OrderOutboxMapper mapper;
    private final ObjectMapper objectMapper;
    private final OrderCreatePublisher publisher;
    private final MeterRegistry meterRegistry;
    private final StockService stockService;
    private final CouponService couponService;
    private final SeckillService seckillService;
    private final OrderSubmissionTracker submissionTracker;
    private final int maxAttempts;
    private final long baseBackoffSeconds;
    private final long timeoutSeconds;

    public OrderOutboxService(OrderOutboxMapper mapper, ObjectMapper objectMapper,
                              OrderCreatePublisher publisher, MeterRegistry meterRegistry,
                              StockService stockService, CouponService couponService,
                              SeckillService seckillService, OrderSubmissionTracker submissionTracker,
                              @Value("${flashmall.order.outbox-max-attempts:10}") int maxAttempts,
                              @Value("${flashmall.order.outbox-base-backoff-seconds:5}") long baseBackoffSeconds,
                              @Value("${flashmall.order.outbox-timeout-seconds:300}") long timeoutSeconds) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
        this.publisher = publisher;
        this.meterRegistry = meterRegistry;
        this.stockService = stockService;
        this.couponService = couponService;
        this.seckillService = seckillService;
        this.submissionTracker = submissionTracker;
        this.maxAttempts = maxAttempts;
        this.baseBackoffSeconds = baseBackoffSeconds;
        this.timeoutSeconds = timeoutSeconds;
    }

    public void enqueueAndDispatch(OrderCreateMessage message) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialise order create message", ex);
        }
        LocalDateTime now = LocalDateTime.now();
        OrderOutbox outbox = new OrderOutbox();
        outbox.setOrderNo(message.orderNo());
        outbox.setPayload(payload);
        outbox.setStatus(STATUS_PENDING);
        outbox.setAttempts(0);
        outbox.setNextRetryAt(now);
        outbox.setLastError("");
        outbox.setCreatedAt(now);
        outbox.setUpdatedAt(now);
        mapper.insert(outbox);
        dispatch(outbox);
    }

    public int dispatchDue() {
        LocalDateTime now = LocalDateTime.now();
        mapper.resetStaleSending(now.minusSeconds(timeoutSeconds), now);
        List<OrderOutbox> due = mapper.selectDue(now, 50);
        int sent = 0;
        for (OrderOutbox outbox : due) {
            if (dispatch(outbox)) {
                sent++;
            }
        }
        return sent;
    }

    public boolean dispatch(OrderOutbox outbox) {
        LocalDateTime now = LocalDateTime.now();
        if (mapper.claimById(outbox.getId(), now) == 0) {
            return false;
        }
        try {
            OrderCreateMessage message = objectMapper.readValue(outbox.getPayload(), OrderCreateMessage.class);
            publisher.publish(message);
            mapper.markSent(outbox.getId(), LocalDateTime.now());
            meterRegistry.counter("flashmall.order.outbox", "result", "sent").increment();
            return true;
        } catch (Exception ex) {
            handleFailure(outbox, ex);
            return false;
        }
    }

    private void handleFailure(OrderOutbox outbox, Exception ex) {
        LocalDateTime now = LocalDateTime.now();
        int attempts = (outbox.getAttempts() == null ? 0 : outbox.getAttempts()) + 1;
        String error = truncate(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage(), 500);
        if (attempts >= maxAttempts) {
            mapper.markDead(outbox.getId(), error, now);
            meterRegistry.counter("flashmall.order.outbox", "result", "dead").increment();
            releaseDeadOrder(outbox, error);
            log.error("Order outbox message moved to DEAD orderNo={}, attempts={}: {}",
                    outbox.getOrderNo(), attempts, error);
            return;
        }
        long delaySeconds = Math.min(300L, baseBackoffSeconds * (1L << Math.min(attempts - 1, 6)));
        mapper.markRetry(outbox.getId(), now.plusSeconds(delaySeconds), error, now);
        meterRegistry.counter("flashmall.order.outbox", "result", "retry").increment();
        log.warn("Order outbox dispatch failed orderNo={}, attempt={}, retryIn={}s: {}",
                outbox.getOrderNo(), attempts, delaySeconds, error);
    }

    private void releaseDeadOrder(OrderOutbox outbox, String error) {
        String orderNo = outbox.getOrderNo();
        try {
            OrderCreateMessage message = objectMapper.readValue(outbox.getPayload(), OrderCreateMessage.class);
            NavigableMap<Long, Integer> quantities = new TreeMap<>();
            for (OrderCreateItem item : message.items()) {
                quantities.merge(item.skuId(), item.quantity(), Integer::sum);
            }
            stockService.compensate(quantities);
        } catch (Exception releaseEx) {
            log.warn("Failed to compensate stock for dead outbox orderNo={}: {}", orderNo, releaseEx.getMessage());
        }
        try {
            couponService.releaseByOrderNo(orderNo);
        } catch (Exception releaseEx) {
            log.warn("Failed to release coupons for dead outbox orderNo={}: {}", orderNo, releaseEx.getMessage());
        }
        try {
            seckillService.releaseByOrderNo(orderNo);
        } catch (Exception releaseEx) {
            log.warn("Failed to release seckill for dead outbox orderNo={}: {}", orderNo, releaseEx.getMessage());
        }
        try {
            OrderSubmissionTracker.CreateOrderState state = submissionTracker.getState(orderNo);
            if (state != null && OrderSubmissionTracker.STATUS_QUEUED.equals(state.status())) {
                submissionTracker.markFailed(orderNo, state.userId(), "下单服务繁忙，请稍后重新下单");
                if (state.userId() != null && state.idempotencyKey() != null
                        && state.idempotencyToken() != null) {
                    submissionTracker.releaseIdempotency(state.userId(), state.idempotencyKey(),
                            state.idempotencyToken(), orderNo);
                }
            }
        } catch (Exception releaseEx) {
            log.warn("Failed to update submission state for dead outbox orderNo={}: {}", orderNo, releaseEx.getMessage());
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength - 1) + "…";
    }
}

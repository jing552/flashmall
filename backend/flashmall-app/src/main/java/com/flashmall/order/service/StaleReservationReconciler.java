package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.coupon.entity.UserCoupon;
import com.flashmall.coupon.mapper.UserCouponMapper;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.order.config.ReconcileProperties;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderOutbox;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderOutboxMapper;
import com.flashmall.seckill.entity.SeckillOrder;
import com.flashmall.seckill.mapper.SeckillOrderMapper;
import com.flashmall.seckill.service.SeckillService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic safety net for reservation state left behind by process crashes.
 * Normal failures are compensated synchronously; this only releases stale locks
 * that have no persisted order and clears their matching submission state.
 */
@Component
public class StaleReservationReconciler {

    private static final Logger log = LoggerFactory.getLogger(StaleReservationReconciler.class);
    private static final String STALE_SUBMISSION_MESSAGE = "订单创建超时，请重新下单";

    private final ReconcileProperties properties;
    private final UserCouponMapper userCouponMapper;
    private final OrderMapper orderMapper;
    private final OrderOutboxMapper outboxMapper;
    private final SeckillOrderMapper seckillOrderMapper;
    private final CouponService couponService;
    private final SeckillService seckillService;
    private final OrderSubmissionTracker submissionTracker;
    private final MeterRegistry meterRegistry;

    public StaleReservationReconciler(ReconcileProperties properties,
                                      UserCouponMapper userCouponMapper,
                                      OrderMapper orderMapper,
                                      OrderOutboxMapper outboxMapper,
                                      SeckillOrderMapper seckillOrderMapper,
                                      CouponService couponService,
                                      SeckillService seckillService,
                                      OrderSubmissionTracker submissionTracker,
                                      MeterRegistry meterRegistry) {
        this.properties = properties;
        this.userCouponMapper = userCouponMapper;
        this.orderMapper = orderMapper;
        this.outboxMapper = outboxMapper;
        this.seckillOrderMapper = seckillOrderMapper;
        this.couponService = couponService;
        this.seckillService = seckillService;
        this.submissionTracker = submissionTracker;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(
            fixedDelayString = "${flashmall.reconcile.fixed-delay-ms:300000}",
            initialDelayString = "${flashmall.reconcile.initial-delay-ms:60000}")
    public void scheduledReconcile() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return;
        }
        try {
            int released = reconcileStaleReservations();
            meterRegistry.counter("flashmall.reconcile.runs", "result", "success").increment();
            if (released > 0) {
                log.info("Reconciled {} stale reservation(s)", released);
            }
        } catch (RuntimeException ex) {
            meterRegistry.counter("flashmall.reconcile.runs", "result", "error").increment();
            log.warn("Stale reservation reconciliation failed: {}", ex.getMessage());
        }
    }

    public int reconcileStaleReservations() {
        LocalDateTime cutoff = LocalDateTime.now().minus(properties.staleAfter());
        return reconcileCouponReservations(cutoff) + reconcileSeckillReservations(cutoff);
    }

    private int reconcileCouponReservations(LocalDateTime cutoff) {
        List<UserCoupon> stale = userCouponMapper.selectList(Wrappers.<UserCoupon>lambdaQuery()
                .eq(UserCoupon::getStatus, CouponService.USER_LOCKED)
                .isNull(UserCoupon::getOrderId)
                .isNotNull(UserCoupon::getLockedOrderNo)
                .lt(UserCoupon::getUpdatedAt, cutoff)
                .orderByAsc(UserCoupon::getId)
                .last("LIMIT " + properties.batchSize()));
        if (stale.isEmpty()) {
            return 0;
        }
        Map<String, Long> counts = stale.stream()
                .collect(Collectors.groupingBy(UserCoupon::getLockedOrderNo,
                        LinkedHashMap::new, Collectors.counting()));
        int released = 0;
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            String orderNo = entry.getKey();
            if (orderNo == null || orderNo.isBlank() || orderExists(orderNo) || outboxPending(orderNo)) {
                continue;
            }
            try {
                couponService.releaseByOrderNo(orderNo);
                failStaleSubmission(orderNo);
                released += entry.getValue().intValue();
                meterRegistry.counter("flashmall.reconcile.released", "type", "coupon")
                        .increment(entry.getValue());
                log.info("Released {} stale coupon lock(s) for orderNo={}", entry.getValue(), orderNo);
            } catch (RuntimeException ex) {
                log.warn("Failed to reconcile coupon lock orderNo={}: {}", orderNo, ex.getMessage());
            }
        }
        return released;
    }

    private int reconcileSeckillReservations(LocalDateTime cutoff) {
        List<SeckillOrder> stale = seckillOrderMapper.selectList(Wrappers.<SeckillOrder>lambdaQuery()
                .eq(SeckillOrder::getStatus, SeckillService.ORDER_RESERVED)
                .isNull(SeckillOrder::getOrderId)
                .lt(SeckillOrder::getUpdatedAt, cutoff)
                .orderByAsc(SeckillOrder::getId)
                .last("LIMIT " + properties.batchSize()));
        if (stale.isEmpty()) {
            return 0;
        }
        int released = 0;
        for (SeckillOrder record : stale) {
            String orderNo = record.getOrderNo();
            if (orderNo == null || orderNo.isBlank() || orderExists(orderNo) || outboxPending(orderNo)) {
                continue;
            }
            try {
                seckillService.releaseByOrderNo(orderNo);
                failStaleSubmission(orderNo);
                released++;
                meterRegistry.counter("flashmall.reconcile.released", "type", "seckill").increment();
                log.info("Released stale seckill reservation orderNo={}, activityId={}",
                        orderNo, record.getActivityId());
            } catch (RuntimeException ex) {
                log.warn("Failed to reconcile seckill reservation orderNo={}: {}",
                        orderNo, ex.getMessage());
            }
        }
        return released;
    }

    private boolean orderExists(String orderNo) {
        Long count = orderMapper.selectCount(Wrappers.<Order>lambdaQuery()
                .eq(Order::getOrderNo, orderNo));
        return count != null && count > 0;
    }

    private boolean outboxPending(String orderNo) {
        return outboxMapper.selectCount(Wrappers.<OrderOutbox>lambdaQuery()
                .eq(OrderOutbox::getOrderNo, orderNo)
                .in(OrderOutbox::getStatus, List.of(OrderOutboxService.STATUS_PENDING,
                        OrderOutboxService.STATUS_SENDING))) > 0;
    }

    private void failStaleSubmission(String orderNo) {
        OrderSubmissionTracker.CreateOrderState state;
        try {
            state = submissionTracker.getState(orderNo);
        } catch (RuntimeException ex) {
            log.warn("Failed to read submission state for stale orderNo={}: {}", orderNo, ex.getMessage());
            return;
        }
        if (state == null || !OrderSubmissionTracker.STATUS_QUEUED.equals(state.status())) {
            return;
        }
        try {
            submissionTracker.markFailed(orderNo, state.userId(), STALE_SUBMISSION_MESSAGE);
            if (state.userId() != null && state.idempotencyKey() != null
                    && state.idempotencyToken() != null) {
                submissionTracker.releaseIdempotency(state.userId(), state.idempotencyKey(),
                        state.idempotencyToken(), orderNo);
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to mark stale submission failed orderNo={}: {}", orderNo, ex.getMessage());
        }
    }
}

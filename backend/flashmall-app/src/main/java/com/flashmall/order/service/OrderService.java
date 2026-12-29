package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import com.flashmall.order.vo.OrderView;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

    private final OrderMapper orderMapper;
    private final OrderSubOrderMapper orderSubOrderMapper;
    private final OrderQueryService orderQueryService;
    private final NotificationService notificationService;

    public OrderService(OrderMapper orderMapper, OrderSubOrderMapper orderSubOrderMapper,
                        OrderQueryService orderQueryService, NotificationService notificationService) {
        this.orderMapper = orderMapper;
        this.orderSubOrderMapper = orderSubOrderMapper;
        this.orderQueryService = orderQueryService;
        this.notificationService = notificationService;
    }

    @Transactional
    public OrderView confirmSubOrder(Long userId, Long orderId, Long subOrderId) {
        orderQueryService.requireOwnedEntity(userId, orderId);
        OrderSubOrder subOrder = orderSubOrderMapper.selectById(subOrderId);
        if (subOrder == null || !subOrder.getOrderId().equals(orderId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "发货单不存在");
        }
        if (OrderStatus.COMPLETED.name().equals(subOrder.getStatus())) {
            return orderQueryService.getOwnedView(userId, orderId);
        }
        if (!OrderStatus.SHIPPED.name().equals(subOrder.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已发货商品可确认收货");
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = orderSubOrderMapper.update(null, Wrappers.<OrderSubOrder>lambdaUpdate()
                .eq(OrderSubOrder::getId, subOrderId)
                .eq(OrderSubOrder::getOrderId, orderId)
                .eq(OrderSubOrder::getStatus, OrderStatus.SHIPPED.name())
                .set(OrderSubOrder::getStatus, OrderStatus.COMPLETED.name())
                .set(OrderSubOrder::getReceivedAt, now)
                .set(OrderSubOrder::getCompletedAt, now)
                .set(OrderSubOrder::getUpdatedAt, now));
        if (updated == 0) {
            OrderSubOrder current = orderSubOrderMapper.selectById(subOrderId);
            if (current != null && OrderStatus.COMPLETED.name().equals(current.getStatus())) {
                return orderQueryService.getOwnedView(userId, orderId);
            }
            throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }
        syncParentStatus(orderId, now);
        return orderQueryService.toView(orderMapper.selectById(orderId));
    }

    @Transactional
    public boolean autoConfirmSubOrder(Long subOrderId, LocalDateTime cutoff) {
        OrderSubOrder subOrder = orderSubOrderMapper.selectById(subOrderId);
        if (subOrder == null || !OrderStatus.SHIPPED.name().equals(subOrder.getStatus())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = orderSubOrderMapper.update(null, Wrappers.<OrderSubOrder>lambdaUpdate()
                .eq(OrderSubOrder::getId, subOrderId)
                .eq(OrderSubOrder::getStatus, OrderStatus.SHIPPED.name())
                .le(OrderSubOrder::getShippedAt, cutoff)
                .set(OrderSubOrder::getStatus, OrderStatus.COMPLETED.name())
                .set(OrderSubOrder::getReceivedAt, now)
                .set(OrderSubOrder::getCompletedAt, now)
                .set(OrderSubOrder::getUpdatedAt, now));
        if (updated == 0) {
            return false;
        }
        syncParentStatus(subOrder.getOrderId(), now);
        return true;
    }

    /**
     * Keeps the parent order status in step with its per-shop sub-orders:
     * all shipped/completed moves PAID -> SHIPPED, all completed moves the parent -> COMPLETED.
     */
    public void syncParentStatus(Long orderId, LocalDateTime now) {
        List<OrderSubOrder> subOrders = orderSubOrderMapper.selectList(Wrappers.<OrderSubOrder>lambdaQuery()
                .eq(OrderSubOrder::getOrderId, orderId));
        if (subOrders.isEmpty()) {
            return;
        }
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            return;
        }
        List<OrderSubOrder> active = subOrders.stream()
                .filter(sub -> !OrderStatus.CANCELLED.name().equals(sub.getStatus()))
                .toList();
        if (active.isEmpty()) {
            if (!OrderStatus.CANCELLED.name().equals(order.getStatus())) {
                orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                        .eq(Order::getId, orderId)
                        .eq(Order::getStatus, order.getStatus())
                        .set(Order::getStatus, OrderStatus.CANCELLED.name())
                        .set(Order::getCancelledAt, now)
                        .set(Order::getCancelReason, "订单商品已全部退款")
                        .set(Order::getUpdatedAt, now));
            }
            return;
        }
        boolean allCompleted = active.stream()
                .allMatch(sub -> OrderStatus.COMPLETED.name().equals(sub.getStatus()));
        boolean allShippedOrCompleted = active.stream()
                .allMatch(sub -> OrderStatus.SHIPPED.name().equals(sub.getStatus())
                        || OrderStatus.COMPLETED.name().equals(sub.getStatus()));
        if (allCompleted && !OrderStatus.COMPLETED.name().equals(order.getStatus())
                && !OrderStatus.CANCELLED.name().equals(order.getStatus())
                && !OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())) {
            int updated = orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                    .eq(Order::getId, orderId)
                    .eq(Order::getStatus, order.getStatus())
                    .set(Order::getStatus, OrderStatus.COMPLETED.name())
                    .set(Order::getCompletedAt, now)
                    .set(Order::getUpdatedAt, now));
            if (updated > 0) {
                notificationService.notifyOrderCompleted(order.getUserId(), orderId, order.getOrderNo());
            }
        } else if (allShippedOrCompleted && OrderStatus.PAID.name().equals(order.getStatus())) {
            LocalDateTime shippedAt = subOrders.stream()
                    .map(OrderSubOrder::getShippedAt)
                    .filter(java.util.Objects::nonNull)
                    .max(LocalDateTime::compareTo)
                    .orElse(now);
            orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                    .eq(Order::getId, orderId)
                    .eq(Order::getStatus, OrderStatus.PAID.name())
                    .set(Order::getStatus, OrderStatus.SHIPPED.name())
                    .set(Order::getShippedAt, shippedAt)
                    .set(Order::getUpdatedAt, now));
        }
    }
}

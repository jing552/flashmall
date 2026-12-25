package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.order.entity.Order;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.vo.OrderView;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

    private final OrderMapper orderMapper;
    private final OrderQueryService orderQueryService;
    private final NotificationService notificationService;

    public OrderService(OrderMapper orderMapper, OrderQueryService orderQueryService,
                        NotificationService notificationService) {
        this.orderMapper = orderMapper;
        this.orderQueryService = orderQueryService;
        this.notificationService = notificationService;
    }

    @Transactional
    public OrderView ship(Long orderId) {
        Order order = orderQueryService.requireEntity(orderId);
        if (OrderStatus.SHIPPED.name().equals(order.getStatus())
                || OrderStatus.COMPLETED.name().equals(order.getStatus())) {
            return orderQueryService.toView(order);
        }
        if (!OrderStatus.PAID.name().equals(order.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已支付订单可发货");
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.PAID.name())
                .set(Order::getStatus, OrderStatus.SHIPPED.name())
                .set(Order::getShippedAt, now)
                .set(Order::getUpdatedAt, now));
        if (updated == 0) {
            Order current = orderQueryService.requireEntity(orderId);
            if (OrderStatus.SHIPPED.name().equals(current.getStatus())
                    || OrderStatus.COMPLETED.name().equals(current.getStatus())) {
                return orderQueryService.toView(current);
            }
            throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }
        notificationService.notifyOrderShipped(order.getUserId(), orderId, order.getOrderNo());
        return orderQueryService.toView(orderMapper.selectById(orderId));
    }

    @Transactional
    public OrderView confirm(Long userId, Long orderId) {
        Order order = orderQueryService.requireOwnedEntity(userId, orderId);
        if (OrderStatus.COMPLETED.name().equals(order.getStatus())) {
            return orderQueryService.toView(order);
        }
        if (!OrderStatus.SHIPPED.name().equals(order.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已发货订单可确认收货");
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                .eq(Order::getId, orderId)
                .eq(Order::getUserId, userId)
                .eq(Order::getStatus, OrderStatus.SHIPPED.name())
                .set(Order::getStatus, OrderStatus.COMPLETED.name())
                .set(Order::getCompletedAt, now)
                .set(Order::getUpdatedAt, now));
        if (updated == 0) {
            Order current = orderQueryService.requireOwnedEntity(userId, orderId);
            if (OrderStatus.COMPLETED.name().equals(current.getStatus())) {
                return orderQueryService.toView(current);
            }
            throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }
        notificationService.notifyOrderCompleted(order.getUserId(), orderId, order.getOrderNo());
        return orderQueryService.toView(orderMapper.selectById(orderId));
    }
}

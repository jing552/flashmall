package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.aftersale.entity.OrderReturn;
import com.flashmall.aftersale.enums.OrderReturnStatus;
import com.flashmall.aftersale.mapper.OrderReturnMapper;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderCoupon;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderCouponMapper;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import com.flashmall.order.vo.OrderCouponView;
import com.flashmall.order.vo.OrderItemView;
import com.flashmall.order.vo.OrderSubOrderView;
import com.flashmall.order.vo.OrderView;
import com.flashmall.review.entity.Review;
import com.flashmall.review.mapper.ReviewMapper;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderQueryService {

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderSubOrderMapper orderSubOrderMapper;
    private final OrderCouponMapper orderCouponMapper;
    private final ReviewMapper reviewMapper;
    private final UserMapper userMapper;
    private final OrderReturnMapper orderReturnMapper;

    public OrderQueryService(OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                             OrderSubOrderMapper orderSubOrderMapper, OrderCouponMapper orderCouponMapper,
                             ReviewMapper reviewMapper, UserMapper userMapper,
                             OrderReturnMapper orderReturnMapper) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderSubOrderMapper = orderSubOrderMapper;
        this.orderCouponMapper = orderCouponMapper;
        this.reviewMapper = reviewMapper;
        this.userMapper = userMapper;
        this.orderReturnMapper = orderReturnMapper;
    }

    public Order requireOwnedEntity(Long userId, Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return order;
    }

    public Order requireEntity(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return order;
    }

    @Transactional(readOnly = true)
    public OrderView getOwnedView(Long userId, Long orderId) {
        return toView(requireOwnedEntity(userId, orderId));
    }

    @Transactional(readOnly = true)
    public OrderView getAdminView(Long orderId) {
        return toView(requireEntity(orderId));
    }

    @Transactional(readOnly = true)
    public long activeCount(Long userId) {
        Long count = orderMapper.selectCount(Wrappers.<Order>lambdaQuery()
                .eq(Order::getUserId, userId)
                .in(Order::getStatus, List.of(
                        OrderStatus.PENDING_PAYMENT.name(),
                        OrderStatus.PAID.name(),
                        OrderStatus.SHIPPED.name())));
        return count == null ? 0L : count;
    }

    @Transactional(readOnly = true)
    public PageResult<OrderView> pageForUser(Long userId, long page, long size, String status) {
        OrderStatus statusFilter = parseStatus(status);
        LambdaQueryWrapper<Order> query = Wrappers.<Order>lambdaQuery()
                .eq(Order::getUserId, userId)
                .eq(statusFilter != null, Order::getStatus, statusFilter == null ? null : statusFilter.name())
                .orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId);
        return page(page, size, query);
    }

    @Transactional(readOnly = true)
    public PageResult<OrderView> pageForAdmin(long page, long size, String status, String keyword) {
        OrderStatus statusFilter = parseStatus(status);
        LambdaQueryWrapper<Order> query = Wrappers.<Order>lambdaQuery()
                .eq(statusFilter != null, Order::getStatus, statusFilter == null ? null : statusFilter.name())
                .like(keyword != null && !keyword.isBlank(), Order::getOrderNo,
                        keyword == null ? "" : keyword.trim())
                .orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId);
        return page(page, size, query);
    }

    public OrderView toView(Order order) {
        return toViews(List.of(order)).get(0);
    }

    private PageResult<OrderView> page(long page, long size, LambdaQueryWrapper<Order> query) {
        Page<Order> result = orderMapper.selectPage(new Page<>(page, size), query);
        return new PageResult<>(toViews(result.getRecords()), result.getTotal(), page, size);
    }

    private List<OrderView> toViews(List<Order> orders) {
        if (orders.isEmpty()) {
            return List.of();
        }
        List<Long> orderIds = orders.stream().map(Order::getId).toList();
        List<OrderItem> items = orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                .in(OrderItem::getOrderId, orderIds)
                .orderByAsc(OrderItem::getId));
        Map<Long, List<OrderItem>> itemsByOrder = items.stream()
                .collect(Collectors.groupingBy(OrderItem::getOrderId));
        List<OrderSubOrder> subOrders = orderSubOrderMapper.selectList(Wrappers.<OrderSubOrder>lambdaQuery()
                .in(OrderSubOrder::getOrderId, orderIds)
                .orderByAsc(OrderSubOrder::getId));
        Map<Long, OrderSubOrder> subOrderById = subOrders.stream()
                .collect(Collectors.toMap(OrderSubOrder::getId, Function.identity(), (left, right) -> left));
        Map<Long, List<OrderSubOrder>> subOrdersByOrder = subOrders.stream()
                .collect(Collectors.groupingBy(OrderSubOrder::getOrderId));
        List<OrderCoupon> orderCoupons = orderCouponMapper.selectList(Wrappers.<OrderCoupon>lambdaQuery()
                .in(OrderCoupon::getOrderId, orderIds)
                .orderByAsc(OrderCoupon::getId));
        Map<Long, List<OrderCoupon>> couponsByOrder = orderCoupons.stream()
                .collect(Collectors.groupingBy(OrderCoupon::getOrderId));
        List<Long> itemIds = items.stream().map(OrderItem::getId).toList();
        Set<Long> reviewedItemIds = itemIds.isEmpty()
                ? Set.of()
                : reviewMapper.selectList(Wrappers.<Review>lambdaQuery().in(Review::getOrderItemId, itemIds))
                        .stream()
                        .map(Review::getOrderItemId)
                        .collect(Collectors.toSet());
        Map<Long, Integer> occupiedReturnQuantities = itemIds.isEmpty()
                ? Map.of()
                : orderReturnMapper.selectList(Wrappers.<OrderReturn>lambdaQuery()
                                .in(OrderReturn::getOrderItemId, itemIds)
                                .in(OrderReturn::getStatus, List.of(
                                        OrderReturnStatus.PENDING_REVIEW.name(),
                                        OrderReturnStatus.APPROVED.name(),
                                        OrderReturnStatus.RETURNING.name(),
                                        OrderReturnStatus.COMPLETED.name())))
                        .stream()
                        .collect(Collectors.groupingBy(OrderReturn::getOrderItemId,
                                Collectors.summingInt(ret -> ret.getQuantity() == null ? 0 : ret.getQuantity())));
        Set<Long> userIds = orders.stream().map(Order::getUserId).collect(Collectors.toSet());
        Map<Long, String> usernames = userMapper.selectByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, User::getUsername, (left, right) -> left));

        return orders.stream()
                .map(order -> {
                    List<OrderItemView> itemViews = itemsByOrder.getOrDefault(order.getId(), List.of()).stream()
                            .map(item -> {
                                OrderSubOrder subOrder = subOrderById.get(item.getSubOrderId());
                                return new OrderItemView(
                                        item.getId(),
                                        item.getProductId(),
                                        item.getSkuId(),
                                        item.getProductName(),
                                        item.getSkuName() == null ? "" : item.getSkuName(),
                                        item.getImageUrl(),
                                        item.getUnitPrice(),
                                        item.getQuantity(),
                                        item.getSubtotal(),
                                        reviewedItemIds.contains(item.getId()),
                                        subOrder == null ? null : subOrder.getId(),
                                        subOrder == null ? null : subOrder.getSubOrderNo(),
                                        subOrder == null ? null : subOrder.getShopId(),
                                        subOrder == null ? null : subOrder.getShopName(),
                                        subOrder == null ? null : subOrder.getStatus(),
                                        item.getRefundedQuantity() == null ? 0 : item.getRefundedQuantity(),
                                        Math.max(0, (item.getQuantity() == null ? 0 : item.getQuantity())
                                                - occupiedReturnQuantities.getOrDefault(item.getId(), 0)));
                            })
                            .toList();
                    List<OrderSubOrderView> subOrderViews = subOrdersByOrder
                            .getOrDefault(order.getId(), List.of()).stream()
                            .map(subOrder -> new OrderSubOrderView(
                                    subOrder.getId(),
                                    subOrder.getSubOrderNo(),
                                    subOrder.getShopId(),
                                    subOrder.getShopName(),
                                    subOrder.getStatus(),
                                    subOrder.getOriginalAmount(),
                                    subOrder.getDiscountAmount(),
                                    subOrder.getTotalAmount(),
                                    subOrder.getRefundedAmount() == null
                                            ? java.math.BigDecimal.ZERO : subOrder.getRefundedAmount(),
                                    subOrder.getPaidAt(),
                                    subOrder.getShippedAt(),
                                    subOrder.getLogisticsCompany() == null ? "" : subOrder.getLogisticsCompany(),
                                    subOrder.getLogisticsNo() == null ? "" : subOrder.getLogisticsNo(),
                                    subOrder.getReceivedAt(),
                                    subOrder.getCompletedAt(),
                                    subOrder.getCancelledAt(),
                                    itemViews.stream()
                                            .filter(item -> subOrder.getId().equals(item.subOrderId()))
                                            .toList()))
                            .toList();
                    return new OrderView(
                            order.getId(),
                            order.getOrderNo(),
                            order.getUserId(),
                            usernames.getOrDefault(order.getUserId(), ""),
                            order.getStatus(),
                            order.getOriginalAmount() == null ? order.getTotalAmount() : order.getOriginalAmount(),
                            order.getDiscountAmount() == null ? java.math.BigDecimal.ZERO : order.getDiscountAmount(),
                            order.getTotalAmount(),
                            order.getCouponName() == null ? "" : order.getCouponName(),
                            order.getUserCouponId(),
                            order.getSeckillActivityId(),
                            order.getSeckillName() == null ? "" : order.getSeckillName(),
                            order.getReceiverName(),
                            order.getReceiverPhone(),
                            order.getReceiverAddress(),
                            order.getCreatedAt(),
                            order.getPaidAt(),
                            order.getShippedAt(),
                            order.getCompletedAt(),
                            order.getCancelledAt(),
                            order.getCancelReason(),
                            itemViews,
                            couponViews(order, couponsByOrder.getOrDefault(order.getId(), List.of())),
                            subOrderViews,
                            order.getRefundedAmount() == null
                                    ? java.math.BigDecimal.ZERO : order.getRefundedAmount());
                })
                .toList();
    }

    private static List<OrderCouponView> couponViews(Order order, List<OrderCoupon> orderCoupons) {
        if (!orderCoupons.isEmpty()) {
            return orderCoupons.stream()
                    .map(coupon -> new OrderCouponView(coupon.getUserCouponId(), coupon.getCouponId(),
                            coupon.getCouponName(), coupon.getDiscountAmount()))
                    .toList();
        }
        if (order.getUserCouponId() != null && order.getCouponName() != null
                && !order.getCouponName().isBlank()) {
            return List.of(new OrderCouponView(order.getUserCouponId(), null, order.getCouponName(),
                    order.getDiscountAmount() == null ? java.math.BigDecimal.ZERO : order.getDiscountAmount()));
        }
        return List.of();
    }

    private static OrderStatus parseStatus(String status) {
        return status == null || status.isBlank() ? null : OrderStatus.parse(status);
    }
}

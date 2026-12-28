package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import com.flashmall.order.vo.OrderView;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.product.service.ProductSkuService;
import com.flashmall.product.service.StockService;
import com.flashmall.seckill.service.SeckillService;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderCancellationService {

    public static final String REASON_USER = "用户取消";
    public static final String REASON_TIMEOUT = "超时未支付";

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderSubOrderMapper orderSubOrderMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductSkuService skuService;
    private final OrderQueryService orderQueryService;
    private final StockService stockService;
    private final NotificationService notificationService;
    private final CouponService couponService;
    private final SeckillService seckillService;

    public OrderCancellationService(OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                                    OrderSubOrderMapper orderSubOrderMapper,
                                    ProductSkuMapper skuMapper, ProductSkuService skuService,
                                    OrderQueryService orderQueryService,
                                    StockService stockService, NotificationService notificationService,
                                    CouponService couponService, SeckillService seckillService) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderSubOrderMapper = orderSubOrderMapper;
        this.skuMapper = skuMapper;
        this.skuService = skuService;
        this.orderQueryService = orderQueryService;
        this.stockService = stockService;
        this.notificationService = notificationService;
        this.couponService = couponService;
        this.seckillService = seckillService;
    }

    @Transactional
    public OrderView cancelByUser(Long userId, Long orderId) {
        Order order = orderQueryService.requireOwnedEntity(userId, orderId);
        if (OrderStatus.CANCELLED.name().equals(order.getStatus())) {
            return orderQueryService.toView(order);
        }
        if (!OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前订单状态不可取消");
        }
        if (!tryCancel(orderId, REASON_USER, LocalDateTime.now())) {
            Order current = orderQueryService.requireEntity(orderId);
            if (OrderStatus.CANCELLED.name().equals(current.getStatus())) {
                return orderQueryService.toView(current);
            }
            throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }
        return orderQueryService.toView(orderQueryService.requireEntity(orderId));
    }

    @Transactional
    public boolean cancelExpired(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || !OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())) {
            return false;
        }
        return tryCancel(orderId, REASON_TIMEOUT, LocalDateTime.now());
    }

    private boolean tryCancel(Long orderId, String reason, LocalDateTime now) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            return false;
        }
        int updated = orderMapper.update(null, Wrappers.<Order>lambdaUpdate()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.PENDING_PAYMENT.name())
                .set(Order::getStatus, OrderStatus.CANCELLED.name())
                .set(Order::getCancelReason, reason)
                .set(Order::getCancelledAt, now)
                .set(Order::getUpdatedAt, now));
        if (updated == 0) {
            return false;
        }
        orderSubOrderMapper.update(null, Wrappers.<OrderSubOrder>lambdaUpdate()
                .eq(OrderSubOrder::getOrderId, orderId)
                .eq(OrderSubOrder::getStatus, OrderStatus.PENDING_PAYMENT.name())
                .set(OrderSubOrder::getStatus, OrderStatus.CANCELLED.name())
                .set(OrderSubOrder::getCancelledAt, now)
                .set(OrderSubOrder::getUpdatedAt, now));
        List<OrderItem> items = orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                .eq(OrderItem::getOrderId, orderId));
        Set<Long> productIds = new LinkedHashSet<>();
        for (OrderItem item : items) {
            int restored = skuMapper.restoreStock(item.getSkuId(), item.getQuantity());
            if (restored == 0) {
                throw new IllegalStateException("SKU missing while cancelling order " + orderId);
            }
            productIds.add(item.getProductId());
            stockService.increaseAfterCommit(item.getSkuId(), item.getQuantity());
        }
        for (Long productId : productIds) {
            skuService.syncInventory(productId);
        }
        couponService.releaseByOrderId(orderId, now);
        if (order.getSeckillActivityId() != null) {
            seckillService.releaseByOrderNo(order.getOrderNo());
        }
        notificationService.notifyOrderCancelled(order.getUserId(), orderId, order.getOrderNo(),
                REASON_TIMEOUT.equals(reason));
        return true;
    }
}

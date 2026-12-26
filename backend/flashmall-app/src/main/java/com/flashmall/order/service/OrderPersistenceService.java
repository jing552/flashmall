package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.cart.entity.CartItem;
import com.flashmall.cart.mapper.CartItemMapper;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderCoupon;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderCouponMapper;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mq.OrderCreateCoupon;
import com.flashmall.order.mq.OrderCreateItem;
import com.flashmall.order.mq.OrderCreateMessage;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.product.service.ProductSkuService;
import com.flashmall.seckill.service.SeckillService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists orders consumed from the order-create queue. Redis stock has already been reserved by
 * the submission API; database conditional updates on SKU rows remain the final anti-oversell backstop.
 */
@Service
public class OrderPersistenceService {

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderCouponMapper orderCouponMapper;
    private final CartItemMapper cartItemMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductSkuService skuService;
    private final OrderTimeoutPublisher orderTimeoutPublisher;
    private final CouponService couponService;
    private final SeckillService seckillService;

    public OrderPersistenceService(OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                                   OrderCouponMapper orderCouponMapper, CartItemMapper cartItemMapper,
                                   ProductSkuMapper skuMapper, ProductSkuService skuService,
                                   OrderTimeoutPublisher orderTimeoutPublisher, CouponService couponService,
                                   SeckillService seckillService) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderCouponMapper = orderCouponMapper;
        this.cartItemMapper = cartItemMapper;
        this.skuMapper = skuMapper;
        this.skuService = skuService;
        this.orderTimeoutPublisher = orderTimeoutPublisher;
        this.couponService = couponService;
        this.seckillService = seckillService;
    }

    @Transactional
    public Order createFromMessage(OrderCreateMessage message) {
        LocalDateTime createdAt = message.createdAt() == null ? LocalDateTime.now() : message.createdAt();
        Order order = new Order();
        order.setOrderNo(message.orderNo());
        order.setUserId(message.userId());
        order.setStatus(OrderStatus.PENDING_PAYMENT.name());
        order.setTotalAmount(message.totalAmount());
        order.setOriginalAmount(message.originalAmount() == null ? message.totalAmount() : message.originalAmount());
        order.setDiscountAmount(message.discountAmount() == null ? new java.math.BigDecimal("0.00") : message.discountAmount());
        order.setUserCouponId(message.userCouponId());
        order.setCouponName(message.couponName() == null ? "" : message.couponName());
        order.setSeckillActivityId(message.seckillActivityId());
        order.setSeckillName(message.seckillName() == null ? "" : message.seckillName());
        order.setReceiverName(message.receiverName());
        order.setReceiverPhone(message.receiverPhone());
        order.setReceiverAddress(message.receiverAddress());
        order.setCreatedAt(createdAt);
        order.setUpdatedAt(createdAt);
        orderMapper.insert(order);
        List<OrderCreateCoupon> couponSnapshots = message.coupons() == null ? List.of() : message.coupons();
        if (message.userCouponId() != null || !couponSnapshots.isEmpty()) {
            couponService.attachOrder(message.orderNo(), order.getId());
            if (!couponSnapshots.isEmpty()) {
                for (OrderCreateCoupon coupon : couponSnapshots) {
                    OrderCoupon orderCoupon = new OrderCoupon();
                    orderCoupon.setOrderId(order.getId());
                    orderCoupon.setUserCouponId(coupon.userCouponId());
                    orderCoupon.setCouponId(coupon.couponId());
                    orderCoupon.setCouponName(coupon.couponName() == null ? "" : coupon.couponName());
                    orderCoupon.setDiscountAmount(coupon.discountAmount());
                    orderCoupon.setCreatedAt(createdAt);
                    orderCouponMapper.insert(orderCoupon);
                }
            } else {
                OrderCoupon orderCoupon = new OrderCoupon();
                orderCoupon.setOrderId(order.getId());
                orderCoupon.setUserCouponId(message.userCouponId());
                orderCoupon.setCouponId(null);
                orderCoupon.setCouponName(message.couponName() == null ? "" : message.couponName());
                orderCoupon.setDiscountAmount(message.discountAmount());
                orderCoupon.setCreatedAt(createdAt);
                orderCouponMapper.insert(orderCoupon);
            }
        }
        if (message.seckillActivityId() != null) {
            seckillService.attachOrder(message.orderNo(), order.getId());
        }

        Set<Long> skuIds = new LinkedHashSet<>();
        Set<Long> productIds = new LinkedHashSet<>();
        for (OrderCreateItem itemMessage : message.items()) {
            int deducted = skuMapper.deductStock(itemMessage.skuId(), itemMessage.quantity());
            if (deducted == 0) {
                String displayName = itemMessage.skuName() == null || itemMessage.skuName().isBlank()
                        || "默认规格".equals(itemMessage.skuName())
                        ? itemMessage.productName()
                        : itemMessage.productName() + "（" + itemMessage.skuName() + "）";
                throw new BusinessException(ErrorCode.CONFLICT,
                        "「" + displayName + "」库存不足，请调整购买数量后再试");
            }
            OrderItem item = new OrderItem();
            item.setOrderId(order.getId());
            item.setProductId(itemMessage.productId());
            item.setSkuId(itemMessage.skuId());
            item.setProductName(itemMessage.productName());
            item.setSkuName(itemMessage.skuName() == null ? "" : itemMessage.skuName());
            item.setImageUrl(itemMessage.imageUrl() == null ? "" : itemMessage.imageUrl());
            item.setUnitPrice(itemMessage.unitPrice());
            item.setQuantity(itemMessage.quantity());
            item.setSubtotal(itemMessage.subtotal());
            item.setCreatedAt(createdAt);
            orderItemMapper.insert(item);
            skuIds.add(itemMessage.skuId());
            productIds.add(itemMessage.productId());
        }
        for (Long productId : productIds) {
            skuService.syncInventory(productId);
        }

        if (!skuIds.isEmpty() && message.seckillActivityId() == null) {
            cartItemMapper.delete(Wrappers.<CartItem>lambdaQuery()
                    .eq(CartItem::getUserId, message.userId())
                    .in(CartItem::getSkuId, new ArrayList<>(skuIds)));
        }
        orderTimeoutPublisher.publishAfterCommit(order.getId());
        return order;
    }

    public Order findByOrderNo(String orderNo) {
        return orderMapper.selectOne(Wrappers.<Order>lambdaQuery().eq(Order::getOrderNo, orderNo));
    }
}

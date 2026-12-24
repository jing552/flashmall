package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.cart.entity.CartItem;
import com.flashmall.cart.mapper.CartItemMapper;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.order.dto.CreateOrderRequest;
import com.flashmall.order.dto.OrderItemRequest;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.order.vo.OrderView;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.InventoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

    private static final DateTimeFormatter NO_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final BigDecimal ZERO_AMOUNT = new BigDecimal("0.00");

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ProductMapper productMapper;
    private final InventoryMapper inventoryMapper;
    private final CartItemMapper cartItemMapper;
    private final OrderQueryService orderQueryService;
    private final OrderTimeoutPublisher orderTimeoutPublisher;

    public OrderService(OrderMapper orderMapper, OrderItemMapper orderItemMapper, ProductMapper productMapper,
                        InventoryMapper inventoryMapper, CartItemMapper cartItemMapper,
                        OrderQueryService orderQueryService, OrderTimeoutPublisher orderTimeoutPublisher) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.productMapper = productMapper;
        this.inventoryMapper = inventoryMapper;
        this.cartItemMapper = cartItemMapper;
        this.orderQueryService = orderQueryService;
        this.orderTimeoutPublisher = orderTimeoutPublisher;
    }

    @Transactional
    public OrderView create(Long userId, CreateOrderRequest request) {
        Map<Long, Integer> quantities = new TreeMap<>();
        for (OrderItemRequest item : request.items()) {
            if (quantities.putIfAbsent(item.productId(), item.quantity()) != null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "下单商品不能重复");
            }
        }
        Map<Long, Product> products = productMapper.selectByIds(quantities.keySet()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        LocalDateTime now = LocalDateTime.now();
        List<OrderItem> items = new ArrayList<>();
        BigDecimal totalAmount = ZERO_AMOUNT;
        for (Map.Entry<Long, Integer> entry : quantities.entrySet()) {
            Long productId = entry.getKey();
            int quantity = entry.getValue();
            Product product = products.get(productId);
            if (product == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在: " + productId);
            }
            if (!ProductStatus.ON_SALE.name().equals(product.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "商品已下架: " + product.getName());
            }
            BigDecimal subtotal = product.getPrice()
                    .multiply(BigDecimal.valueOf(quantity))
                    .setScale(2, RoundingMode.HALF_UP);
            totalAmount = totalAmount.add(subtotal);

            OrderItem item = new OrderItem();
            item.setProductId(productId);
            item.setProductName(product.getName());
            item.setImageUrl(product.getImageUrl() == null ? "" : product.getImageUrl());
            item.setUnitPrice(product.getPrice());
            item.setQuantity(quantity);
            item.setSubtotal(subtotal);
            item.setCreatedAt(now);
            items.add(item);
        }

        Order order = new Order();
        order.setOrderNo(generateNo("FM"));
        order.setUserId(userId);
        order.setStatus(OrderStatus.PENDING_PAYMENT.name());
        order.setTotalAmount(totalAmount);
        order.setReceiverName(request.receiverName().trim());
        order.setReceiverPhone(request.receiverPhone().trim());
        order.setReceiverAddress(request.receiverAddress().trim());
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderMapper.insert(order);

        for (OrderItem item : items) {
            int deducted = inventoryMapper.deductStock(item.getProductId(), item.getQuantity());
            if (deducted == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, "商品库存不足: " + item.getProductName());
            }
            item.setOrderId(order.getId());
            orderItemMapper.insert(item);
        }

        cartItemMapper.delete(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId)
                .in(CartItem::getProductId, quantities.keySet()));

        orderTimeoutPublisher.publishAfterCommit(order.getId());
        return orderQueryService.toView(orderMapper.selectById(order.getId()));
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
        return orderQueryService.toView(orderMapper.selectById(orderId));
    }

    private static String generateNo(String prefix) {
        return prefix + LocalDateTime.now().format(NO_FORMATTER)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }
}

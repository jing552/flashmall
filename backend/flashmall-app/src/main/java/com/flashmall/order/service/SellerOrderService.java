package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.vo.SellerOrderItemView;
import com.flashmall.order.vo.SellerOrderStatsView;
import com.flashmall.order.vo.SellerOrderView;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.ProductMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SellerOrderService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ProductMapper productMapper;

    public SellerOrderService(OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                              ProductMapper productMapper) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.productMapper = productMapper;
    }

    @Transactional(readOnly = true)
    public PageResult<SellerOrderView> pageForShop(Long shopId, long page, long size,
                                                   String status, String keyword) {
        OrderStatus statusFilter = status == null || status.isBlank() ? null : OrderStatus.parse(status);
        Map<Long, List<OrderItem>> ownItemsByOrder = ownItemsByOrder(shopId);
        if (ownItemsByOrder.isEmpty()) {
            return new PageResult<>(List.of(), 0, page, size);
        }
        List<Long> orderIds = new ArrayList<>(ownItemsByOrder.keySet());
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Set<Long> nameMatchedOrderIds = normalizedKeyword.isEmpty()
                ? Set.of()
                : ownItemsByOrder.entrySet().stream()
                        .filter(entry -> entry.getValue().stream()
                                .anyMatch(item -> containsIgnoreCase(item.getProductName(), normalizedKeyword)))
                        .map(Map.Entry::getKey)
                        .collect(Collectors.toSet());
        LambdaQueryWrapper<Order> query = Wrappers.<Order>lambdaQuery()
                .in(Order::getId, orderIds)
                .eq(statusFilter != null, Order::getStatus, statusFilter == null ? null : statusFilter.name())
                .and(!normalizedKeyword.isEmpty(), wrapper -> {
                    wrapper.like(Order::getOrderNo, normalizedKeyword);
                    if (!nameMatchedOrderIds.isEmpty()) {
                        wrapper.or().in(Order::getId, nameMatchedOrderIds);
                    }
                })
                .orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId);
        Page<Order> result = orderMapper.selectPage(new Page<>(page, size), query);
        List<SellerOrderView> views = result.getRecords().stream()
                .map(order -> toView(order, ownItemsByOrder.getOrDefault(order.getId(), List.of())))
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional(readOnly = true)
    public SellerOrderStatsView statsForShop(Long shopId) {
        Map<Long, List<OrderItem>> ownItemsByOrder = ownItemsByOrder(shopId);
        if (ownItemsByOrder.isEmpty()) {
            return new SellerOrderStatsView(0, 0, 0, 0, 0, 0, ZERO, ZERO);
        }
        List<Order> orders = orderMapper.selectByIds(ownItemsByOrder.keySet());
        long pendingPayment = 0;
        long pendingShipment = 0;
        long shipped = 0;
        long completed = 0;
        long cancelled = 0;
        BigDecimal totalSales = ZERO;
        BigDecimal todaySales = ZERO;
        LocalDateTime todayStart = LocalDate.now(ZONE).atStartOfDay();
        for (Order order : orders) {
            switch (order.getStatus()) {
                case "PENDING_PAYMENT" -> pendingPayment++;
                case "PAID" -> pendingShipment++;
                case "SHIPPED" -> shipped++;
                case "COMPLETED" -> completed++;
                case "CANCELLED" -> cancelled++;
                default -> {
                }
            }
            if (OrderStatus.PAID.name().equals(order.getStatus())
                    || OrderStatus.SHIPPED.name().equals(order.getStatus())
                    || OrderStatus.COMPLETED.name().equals(order.getStatus())) {
                BigDecimal ownAmount = ownAmount(ownItemsByOrder.getOrDefault(order.getId(), List.of()));
                totalSales = totalSales.add(ownAmount);
                if (order.getPaidAt() != null && !order.getPaidAt().isBefore(todayStart)) {
                    todaySales = todaySales.add(ownAmount);
                }
            }
        }
        return new SellerOrderStatsView(orders.size(), pendingPayment, pendingShipment, shipped,
                completed, cancelled, totalSales, todaySales);
    }

    private Map<Long, List<OrderItem>> ownItemsByOrder(Long shopId) {
        List<Product> products = productMapper.selectList(Wrappers.<Product>lambdaQuery()
                .select(Product::getId)
                .eq(Product::getShopId, shopId));
        if (products.isEmpty()) {
            return Map.of();
        }
        List<Long> productIds = products.stream().map(Product::getId).toList();
        return orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                        .in(OrderItem::getProductId, productIds)
                        .orderByAsc(OrderItem::getId))
                .stream()
                .collect(Collectors.groupingBy(OrderItem::getOrderId));
    }

    private static SellerOrderView toView(Order order, List<OrderItem> items) {
        List<SellerOrderItemView> itemViews = items.stream()
                .map(item -> new SellerOrderItemView(
                        item.getId(),
                        item.getProductId(),
                        item.getSkuId(),
                        item.getProductName(),
                        item.getSkuName() == null ? "" : item.getSkuName(),
                        item.getImageUrl(),
                        item.getUnitPrice(),
                        item.getQuantity() == null ? 0 : item.getQuantity(),
                        item.getSubtotal()))
                .toList();
        int ownQuantity = items.stream()
                .mapToInt(item -> item.getQuantity() == null ? 0 : item.getQuantity())
                .sum();
        return new SellerOrderView(
                order.getId(),
                order.getOrderNo(),
                order.getStatus(),
                ownAmount(items),
                ownQuantity,
                order.getCreatedAt(),
                order.getPaidAt(),
                order.getShippedAt(),
                order.getCompletedAt(),
                order.getCancelledAt(),
                itemViews);
    }

    private static BigDecimal ownAmount(List<OrderItem> items) {
        return items.stream()
                .map(OrderItem::getSubtotal)
                .filter(java.util.Objects::nonNull)
                .reduce(ZERO, BigDecimal::add);
    }

    private static boolean containsIgnoreCase(String text, String keyword) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT));
    }
}

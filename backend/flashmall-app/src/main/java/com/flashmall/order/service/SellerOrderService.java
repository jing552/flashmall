package com.flashmall.order.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import com.flashmall.order.vo.SellerOrderItemView;
import com.flashmall.order.vo.SellerOrderStatsView;
import com.flashmall.order.vo.SellerOrderView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SellerOrderService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final OrderSubOrderMapper orderSubOrderMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderService orderService;
    private final NotificationService notificationService;

    public SellerOrderService(OrderSubOrderMapper orderSubOrderMapper, OrderMapper orderMapper,
                              OrderItemMapper orderItemMapper, OrderService orderService,
                              NotificationService notificationService) {
        this.orderSubOrderMapper = orderSubOrderMapper;
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderService = orderService;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public PageResult<SellerOrderView> pageForShop(Long shopId, long page, long size,
                                                   String status, String keyword) {
        String statusFilter = null;
        if (status != null && !status.isBlank()) {
            statusFilter = OrderStatus.parse(status).name();
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Page<OrderSubOrder> result = orderSubOrderMapper.selectPageForShop(new Page<>(page, size),
                shopId, statusFilter, normalizedKeyword);
        List<SellerOrderView> views = toViews(result.getRecords());
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, String> exportForShop(Long shopId, String status, String keyword) {
        String statusFilter = null;
        if (status != null && !status.isBlank()) {
            statusFilter = OrderStatus.parse(status).name();
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        List<SellerOrderView> views = toViews(orderSubOrderMapper.selectForShopExport(
                shopId, statusFilter, normalizedKeyword, 5000));
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("发货单号,订单号,状态,收货人,收货电话,收货地址,商品明细,商品件数,原价,优惠金额,本店实收,已退款,净额,支付时间,发货时间,物流公司,物流单号,完成时间,创建时间\r\n");
        for (SellerOrderView view : views) {
            String items = view.items().stream()
                    .map(item -> {
                        String sku = item.skuName() == null || item.skuName().isBlank()
                                || "默认规格".equals(item.skuName()) ? "" : "（" + item.skuName() + "）";
                        return item.productName() + sku + "×" + item.quantity();
                    })
                    .collect(Collectors.joining("；"));
            csv.append(String.join(",",
                    field(view.subOrderNo()),
                    field(view.orderNo()),
                    field(statusLabel(view.status())),
                    field(view.receiverName()),
                    field(view.receiverPhone()),
                    field(view.receiverAddress()),
                    field(items),
                    field(String.valueOf(view.ownQuantity())),
                    field(money(view.originalAmount())),
                    field(money(view.discountAmount())),
                    field(money(view.ownAmount())),
                    field(money(view.refundedAmount())),
                    field(money(view.netAmount())),
                    field(time(view.paidAt())),
                    field(time(view.shippedAt())),
                    field(view.logisticsCompany()),
                    field(view.logisticsNo()),
                    field(time(view.completedAt())),
                    field(time(view.createdAt())))).append("\r\n");
        }
        String filename = "seller-orders-" + LocalDateTime.now(ZONE)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        java.util.Map<String, String> result = new java.util.LinkedHashMap<>();
        result.put("filename", filename);
        result.put("content", csv.toString());
        return result;
    }

    private static String field(String value) {
        String text = value == null ? "" : value;
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    private static String money(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static String time(LocalDateTime value) {
        return value == null ? "" : value.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private static String statusLabel(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case "PENDING_PAYMENT" -> "待支付";
            case "PAID" -> "待发货";
            case "SHIPPED" -> "已发货";
            case "COMPLETED" -> "已完成";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    @Transactional(readOnly = true)
    public SellerOrderStatsView statsForShop(Long shopId) {
        List<OrderSubOrder> subOrders = orderSubOrderMapper.selectList(Wrappers.<OrderSubOrder>lambdaQuery()
                .eq(OrderSubOrder::getShopId, shopId));
        long pendingPayment = 0;
        long pendingShipment = 0;
        long shipped = 0;
        long completed = 0;
        long cancelled = 0;
        BigDecimal totalSales = ZERO;
        BigDecimal todaySales = ZERO;
        BigDecimal totalRefund = ZERO;
        BigDecimal grossSales = ZERO;
        LocalDateTime todayStart = LocalDate.now(ZONE).atStartOfDay();
        for (OrderSubOrder subOrder : subOrders) {
            switch (subOrder.getStatus()) {
                case "PENDING_PAYMENT" -> pendingPayment++;
                case "PAID" -> pendingShipment++;
                case "SHIPPED" -> shipped++;
                case "COMPLETED" -> completed++;
                case "CANCELLED" -> cancelled++;
                default -> {
                }
            }
            boolean activeSale = OrderStatus.PAID.name().equals(subOrder.getStatus())
                    || OrderStatus.SHIPPED.name().equals(subOrder.getStatus())
                    || OrderStatus.COMPLETED.name().equals(subOrder.getStatus());
            BigDecimal gross = subOrder.getTotalAmount() == null ? ZERO : subOrder.getTotalAmount();
            BigDecimal refund = subOrder.getRefundedAmount() == null ? ZERO : subOrder.getRefundedAmount();
            if (activeSale || refund.signum() > 0) {
                totalRefund = totalRefund.add(refund);
                grossSales = grossSales.add(gross);
                BigDecimal net = gross.subtract(refund).max(ZERO);
                if (activeSale) {
                    totalSales = totalSales.add(net);
                    if (subOrder.getPaidAt() != null && !subOrder.getPaidAt().isBefore(todayStart)) {
                        todaySales = todaySales.add(net);
                    }
                }
            }
        }
        BigDecimal refundRate = grossSales.signum() <= 0 ? ZERO
                : totalRefund.multiply(BigDecimal.valueOf(100))
                        .divide(grossSales, 2, java.math.RoundingMode.HALF_UP);
        return new SellerOrderStatsView(subOrders.size(), pendingPayment, pendingShipment, shipped,
                completed, cancelled, totalSales, todaySales, totalRefund, refundRate);
    }

    @Transactional
    public SellerOrderView ship(Long shopId, Long subOrderId, String logisticsCompany, String logisticsNo) {
        OrderSubOrder subOrder = orderSubOrderMapper.selectById(subOrderId);
        if (subOrder == null || !shopId.equals(subOrder.getShopId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "发货单不存在");
        }
        if (OrderStatus.SHIPPED.name().equals(subOrder.getStatus())
                || OrderStatus.COMPLETED.name().equals(subOrder.getStatus())) {
            return toView(subOrder);
        }
        if (subOrder.getRefundedAmount() != null && subOrder.getTotalAmount() != null
                && subOrder.getRefundedAmount().compareTo(subOrder.getTotalAmount()) >= 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该发货单已全额退款，无需发货");
        }
        if (!OrderStatus.PAID.name().equals(subOrder.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已支付订单可发货");
        }
        String company = logisticsCompany == null ? "" : logisticsCompany.trim();
        String no = logisticsNo == null ? "" : logisticsNo.trim();
        LocalDateTime now = LocalDateTime.now();
        int updated = orderSubOrderMapper.update(null, Wrappers.<OrderSubOrder>lambdaUpdate()
                .eq(OrderSubOrder::getId, subOrderId)
                .eq(OrderSubOrder::getShopId, shopId)
                .eq(OrderSubOrder::getStatus, OrderStatus.PAID.name())
                .set(OrderSubOrder::getStatus, OrderStatus.SHIPPED.name())
                .set(OrderSubOrder::getShippedAt, now)
                .set(OrderSubOrder::getLogisticsCompany, company)
                .set(OrderSubOrder::getLogisticsNo, no)
                .set(OrderSubOrder::getUpdatedAt, now));
        if (updated == 0) {
            OrderSubOrder current = orderSubOrderMapper.selectById(subOrderId);
            if (current != null && OrderStatus.SHIPPED.name().equals(current.getStatus())) {
                return toView(current);
            }
            throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }
        Order order = orderMapper.selectById(subOrder.getOrderId());
        orderService.syncParentStatus(subOrder.getOrderId(), now);
        if (order != null) {
            notificationService.notifySubOrderShipped(order.getUserId(), order.getId(), order.getOrderNo(),
                    subOrder.getShopName(), subOrder.getSubOrderNo(), subOrder.getId(), company, no);
        }
        return toView(orderSubOrderMapper.selectById(subOrderId));
    }

    private List<SellerOrderView> toViews(List<OrderSubOrder> subOrders) {
        if (subOrders.isEmpty()) {
            return List.of();
        }
        Set<Long> orderIds = subOrders.stream().map(OrderSubOrder::getOrderId).collect(Collectors.toSet());
        Map<Long, Order> ordersById = orderMapper.selectByIds(orderIds).stream()
                .collect(Collectors.toMap(Order::getId, Function.identity(), (left, right) -> left));
        List<Long> subOrderIds = subOrders.stream().map(OrderSubOrder::getId).toList();
        Map<Long, List<OrderItem>> itemsBySubOrder = orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                        .in(OrderItem::getSubOrderId, subOrderIds)
                        .orderByAsc(OrderItem::getId))
                .stream()
                .collect(Collectors.groupingBy(OrderItem::getSubOrderId));
        List<SellerOrderView> views = new ArrayList<>(subOrders.size());
        for (OrderSubOrder subOrder : subOrders) {
            Order order = ordersById.get(subOrder.getOrderId());
            if (order == null) {
                continue;
            }
            views.add(toView(subOrder, order, itemsBySubOrder.getOrDefault(subOrder.getId(), List.of())));
        }
        return views;
    }

    private SellerOrderView toView(OrderSubOrder subOrder) {
        Order order = orderMapper.selectById(subOrder.getOrderId());
        List<OrderItem> items = orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                .eq(OrderItem::getSubOrderId, subOrder.getId())
                .orderByAsc(OrderItem::getId));
        return toView(subOrder, order, items);
    }

    private static SellerOrderView toView(OrderSubOrder subOrder, Order order, List<OrderItem> items) {
        List<SellerOrderItemView> itemViews = items.stream()
                .map(item -> {
                    int quantity = item.getQuantity() == null ? 0 : item.getQuantity();
                    int refundedQuantity = item.getRefundedQuantity() == null ? 0 : item.getRefundedQuantity();
                    return new SellerOrderItemView(
                            item.getId(),
                            item.getProductId(),
                            item.getSkuId(),
                            item.getProductName(),
                            item.getSkuName() == null ? "" : item.getSkuName(),
                            item.getImageUrl(),
                            item.getUnitPrice(),
                            quantity,
                            item.getSubtotal(),
                            refundedQuantity,
                            Math.max(0, quantity - refundedQuantity));
                })
                .toList();
        int ownQuantity = items.stream()
                .mapToInt(item -> item.getQuantity() == null ? 0 : item.getQuantity())
                .sum();
        BigDecimal ownAmount = subOrder.getTotalAmount() == null ? ZERO : subOrder.getTotalAmount();
        BigDecimal refundedAmount = subOrder.getRefundedAmount() == null ? ZERO : subOrder.getRefundedAmount();
        return new SellerOrderView(
                subOrder.getId(),
                subOrder.getSubOrderNo(),
                order.getId(),
                order.getOrderNo(),
                subOrder.getStatus(),
                subOrder.getOriginalAmount(),
                subOrder.getDiscountAmount(),
                ownAmount,
                refundedAmount,
                ownAmount.subtract(refundedAmount).max(ZERO),
                ownQuantity,
                order.getReceiverName(),
                order.getReceiverPhone(),
                order.getReceiverAddress(),
                subOrder.getCreatedAt(),
                subOrder.getPaidAt(),
                subOrder.getShippedAt(),
                subOrder.getLogisticsCompany() == null ? "" : subOrder.getLogisticsCompany(),
                subOrder.getLogisticsNo() == null ? "" : subOrder.getLogisticsNo(),
                subOrder.getCompletedAt(),
                subOrder.getCancelledAt(),
                itemViews);
    }
}

package com.flashmall.aftersale.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.aftersale.dto.ApplyReturnRequest;
import com.flashmall.aftersale.dto.RejectReturnRequest;
import com.flashmall.aftersale.dto.ShipReturnRequest;
import com.flashmall.aftersale.entity.OrderReturn;
import com.flashmall.aftersale.enums.OrderReturnStatus;
import com.flashmall.aftersale.enums.OrderReturnType;
import com.flashmall.aftersale.mapper.OrderReturnMapper;
import com.flashmall.aftersale.vo.OrderReturnView;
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
import com.flashmall.order.service.OrderService;
import com.flashmall.points.service.PointsService;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.product.service.ProductCacheService;
import com.flashmall.product.service.ProductSkuService;
import com.flashmall.product.service.StockService;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderReturnService {

    private static final DateTimeFormatter NO_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final Pattern EVIDENCE_URL = Pattern.compile("^/api/uploads/evidence/[A-Za-z0-9._-]+$");
    private static final List<String> ACTIVE_STATUSES = List.of(
            OrderReturnStatus.PENDING_REVIEW.name(),
            OrderReturnStatus.APPROVED.name(),
            OrderReturnStatus.RETURNING.name(),
            OrderReturnStatus.COMPLETED.name());

    private final OrderReturnMapper returnMapper;
    private final OrderMapper orderMapper;
    private final OrderSubOrderMapper subOrderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ProductMapper productMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductSkuService skuService;
    private final StockService stockService;
    private final ProductCacheService productCacheService;
    private final PointsService pointsService;
    private final ShopMapper shopMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final ReturnReasonService returnReasonService;
    private final OrderService orderService;
    private final MeterRegistry meterRegistry;

    public OrderReturnService(OrderReturnMapper returnMapper, OrderMapper orderMapper,
                              OrderSubOrderMapper subOrderMapper, OrderItemMapper orderItemMapper,
                              ProductMapper productMapper, ProductSkuMapper skuMapper,
                              ProductSkuService skuService, StockService stockService,
                              ProductCacheService productCacheService, PointsService pointsService,
                              ShopMapper shopMapper, UserMapper userMapper,
                              NotificationService notificationService,
                              ReturnReasonService returnReasonService, OrderService orderService,
                              MeterRegistry meterRegistry) {
        this.returnMapper = returnMapper;
        this.orderMapper = orderMapper;
        this.subOrderMapper = subOrderMapper;
        this.orderItemMapper = orderItemMapper;
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.skuService = skuService;
        this.stockService = stockService;
        this.productCacheService = productCacheService;
        this.pointsService = pointsService;
        this.shopMapper = shopMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
        this.returnReasonService = returnReasonService;
        this.orderService = orderService;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public OrderReturnView apply(Long userId, Long orderId, Long itemId, ApplyReturnRequest request) {
        Order order = orderMapper.selectByIdForUpdate(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        OrderItem item = orderItemMapper.selectByIdForUpdate(itemId);
        if (item == null || !item.getOrderId().equals(orderId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单商品不存在");
        }
        if (item.getSubOrderId() == null) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前商品暂不支持退货");
        }
        OrderSubOrder subOrder = subOrderMapper.selectById(item.getSubOrderId());
        if (subOrder == null || !subOrder.getOrderId().equals(orderId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "发货单不存在");
        }
        OrderReturnType returnType = OrderReturnType.parseOrDefault(request.returnType());
        boolean refundOnly = returnType == OrderReturnType.REFUND_ONLY;
        if (refundOnly) {
            if (!OrderStatus.PAID.name().equals(subOrder.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "仅未发货订单可申请仅退款");
            }
        } else if (!OrderStatus.SHIPPED.name().equals(subOrder.getStatus())
                && !OrderStatus.COMPLETED.name().equals(subOrder.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已发货或已完成订单的商品可申请退货");
        }
        String reason = request.reason().trim();
        if (!returnReasonService.isEnabledLabel(reason)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择有效的退货原因");
        }
        List<String> evidenceImages = normalizeEvidence(request.evidenceImages());
        List<OrderReturn> itemReturns = returnMapper.selectByItemIdForUpdate(itemId);
        int occupiedQuantity = itemReturns.stream()
                .filter(ret -> ACTIVE_STATUSES.contains(ret.getStatus()))
                .mapToInt(ret -> ret.getQuantity() == null ? 0 : ret.getQuantity())
                .sum();
        int availableQuantity = (item.getQuantity() == null ? 0 : item.getQuantity()) - occupiedQuantity;
        if (availableQuantity <= 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该商品已全部申请退货，无法重复申请");
        }
        if (request.quantity() > availableQuantity) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "申请退货数量超过可退数量，最多还可退 " + availableQuantity + " 件");
        }
        BigDecimal alreadyRefunded = sumCompletedRefund(itemReturns);
        BigDecimal itemPaid = itemPaidAmount(subOrder, item);
        BigDecimal estimate = finalRefundAmount(itemPaid, item.getQuantity(), request.quantity(),
                completedQuantity(itemReturns), alreadyRefunded);

        LocalDateTime now = LocalDateTime.now();
        OrderReturn orderReturn = new OrderReturn();
        orderReturn.setReturnNo(generateNo());
        orderReturn.setOrderId(order.getId());
        orderReturn.setOrderNo(order.getOrderNo());
        orderReturn.setSubOrderId(subOrder.getId());
        orderReturn.setSubOrderNo(subOrder.getSubOrderNo());
        orderReturn.setShopId(subOrder.getShopId());
        orderReturn.setShopName(subOrder.getShopName());
        orderReturn.setUserId(userId);
        orderReturn.setOrderItemId(item.getId());
        orderReturn.setProductId(item.getProductId());
        orderReturn.setSkuId(item.getSkuId());
        orderReturn.setProductName(item.getProductName());
        orderReturn.setSkuName(item.getSkuName() == null ? "" : item.getSkuName());
        orderReturn.setImageUrl(item.getImageUrl() == null ? "" : item.getImageUrl());
        orderReturn.setQuantity(request.quantity());
        orderReturn.setRefundAmount(estimate);
        orderReturn.setStatus(OrderReturnStatus.PENDING_REVIEW.name());
        orderReturn.setReturnType(returnType.name());
        Shop shop = shopMapper.selectById(subOrder.getShopId());
        orderReturn.setReturnAddress(refundOnly || shop == null ? "" : normalize(shop.getReturnAddress()));
        orderReturn.setAutoClosed(false);
        orderReturn.setReason(reason);
        orderReturn.setDescription(normalize(request.description()));
        orderReturn.setEvidenceImages(String.join("\n", evidenceImages));
        orderReturn.setRejectReason("");
        orderReturn.setReturnLogisticsCompany("");
        orderReturn.setReturnLogisticsNo("");
        orderReturn.setPointsDeducted(0);
        orderReturn.setCreatedAt(now);
        orderReturn.setUpdatedAt(now);
        returnMapper.insert(orderReturn);
        notifyShopSeller(subOrder.getShopId(), shopEntity -> notificationService.notifyReturnApplied(
                shopEntity.getSellerUserId(), shopEntity.getName(), orderReturn.getReturnNo(),
                order.getOrderNo(), returnType.name(), orderReturn.getId()));
        meterRegistry.counter("flashmall.returns.events", "action", "applied", "type", returnType.name())
                .increment();
        return toViews(List.of(orderReturn)).get(0);
    }

    @Transactional(readOnly = true)
    public PageResult<OrderReturnView> pageForUser(Long userId, long page, long size, String status) {
        LambdaQueryWrapper<OrderReturn> query = Wrappers.<OrderReturn>lambdaQuery()
                .eq(OrderReturn::getUserId, userId)
                .eq(status != null && !status.isBlank(), OrderReturn::getStatus, parseStatus(status))
                .orderByDesc(OrderReturn::getCreatedAt)
                .orderByDesc(OrderReturn::getId);
        return page(page, size, query);
    }

    @Transactional(readOnly = true)
    public PageResult<OrderReturnView> pageForShop(Long shopId, long page, long size,
                                                   String status, String keyword) {
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        LambdaQueryWrapper<OrderReturn> query = Wrappers.<OrderReturn>lambdaQuery()
                .eq(OrderReturn::getShopId, shopId)
                .eq(status != null && !status.isBlank(), OrderReturn::getStatus, parseStatus(status))
                .and(!normalizedKeyword.isEmpty(), wrapper -> wrapper
                        .like(OrderReturn::getReturnNo, normalizedKeyword)
                        .or().like(OrderReturn::getOrderNo, normalizedKeyword)
                        .or().like(OrderReturn::getProductName, normalizedKeyword))
                .orderByDesc(OrderReturn::getCreatedAt)
                .orderByDesc(OrderReturn::getId);
        return page(page, size, query);
    }

    @Transactional(readOnly = true)
    public PageResult<OrderReturnView> pageForAdmin(long page, long size, String status,
                                                    Long shopId, String keyword) {
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        LambdaQueryWrapper<OrderReturn> query = Wrappers.<OrderReturn>lambdaQuery()
                .eq(shopId != null, OrderReturn::getShopId, shopId)
                .eq(status != null && !status.isBlank(), OrderReturn::getStatus, parseStatus(status))
                .and(!normalizedKeyword.isEmpty(), wrapper -> wrapper
                        .like(OrderReturn::getReturnNo, normalizedKeyword)
                        .or().like(OrderReturn::getOrderNo, normalizedKeyword)
                        .or().like(OrderReturn::getProductName, normalizedKeyword)
                        .or().like(OrderReturn::getShopName, normalizedKeyword))
                .orderByDesc(OrderReturn::getCreatedAt)
                .orderByDesc(OrderReturn::getId);
        return page(page, size, query);
    }

    @Transactional(readOnly = true)
    public OrderReturnView getOwned(Long userId, Long id) {
        OrderReturn orderReturn = returnMapper.selectById(id);
        if (orderReturn == null || !orderReturn.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        return toViews(List.of(orderReturn)).get(0);
    }

    @Transactional(readOnly = true)
    public OrderReturnView getForShop(Long shopId, Long id) {
        OrderReturn orderReturn = requireShopReturn(shopId, id, false);
        return toViews(List.of(orderReturn)).get(0);
    }

    @Transactional(readOnly = true)
    public OrderReturnView getForAdmin(Long id) {
        OrderReturn orderReturn = returnMapper.selectById(id);
        if (orderReturn == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        return toViews(List.of(orderReturn)).get(0);
    }

    @Transactional
    public OrderReturnView cancel(Long userId, Long id) {
        OrderReturn orderReturn = returnMapper.selectByIdForUpdate(id);
        if (orderReturn == null || !orderReturn.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        if (OrderReturnStatus.CANCELLED.name().equals(orderReturn.getStatus())) {
            return toViews(List.of(orderReturn)).get(0);
        }
        if (!OrderReturnStatus.PENDING_REVIEW.name().equals(orderReturn.getStatus())
                && !OrderReturnStatus.APPROVED.name().equals(orderReturn.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前退货申请状态不可取消");
        }
        LocalDateTime now = LocalDateTime.now();
        orderReturn.setStatus(OrderReturnStatus.CANCELLED.name());
        orderReturn.setAutoClosed(false);
        orderReturn.setCancelledAt(now);
        orderReturn.setUpdatedAt(now);
        returnMapper.updateById(orderReturn);
        meterRegistry.counter("flashmall.returns.events", "action", "cancelled",
                "type", typeOf(orderReturn)).increment();
        return toViews(List.of(orderReturn)).get(0);
    }

    @Transactional
    public OrderReturnView shipBack(Long userId, Long id, ShipReturnRequest request) {
        OrderReturn orderReturn = returnMapper.selectByIdForUpdate(id);
        if (orderReturn == null || !orderReturn.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        if (OrderReturnType.isRefundOnly(orderReturn.getReturnType())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅退款申请无需填写退货物流");
        }
        if (!OrderReturnStatus.APPROVED.name().equals(orderReturn.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅审核通过的退货申请可填写退货物流");
        }
        LocalDateTime now = LocalDateTime.now();
        orderReturn.setStatus(OrderReturnStatus.RETURNING.name());
        orderReturn.setReturnLogisticsCompany(request.logisticsCompany().trim());
        orderReturn.setReturnLogisticsNo(request.logisticsNo().trim());
        orderReturn.setReturnedAt(now);
        orderReturn.setUpdatedAt(now);
        returnMapper.updateById(orderReturn);
        notifyShopSeller(orderReturn.getShopId(), shop -> notificationService.notifyReturnShipped(
                shop.getSellerUserId(), orderReturn.getReturnNo(),
                orderReturn.getReturnLogisticsCompany(), orderReturn.getReturnLogisticsNo(), orderReturn.getId()));
        meterRegistry.counter("flashmall.returns.events", "action", "shipped",
                "type", typeOf(orderReturn)).increment();
        return toViews(List.of(orderReturn)).get(0);
    }

    @Transactional
    public OrderReturnView approve(Long shopId, Long id) {
        OrderReturn snapshot = requireShopReturn(shopId, id, false);
        if (OrderReturnType.isRefundOnly(snapshot.getReturnType())) {
            return approveRefundOnly(shopId, id);
        }
        OrderReturn orderReturn = requireShopReturn(shopId, id, true);
        if (OrderReturnStatus.APPROVED.name().equals(orderReturn.getStatus())) {
            return toViews(List.of(orderReturn)).get(0);
        }
        if (!OrderReturnStatus.PENDING_REVIEW.name().equals(orderReturn.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前退货申请状态不可审核");
        }
        LocalDateTime now = LocalDateTime.now();
        orderReturn.setStatus(OrderReturnStatus.APPROVED.name());
        orderReturn.setReviewedAt(now);
        if (normalize(orderReturn.getReturnAddress()).isEmpty()) {
            Shop shop = shopMapper.selectById(orderReturn.getShopId());
            if (shop != null && !normalize(shop.getReturnAddress()).isEmpty()) {
                orderReturn.setReturnAddress(normalize(shop.getReturnAddress()));
            }
        }
        orderReturn.setUpdatedAt(now);
        returnMapper.updateById(orderReturn);
        notificationService.notifyReturnApproved(orderReturn.getUserId(), orderReturn.getOrderId(),
                orderReturn.getReturnNo(), orderReturn.getId());
        meterRegistry.counter("flashmall.returns.events", "action", "approved",
                "type", typeOf(orderReturn)).increment();
        return toViews(List.of(orderReturn)).get(0);
    }

    private OrderReturnView approveRefundOnly(Long shopId, Long id) {
        OrderReturn snapshot = requireShopReturn(shopId, id, false);
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        OrderItem item = orderItemMapper.selectByIdForUpdate(snapshot.getOrderItemId());
        OrderSubOrder subOrder = subOrderMapper.selectByIdForUpdate(snapshot.getSubOrderId());
        OrderReturn orderReturn = returnMapper.selectByIdForUpdate(id);
        if (orderReturn == null || !orderReturn.getShopId().equals(shopId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        if (OrderReturnStatus.COMPLETED.name().equals(orderReturn.getStatus())) {
            return toViews(List.of(orderReturn)).get(0);
        }
        if (!OrderReturnStatus.PENDING_REVIEW.name().equals(orderReturn.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前退货申请状态不可审核");
        }
        if (order == null || item == null || subOrder == null) {
            throw new BusinessException(ErrorCode.CONFLICT, "订单信息已变化，请刷新后重试");
        }
        if (!OrderStatus.PAID.name().equals(subOrder.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "订单已发货，无法继续仅退款，请拒绝后由买家申请退货退款");
        }
        LocalDateTime now = LocalDateTime.now();
        orderReturn.setReviewedAt(now);
        return completeRefundLocked(orderReturn, order, subOrder, item, now);
    }

    @Transactional
    public OrderReturnView reject(Long shopId, Long id, RejectReturnRequest request) {
        OrderReturn orderReturn = requireShopReturn(shopId, id, true);
        String reason = request.reason().trim();
        if (OrderReturnStatus.REJECTED.name().equals(orderReturn.getStatus())) {
            return toViews(List.of(orderReturn)).get(0);
        }
        if (!OrderReturnStatus.PENDING_REVIEW.name().equals(orderReturn.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前退货申请状态不可审核");
        }
        LocalDateTime now = LocalDateTime.now();
        orderReturn.setStatus(OrderReturnStatus.REJECTED.name());
        orderReturn.setRejectReason(reason);
        orderReturn.setReviewedAt(now);
        orderReturn.setRejectedAt(now);
        orderReturn.setUpdatedAt(now);
        returnMapper.updateById(orderReturn);
        notificationService.notifyReturnRejected(orderReturn.getUserId(), orderReturn.getOrderId(),
                orderReturn.getReturnNo(), reason, orderReturn.getId());
        meterRegistry.counter("flashmall.returns.events", "action", "rejected",
                "type", typeOf(orderReturn)).increment();
        return toViews(List.of(orderReturn)).get(0);
    }

    @Transactional
    public OrderReturnView receive(Long shopId, Long id) {
        OrderReturn snapshot = returnMapper.selectById(id);
        if (snapshot == null || !snapshot.getShopId().equals(shopId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        OrderItem item = orderItemMapper.selectByIdForUpdate(snapshot.getOrderItemId());
        OrderReturn orderReturn = returnMapper.selectByIdForUpdate(id);
        if (orderReturn == null || !orderReturn.getShopId().equals(shopId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        if (OrderReturnStatus.COMPLETED.name().equals(orderReturn.getStatus())) {
            return toViews(List.of(orderReturn)).get(0);
        }
        if (!OrderReturnStatus.RETURNING.name().equals(orderReturn.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅买家已寄回的退货申请可确认收货退款");
        }
        OrderSubOrder subOrder = subOrderMapper.selectById(orderReturn.getSubOrderId());
        if (order == null || subOrder == null || item == null) {
            throw new BusinessException(ErrorCode.CONFLICT, "订单信息已变化，请刷新后重试");
        }
        return completeRefundLocked(orderReturn, order, subOrder, item, LocalDateTime.now());
    }

    @Transactional
    public int closeExpiredPendingReviews(LocalDateTime cutoff) {
        List<OrderReturn> candidates = returnMapper.selectList(Wrappers.<OrderReturn>lambdaQuery()
                .eq(OrderReturn::getStatus, OrderReturnStatus.PENDING_REVIEW.name())
                .lt(OrderReturn::getCreatedAt, cutoff)
                .orderByAsc(OrderReturn::getId));
        int closed = 0;
        LocalDateTime now = LocalDateTime.now();
        for (OrderReturn candidate : candidates) {
            OrderReturn orderReturn = returnMapper.selectByIdForUpdate(candidate.getId());
            if (orderReturn == null
                    || !OrderReturnStatus.PENDING_REVIEW.name().equals(orderReturn.getStatus())
                    || orderReturn.getCreatedAt() == null
                    || !orderReturn.getCreatedAt().isBefore(cutoff)) {
                continue;
            }
            orderReturn.setStatus(OrderReturnStatus.CANCELLED.name());
            orderReturn.setAutoClosed(true);
            orderReturn.setCancelledAt(now);
            orderReturn.setUpdatedAt(now);
            returnMapper.updateById(orderReturn);
            notificationService.notifyReturnAutoClosed(orderReturn.getUserId(), orderReturn.getReturnNo(),
                    OrderReturnType.isRefundOnly(orderReturn.getReturnType()), orderReturn.getId());
            meterRegistry.counter("flashmall.returns.events", "action", "auto_closed",
                    "type", typeOf(orderReturn)).increment();
            closed++;
        }
        return closed;
    }

    @Transactional
    public int autoReceiveOverdueReturns(LocalDateTime cutoff) {
        List<OrderReturn> candidates = returnMapper.selectList(Wrappers.<OrderReturn>lambdaQuery()
                .eq(OrderReturn::getStatus, OrderReturnStatus.RETURNING.name())
                .lt(OrderReturn::getReturnedAt, cutoff)
                .orderByAsc(OrderReturn::getId));
        int completed = 0;
        for (OrderReturn candidate : candidates) {
            OrderReturn snapshot = returnMapper.selectById(candidate.getId());
            if (snapshot == null) {
                continue;
            }
            Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
            OrderItem item = orderItemMapper.selectByIdForUpdate(snapshot.getOrderItemId());
            OrderReturn orderReturn = returnMapper.selectByIdForUpdate(candidate.getId());
            if (orderReturn == null
                    || !OrderReturnStatus.RETURNING.name().equals(orderReturn.getStatus())
                    || orderReturn.getReturnedAt() == null
                    || !orderReturn.getReturnedAt().isBefore(cutoff)) {
                continue;
            }
            OrderSubOrder subOrder = subOrderMapper.selectById(orderReturn.getSubOrderId());
            if (order == null || subOrder == null || item == null) {
                continue;
            }
            completeRefundLocked(orderReturn, order, subOrder, item, LocalDateTime.now());
            completed++;
        }
        return completed;
    }

    private OrderReturnView completeRefundLocked(OrderReturn orderReturn, Order order,
                                                 OrderSubOrder subOrder, OrderItem item,
                                                 LocalDateTime now) {
        List<OrderReturn> itemReturns = returnMapper.selectByItemIdForUpdate(item.getId());
        itemReturns.removeIf(ret -> !OrderReturnStatus.COMPLETED.name().equals(ret.getStatus()));
        int completedQtyBefore = completedQuantity(itemReturns);
        BigDecimal alreadyRefunded = sumCompletedRefund(itemReturns);
        BigDecimal itemPaid = itemPaidAmount(subOrder, item);
        BigDecimal finalRefund = finalRefundAmount(itemPaid, item.getQuantity(),
                orderReturn.getQuantity(), completedQtyBefore, alreadyRefunded);
        boolean refundOnly = OrderReturnType.isRefundOnly(orderReturn.getReturnType());

        orderMapper.addRefundedAmount(order.getId(), finalRefund);
        subOrderMapper.addRefundedAmount(subOrder.getId(), finalRefund);
        orderItemMapper.addRefundedQuantity(item.getId(), orderReturn.getQuantity());

        int restored = skuMapper.restoreStock(item.getSkuId(), orderReturn.getQuantity());
        if (restored == 0) {
            throw new IllegalStateException("SKU missing while completing return " + orderReturn.getId());
        }
        skuService.syncInventory(item.getProductId());
        stockService.increaseAfterCommit(item.getSkuId(), orderReturn.getQuantity());
        productMapper.decreaseSales(item.getProductId(), orderReturn.getQuantity());
        productCacheService.bumpProductVersion();

        int pointsDeducted = deductRefundPoints(order, orderReturn, finalRefund);
        orderReturn.setRefundAmount(finalRefund);
        orderReturn.setPointsDeducted(pointsDeducted);
        orderReturn.setStatus(OrderReturnStatus.COMPLETED.name());
        orderReturn.setCompletedAt(now);
        orderReturn.setUpdatedAt(now);
        returnMapper.updateById(orderReturn);
        if (refundOnly && OrderStatus.PAID.name().equals(subOrder.getStatus())) {
            cancelSubOrderIfFullyRefunded(order, subOrder, now);
        }
        notificationService.notifyReturnCompleted(order.getUserId(), orderReturn.getReturnNo(), finalRefund,
                orderReturn.getId(), refundOnly);
        meterRegistry.counter("flashmall.returns.events", "action", "completed",
                "type", typeOf(orderReturn)).increment();
        meterRegistry.counter("flashmall.returns.refunded_amount", "type", typeOf(orderReturn))
                .increment(finalRefund.doubleValue());
        return toViews(List.of(orderReturn)).get(0);
    }

    private void cancelSubOrderIfFullyRefunded(Order order, OrderSubOrder subOrder, LocalDateTime now) {
        List<OrderItem> subItems = orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                .eq(OrderItem::getSubOrderId, subOrder.getId()));
        boolean allRefunded = !subItems.isEmpty() && subItems.stream().allMatch(item ->
                (item.getRefundedQuantity() == null ? 0 : item.getRefundedQuantity())
                        >= (item.getQuantity() == null ? 0 : item.getQuantity()));
        if (!allRefunded) {
            return;
        }
        subOrderMapper.update(null, Wrappers.<OrderSubOrder>lambdaUpdate()
                .eq(OrderSubOrder::getId, subOrder.getId())
                .eq(OrderSubOrder::getStatus, OrderStatus.PAID.name())
                .set(OrderSubOrder::getStatus, OrderStatus.CANCELLED.name())
                .set(OrderSubOrder::getCancelledAt, now)
                .set(OrderSubOrder::getUpdatedAt, now));
        orderService.syncParentStatus(order.getId(), now);
    }

    private int deductRefundPoints(Order order, OrderReturn orderReturn, BigDecimal finalRefund) {
        int totalAwarded = pointsService.orderRewardPoints(order.getUserId(), order.getId());
        if (totalAwarded <= 0 || order.getTotalAmount() == null || order.getTotalAmount().signum() <= 0) {
            return 0;
        }
        BigDecimal alreadyOrderRefunded = order.getRefundedAmount() == null ? ZERO : order.getRefundedAmount();
        BigDecimal cumulativeRefunded = alreadyOrderRefunded.add(finalRefund).min(order.getTotalAmount());
        int targetTotalDeduct = BigDecimal.valueOf(totalAwarded)
                .multiply(cumulativeRefunded)
                .divide(order.getTotalAmount(), 0, RoundingMode.FLOOR)
                .min(BigDecimal.valueOf(totalAwarded))
                .intValue();
        int alreadyDeducted = returnMapper.selectCompletedByOrderIdForUpdate(order.getId()).stream()
                .mapToInt(ret -> ret.getPointsDeducted() == null ? 0 : ret.getPointsDeducted())
                .sum();
        int pointsToDeduct = Math.max(0, targetTotalDeduct - alreadyDeducted);
        if (pointsToDeduct <= 0) {
            return 0;
        }
        return pointsService.deductOrderRefundPoints(order.getUserId(), orderReturn.getId(), pointsToDeduct,
                "售后退款扣回积分：退货单 " + orderReturn.getReturnNo() + "（订单 " + order.getOrderNo() + "）");
    }

    private OrderReturn requireShopReturn(Long shopId, Long id, boolean forUpdate) {
        OrderReturn orderReturn = forUpdate ? returnMapper.selectByIdForUpdate(id)
                : returnMapper.selectById(id);
        if (orderReturn == null || !orderReturn.getShopId().equals(shopId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "退货申请不存在");
        }
        return orderReturn;
    }

    private void notifyShopSeller(Long shopId, java.util.function.Consumer<Shop> action) {
        Shop shop = shopMapper.selectById(shopId);
        if (shop != null && shop.getSellerUserId() != null) {
            action.accept(shop);
        }
    }

    private PageResult<OrderReturnView> page(long page, long size, LambdaQueryWrapper<OrderReturn> query) {
        Page<OrderReturn> result = returnMapper.selectPage(new Page<>(page, size), query);
        return new PageResult<>(toViews(result.getRecords()), result.getTotal(), page, size);
    }

    private List<OrderReturnView> toViews(List<OrderReturn> returns) {
        if (returns.isEmpty()) {
            return List.of();
        }
        Set<Long> orderIds = returns.stream().map(OrderReturn::getOrderId).collect(Collectors.toSet());
        Map<Long, Order> ordersById = orderMapper.selectByIds(orderIds).stream()
                .collect(Collectors.toMap(Order::getId, java.util.function.Function.identity(),
                        (left, right) -> left));
        Set<Long> itemIds = returns.stream().map(OrderReturn::getOrderItemId).collect(Collectors.toSet());
        Map<Long, OrderItem> itemsById = orderItemMapper.selectByIds(itemIds).stream()
                .collect(Collectors.toMap(OrderItem::getId, java.util.function.Function.identity(),
                        (left, right) -> left));
        Set<Long> userIds = returns.stream().map(OrderReturn::getUserId).collect(Collectors.toSet());
        Map<Long, String> usernames = userMapper.selectByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, User::getUsername, (left, right) -> left));
        List<OrderReturnView> views = new ArrayList<>(returns.size());
        for (OrderReturn ret : returns) {
            Order order = ordersById.get(ret.getOrderId());
            OrderItem item = itemsById.get(ret.getOrderItemId());
            views.add(new OrderReturnView(
                    ret.getId(),
                    ret.getReturnNo(),
                    ret.getOrderId(),
                    ret.getOrderNo(),
                    ret.getSubOrderId(),
                    ret.getSubOrderNo(),
                    ret.getShopId(),
                    ret.getShopName(),
                    ret.getUserId(),
                    usernames.getOrDefault(ret.getUserId(), ""),
                    ret.getOrderItemId(),
                    ret.getProductId(),
                    ret.getSkuId(),
                    ret.getProductName(),
                    ret.getSkuName() == null ? "" : ret.getSkuName(),
                    ret.getImageUrl() == null ? "" : ret.getImageUrl(),
                    item == null || item.getQuantity() == null ? 0 : item.getQuantity(),
                    ret.getQuantity() == null ? 0 : ret.getQuantity(),
                    ret.getRefundAmount() == null ? ZERO : ret.getRefundAmount(),
                    ret.getStatus(),
                    typeOf(ret),
                    ret.getReturnAddress() == null ? "" : ret.getReturnAddress(),
                    Boolean.TRUE.equals(ret.getAutoClosed()),
                    ret.getReason(),
                    ret.getDescription() == null ? "" : ret.getDescription(),
                    parseEvidence(ret.getEvidenceImages()),
                    ret.getRejectReason() == null ? "" : ret.getRejectReason(),
                    ret.getReturnLogisticsCompany() == null ? "" : ret.getReturnLogisticsCompany(),
                    ret.getReturnLogisticsNo() == null ? "" : ret.getReturnLogisticsNo(),
                    ret.getPointsDeducted() == null ? 0 : ret.getPointsDeducted(),
                    order == null ? "" : order.getReceiverName(),
                    order == null ? "" : order.getReceiverPhone(),
                    order == null ? "" : order.getReceiverAddress(),
                    ret.getReviewedAt(),
                    ret.getRejectedAt(),
                    ret.getReturnedAt(),
                    ret.getCompletedAt(),
                    ret.getCancelledAt(),
                    ret.getCreatedAt(),
                    ret.getUpdatedAt()));
        }
        return views;
    }

    private static String parseStatus(String status) {
        return status == null || status.isBlank() ? null : OrderReturnStatus.parse(status).name();
    }

    private static int completedQuantity(List<OrderReturn> returns) {
        return returns.stream()
                .filter(ret -> OrderReturnStatus.COMPLETED.name().equals(ret.getStatus()))
                .mapToInt(ret -> ret.getQuantity() == null ? 0 : ret.getQuantity())
                .sum();
    }

    private static BigDecimal sumCompletedRefund(List<OrderReturn> returns) {
        return returns.stream()
                .filter(ret -> OrderReturnStatus.COMPLETED.name().equals(ret.getStatus()))
                .map(OrderReturn::getRefundAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal itemPaidAmount(OrderSubOrder subOrder, OrderItem targetItem) {
        List<OrderItem> items = orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                .eq(OrderItem::getSubOrderId, subOrder.getId())
                .orderByAsc(OrderItem::getId));
        Map<Long, BigDecimal> discounts = allocateDiscounts(items,
                subOrder.getDiscountAmount() == null ? ZERO : subOrder.getDiscountAmount());
        BigDecimal subtotal = targetItem.getSubtotal() == null ? ZERO : targetItem.getSubtotal();
        BigDecimal discount = discounts.getOrDefault(targetItem.getId(), ZERO);
        return subtotal.subtract(discount).max(ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal finalRefundAmount(BigDecimal itemPaidTotal, int orderQuantity,
                                                int returnQuantity, int completedQuantityBefore,
                                                BigDecimal alreadyRefunded) {
        BigDecimal remaining = itemPaidTotal.subtract(alreadyRefunded).max(ZERO)
                .setScale(2, RoundingMode.HALF_UP);
        if (orderQuantity <= 0) {
            return ZERO;
        }
        if (completedQuantityBefore + returnQuantity >= orderQuantity) {
            return remaining;
        }
        BigDecimal proportional = itemPaidTotal
                .multiply(BigDecimal.valueOf(returnQuantity))
                .divide(BigDecimal.valueOf(orderQuantity), 2, RoundingMode.HALF_UP);
        return proportional.min(remaining).max(ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Splits a sub-order's coupon discount across its items by subtotal using cent-level
     * largest-remainder rounding, matching the sub-order total exactly.
     */
    private static Map<Long, BigDecimal> allocateDiscounts(List<OrderItem> items, BigDecimal totalDiscount) {
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        for (OrderItem item : items) {
            result.put(item.getId(), ZERO);
        }
        if (items.isEmpty() || totalDiscount == null || totalDiscount.signum() <= 0) {
            return result;
        }
        BigInteger originalCents = items.stream()
                .map(item -> item.getSubtotal() == null ? BigDecimal.ZERO : item.getSubtotal())
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .movePointRight(2).setScale(0, RoundingMode.HALF_UP).toBigIntegerExact();
        if (originalCents.signum() <= 0) {
            return result;
        }
        BigInteger discountCents = totalDiscount.movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP).toBigIntegerExact().min(originalCents);
        Map<Long, BigInteger> itemCents = new LinkedHashMap<>();
        for (OrderItem item : items) {
            BigDecimal subtotal = item.getSubtotal() == null ? ZERO : item.getSubtotal();
            itemCents.put(item.getId(), subtotal.movePointRight(2)
                    .setScale(0, RoundingMode.HALF_UP).toBigIntegerExact());
        }
        Map<Long, Long> baseByItem = new HashMap<>();
        Map<Long, BigInteger> remainderByItem = new HashMap<>();
        BigInteger allocated = BigInteger.ZERO;
        for (OrderItem item : items) {
            BigInteger cents = itemCents.get(item.getId());
            BigInteger numerator = discountCents.multiply(cents);
            BigInteger[] qr = numerator.divideAndRemainder(originalCents);
            long base = Math.min(qr[0].longValueExact(), cents.longValueExact());
            baseByItem.put(item.getId(), base);
            remainderByItem.put(item.getId(), qr[1]);
            allocated = allocated.add(BigInteger.valueOf(base));
        }
        long leftover = discountCents.subtract(allocated).longValueExact();
        List<Long> order = new ArrayList<>(itemCents.keySet());
        order.sort((left, right) -> remainderByItem.get(right).compareTo(remainderByItem.get(left)));
        while (leftover > 0) {
            boolean progressed = false;
            for (Long itemId : order) {
                if (leftover == 0) {
                    break;
                }
                long capacity = itemCents.get(itemId).longValueExact() - baseByItem.get(itemId);
                if (capacity > 0) {
                    baseByItem.put(itemId, baseByItem.get(itemId) + 1);
                    leftover--;
                    progressed = true;
                }
            }
            if (!progressed) {
                break;
            }
        }
        for (Map.Entry<Long, Long> entry : baseByItem.entrySet()) {
            result.put(entry.getKey(), BigDecimal.valueOf(entry.getValue(), 2));
        }
        return result;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    private static String typeOf(OrderReturn returnEntity) {
        return returnEntity.getReturnType() == null || returnEntity.getReturnType().isBlank()
                ? OrderReturnType.RETURN_REFUND.name() : returnEntity.getReturnType();
    }

    private static List<String> normalizeEvidence(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String value : values) {
            String url = normalize(value);
            if (url.isEmpty()) {
                continue;
            }
            if (!EVIDENCE_URL.matcher(url).matches()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "凭证图片链接无效，请重新上传");
            }
            result.add(url);
        }
        if (result.size() > 3) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "凭证图片最多上传 3 张");
        }
        return result;
    }

    private static List<String> parseEvidence(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split("\\R"))
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .toList();
    }

    private static String generateNo() {
        return "RT" + LocalDateTime.now().format(NO_FORMATTER)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }
}

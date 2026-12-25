package com.flashmall.order.service;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.order.dto.CreateOrderRequest;
import com.flashmall.order.dto.OrderItemRequest;
import com.flashmall.order.mq.OrderCreateItem;
import com.flashmall.order.mq.OrderCreateMessage;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.service.OrderSubmissionTracker.CreateOrderState;
import com.flashmall.order.service.OrderSubmissionTracker.IdempotencyAcquisition;
import com.flashmall.order.service.OrderSubmissionTracker.IdempotencyState;
import com.flashmall.order.vo.CreateOrderResponse;
import com.flashmall.order.vo.OrderView;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.service.StockService;
import com.flashmall.product.service.StockService.ReserveOutcome;
import com.flashmall.seckill.entity.SeckillActivity;
import com.flashmall.seckill.service.SeckillService;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Fast order submission path: validate against product snapshots, reserve stock atomically in
 * Redis, publish a create-order message to RabbitMQ and return immediately. Persistence happens in
 * {@link OrderPersistenceService} via {@code OrderCreateConsumer}.
 */
@Service
public class OrderSubmissionService {

    private static final Logger log = LoggerFactory.getLogger(OrderSubmissionService.class);
    private static final DateTimeFormatter NO_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final BigDecimal ZERO_AMOUNT = new BigDecimal("0.00");
    private static final String STATUS_CREATING = "CREATING";

    private final ProductMapper productMapper;
    private final OrderQueryService orderQueryService;
    private final StockService stockService;
    private final OrderSubmissionTracker submissionTracker;
    private final OrderCreatePublisher orderCreatePublisher;
    private final MeterRegistry meterRegistry;
    private final ShopMapper shopMapper;
    private final CouponService couponService;
    private final SeckillService seckillService;

    public OrderSubmissionService(ProductMapper productMapper, OrderQueryService orderQueryService,
                                  StockService stockService, OrderSubmissionTracker submissionTracker,
                                  OrderCreatePublisher orderCreatePublisher, MeterRegistry meterRegistry,
                                  ShopMapper shopMapper, CouponService couponService,
                                  SeckillService seckillService) {
        this.productMapper = productMapper;
        this.orderQueryService = orderQueryService;
        this.stockService = stockService;
        this.submissionTracker = submissionTracker;
        this.orderCreatePublisher = orderCreatePublisher;
        this.meterRegistry = meterRegistry;
        this.shopMapper = shopMapper;
        this.couponService = couponService;
        this.seckillService = seckillService;
    }

    public CreateOrderResponse submit(Long userId, CreateOrderRequest request, String rawIdempotencyKey) {
        String idempotencyKey = normalizeIdempotencyKey(rawIdempotencyKey);
        TreeMap<Long, Integer> quantities = collectQuantities(request.items());
        String orderNo = generateNo("FM");
        String token = UUID.randomUUID().toString();

        if (idempotencyKey != null) {
            IdempotencyAcquisition acquisition;
            try {
                acquisition = submissionTracker.acquire(userId, idempotencyKey, token, orderNo);
            } catch (RuntimeException ex) {
                log.error("Failed to acquire idempotency key: {}", ex.getMessage());
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "下单服务暂时不可用，请稍后重试");
            }
            if (!acquisition.acquired()) {
                if (acquisition.state() == IdempotencyState.DONE) {
                    return replayPersistedOrder(userId, acquisition.orderId());
                }
                return resolveExistingSubmission(userId, acquisition.orderNo(), false);
            }
        }

        CouponService.ReservedCoupon couponUsage = null;
        SeckillService.SeckillReservation seckillUsage = null;
        try {
            SeckillActivity seckillActivity = null;
            Long seckillProductId = null;
            BigDecimal seckillPrice = null;
            int seckillQuantity = 0;
            if (request.seckillId() != null) {
                if (quantities.size() != 1) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                            "秒杀订单一次只能购买一件秒杀商品，请重新选择");
                }
                Map.Entry<Long, Integer> entry = quantities.firstEntry();
                seckillActivity = seckillService.requireActiveForSubmit(
                        request.seckillId(), entry.getKey(), entry.getValue());
                seckillProductId = entry.getKey();
                seckillPrice = seckillActivity.getSeckillPrice();
                seckillQuantity = entry.getValue();
            }
            OrderSnapshot snapshot = buildSnapshot(userId, quantities, seckillProductId, seckillPrice);
            BigDecimal originalAmount = snapshot.totalAmount();
            if (seckillActivity != null) {
                seckillUsage = seckillService.reserveForOrder(userId, seckillActivity, seckillQuantity, orderNo);
            }
            if (request.userCouponId() != null) {
                couponUsage = couponService.reserveForOrder(userId, request.userCouponId(),
                        originalAmount, orderNo);
            }
            BigDecimal discountAmount = couponUsage == null ? ZERO_AMOUNT : couponUsage.discountAmount();
            BigDecimal payableAmount = originalAmount.subtract(discountAmount)
                    .max(ZERO_AMOUNT)
                    .setScale(2, RoundingMode.HALF_UP);
            submissionTracker.initSubmission(orderNo, userId);
            ReserveOutcome outcome = stockService.reserve(quantities);
            if (outcome.status() == ReserveOutcome.Status.INSUFFICIENT) {
                String productName = snapshot.productNames()
                        .getOrDefault(outcome.failedProductId(), null);
                String message = productName == null
                        ? "部分商品库存不足，请调整购买数量后再试"
                        : "「" + productName + "」库存不足，请调整购买数量后再试";
                throw new BusinessException(ErrorCode.CONFLICT, message);
            }
            if (outcome.status() == ReserveOutcome.Status.UNAVAILABLE) {
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "库存服务暂时不可用，请稍后重试");
            }
            OrderCreateMessage message = new OrderCreateMessage(
                    orderNo,
                    userId,
                    snapshot.items(),
                    originalAmount,
                    discountAmount,
                    payableAmount,
                    couponUsage == null ? "" : couponUsage.couponName(),
                    couponUsage == null ? null : couponUsage.userCouponId(),
                    seckillUsage == null ? null : seckillUsage.activityId(),
                    seckillUsage == null ? "" : seckillUsage.activityName(),
                    request.receiverName().trim(),
                    request.receiverPhone().trim(),
                    request.receiverAddress().trim(),
                    LocalDateTime.now(),
                    idempotencyKey,
                    idempotencyKey == null ? null : token);
            try {
                orderCreatePublisher.publish(message);
            } catch (RuntimeException ex) {
                stockService.compensate(quantities);
                log.error("Failed to publish order create message, orderNo={}: {}", orderNo, ex.getMessage());
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "下单服务繁忙，请稍后重试");
            }
            recordSubmitted("accepted");
            return new CreateOrderResponse(null, orderNo, STATUS_CREATING);
        } catch (RuntimeException ex) {
            if (couponUsage != null) {
                try {
                    couponService.releaseByOrderNo(orderNo);
                } catch (RuntimeException couponEx) {
                    log.warn("Failed to release coupon for orderNo={}: {}", orderNo, couponEx.getMessage());
                }
            }
            if (seckillUsage != null) {
                try {
                    seckillService.releaseByOrderNo(orderNo);
                } catch (RuntimeException seckillEx) {
                    log.warn("Failed to release seckill quota for orderNo={}: {}", orderNo, seckillEx.getMessage());
                }
            }
            safeDeleteState(orderNo);
            if (idempotencyKey != null) {
                submissionTracker.releaseIdempotency(userId, idempotencyKey, token, orderNo);
            }
            recordSubmitted("rejected");
            if (ex instanceof BusinessException) {
                throw ex;
            }
            log.error("Order submission failed unexpectedly, orderNo={}", orderNo, ex);
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "下单服务暂时不可用，请稍后重试");
        }
    }

    public CreateOrderResponse getSubmission(Long userId, String orderNo) {
        return resolveExistingSubmission(userId, orderNo, true);
    }

    private CreateOrderResponse resolveExistingSubmission(Long userId, String orderNo, boolean strict) {
        CreateOrderState state;
        try {
            state = orderNo == null ? null : submissionTracker.getState(orderNo);
        } catch (RuntimeException ex) {
            log.error("Failed to read submission state for {}: {}", orderNo, ex.getMessage());
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "订单状态查询失败，请稍后重试");
        }
        if (state == null || !userId.equals(state.userId())) {
            if (strict) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
            }
            return new CreateOrderResponse(null, orderNo, STATUS_CREATING);
        }
        if (OrderSubmissionTracker.STATUS_CREATED.equals(state.status())) {
            return replayPersistedOrder(userId, state.orderId());
        }
        if (OrderSubmissionTracker.STATUS_FAILED.equals(state.status())) {
            String message = state.message() == null || state.message().isBlank()
                    ? "下单失败，请稍后重试"
                    : state.message();
            throw new BusinessException(ErrorCode.CONFLICT, message);
        }
        return new CreateOrderResponse(null, orderNo, STATUS_CREATING);
    }

    private CreateOrderResponse replayPersistedOrder(Long userId, Long orderId) {
        OrderView view = orderQueryService.getOwnedView(userId, orderId);
        return new CreateOrderResponse(view.id(), view.orderNo(), view.status());
    }

    private OrderSnapshot buildSnapshot(Long userId, TreeMap<Long, Integer> quantities,
                                        Long seckillProductId, BigDecimal seckillPrice) {
        Map<Long, Product> products = productMapper.selectByIds(quantities.keySet()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        assertNotOwnProducts(userId, products);
        List<OrderCreateItem> items = new ArrayList<>();
        Map<Long, String> productNames = new HashMap<>();
        BigDecimal totalAmount = ZERO_AMOUNT;
        for (Map.Entry<Long, Integer> entry : quantities.entrySet()) {
            Long productId = entry.getKey();
            int quantity = entry.getValue();
            Product product = products.get(productId);
            if (product == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "商品信息已更新，请刷新后重试");
            }
            if (!ProductStatus.ON_SALE.name().equals(product.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "「" + product.getName() + "」已下架，请选择其他商品");
            }
            BigDecimal unitPrice = productId.equals(seckillProductId) && seckillPrice != null
                    ? seckillPrice
                    : product.getPrice();
            BigDecimal subtotal = unitPrice
                    .multiply(BigDecimal.valueOf(quantity))
                    .setScale(2, RoundingMode.HALF_UP);
            totalAmount = totalAmount.add(subtotal);
            items.add(new OrderCreateItem(
                    productId,
                    product.getName(),
                    product.getImageUrl() == null ? "" : product.getImageUrl(),
                    unitPrice,
                    quantity,
                    subtotal));
            productNames.put(productId, product.getName());
        }
        return new OrderSnapshot(items, productNames, totalAmount);
    }

    private void assertNotOwnProducts(Long userId, Map<Long, Product> products) {
        Set<Long> shopIds = products.values().stream()
                .map(Product::getShopId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (shopIds.isEmpty()) {
            return;
        }
        boolean ownsProduct = shopMapper.selectByIds(shopIds).stream()
                .map(Shop::getSellerUserId)
                .anyMatch(ownerId -> userId != null && userId.equals(ownerId));
        if (ownsProduct) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能购买自己店铺的商品，请移除后再下单");
        }
    }

    private static TreeMap<Long, Integer> collectQuantities(List<OrderItemRequest> items) {
        TreeMap<Long, Integer> quantities = new TreeMap<>();
        for (OrderItemRequest item : items) {
            if (quantities.putIfAbsent(item.productId(), item.quantity()) != null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "同一商品请合并购买数量后再下单");
            }
        }
        return quantities;
    }

    private static String normalizeIdempotencyKey(String raw) {
        if (raw == null) {
            return null;
        }
        String key = raw.trim();
        if (key.isEmpty()) {
            return null;
        }
        if (key.length() > 64 || !key.matches("[A-Za-z0-9_-]+")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "幂等键格式不正确（最多 64 位字母、数字、下划线或连字符）");
        }
        return key;
    }

    private void safeDeleteState(String orderNo) {
        try {
            submissionTracker.deleteState(orderNo);
        } catch (RuntimeException ex) {
            log.warn("Failed to clean up submission state, orderNo={}: {}", orderNo, ex.getMessage());
        }
    }

    private void recordSubmitted(String result) {
        try {
            meterRegistry.counter("flashmall.orders.submitted", "result", result).increment();
        } catch (RuntimeException ignored) {
            // metrics must never affect submission outcome
        }
    }

    private static String generateNo(String prefix) {
        return prefix + LocalDateTime.now().format(NO_FORMATTER)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }

    private record OrderSnapshot(List<OrderCreateItem> items, Map<Long, String> productNames,
                                 BigDecimal totalAmount) {
    }
}

package com.flashmall.order.service;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.order.dto.CreateOrderRequest;
import com.flashmall.order.mq.OrderCreateCoupon;
import com.flashmall.order.mq.OrderCreateItem;
import com.flashmall.order.mq.OrderCreateMessage;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderCreateShopDiscount;
import com.flashmall.order.service.OrderSubmissionTracker.CreateOrderState;
import com.flashmall.order.service.OrderSubmissionTracker.IdempotencyAcquisition;
import com.flashmall.order.service.OrderSubmissionTracker.IdempotencyState;
import com.flashmall.order.vo.CreateOrderResponse;
import com.flashmall.order.vo.OrderView;
import com.flashmall.product.entity.Product;
import com.flashmall.product.entity.ProductSku;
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
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Fast order submission path: validate product/SKU snapshots, reserve SKU stock atomically in
 * Redis, publish a create-order message to RabbitMQ and return immediately. Persistence happens in
 * {@link OrderPersistenceService} via {@code OrderCreateConsumer}.
 */
@Service
public class OrderSubmissionService {

    private static final Logger log = LoggerFactory.getLogger(OrderSubmissionService.class);
    private static final DateTimeFormatter NO_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final BigDecimal ZERO_AMOUNT = new BigDecimal("0.00");
    private static final String STATUS_CREATING = "CREATING";

    private final OrderQueryService orderQueryService;
    private final StockService stockService;
    private final OrderSubmissionTracker submissionTracker;
    private final OrderCreatePublisher orderCreatePublisher;
    private final MeterRegistry meterRegistry;
    private final CouponService couponService;
    private final SeckillService seckillService;
    private final CheckoutLineResolver checkoutLineResolver;
    private final ShopMapper shopMapper;

    public OrderSubmissionService(OrderQueryService orderQueryService, StockService stockService,
                                  OrderSubmissionTracker submissionTracker,
                                  OrderCreatePublisher orderCreatePublisher, MeterRegistry meterRegistry,
                                  CouponService couponService, SeckillService seckillService,
                                  CheckoutLineResolver checkoutLineResolver, ShopMapper shopMapper) {
        this.orderQueryService = orderQueryService;
        this.stockService = stockService;
        this.submissionTracker = submissionTracker;
        this.orderCreatePublisher = orderCreatePublisher;
        this.meterRegistry = meterRegistry;
        this.couponService = couponService;
        this.seckillService = seckillService;
        this.checkoutLineResolver = checkoutLineResolver;
        this.shopMapper = shopMapper;
    }

    public CreateOrderResponse submit(Long userId, CreateOrderRequest request, String rawIdempotencyKey) {
        String idempotencyKey = normalizeIdempotencyKey(rawIdempotencyKey);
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

        CouponService.ReservedOrderCoupons couponUsage = null;
        SeckillService.SeckillReservation seckillUsage = null;
        try {
            submissionTracker.initSubmission(orderNo, userId, idempotencyKey,
                    idempotencyKey == null ? null : token);
            SeckillActivity seckillActivity = null;
            int seckillQuantity = 0;

            List<CheckoutLineResolver.Item> items = request.items().stream()
                    .map(item -> new CheckoutLineResolver.Item(
                            item.productId(), item.skuId(), item.quantity()))
                    .toList();
            CheckoutLineResolver.ResolvedCheckout resolved =
                    checkoutLineResolver.resolve(userId, items, request.seckillId());
            List<CheckoutLineResolver.ResolvedLine> lines = resolved.lines();
            seckillActivity = resolved.seckillActivity();
            OrderSnapshot snapshot = buildSnapshot(lines);
            BigDecimal originalAmount = snapshot.totalAmount();
            if (seckillActivity != null) {
                seckillQuantity = lines.get(0).quantity();
                seckillUsage = seckillService.reserveForOrder(userId, seckillActivity, seckillQuantity, orderNo);
            }
            List<CouponService.ShopCouponSelection> couponSelections =
                    resolveCouponSelections(request, lines);
            if (!couponSelections.isEmpty()) {
                List<CouponService.OrderItemContext> couponItems = new ArrayList<>();
                for (CheckoutLineResolver.ResolvedLine line : lines) {
                    Product product = line.product();
                    couponItems.add(new CouponService.OrderItemContext(
                            product.getId(), product.getCategoryId(), product.getShopId(), line.subtotal()));
                }
                couponUsage = couponService.reserveForOrder(
                        userId, couponSelections, couponItems, seckillActivity != null, orderNo);
            }
            BigDecimal discountAmount = couponUsage == null ? ZERO_AMOUNT : couponUsage.totalDiscount();
            BigDecimal payableAmount = originalAmount.subtract(discountAmount)
                    .max(ZERO_AMOUNT)
                    .setScale(2, RoundingMode.HALF_UP);
            ReserveOutcome outcome = stockService.reserve(snapshot.quantities());
            if (outcome.status() == ReserveOutcome.Status.INSUFFICIENT) {
                String displayName = snapshot.displayNames()
                        .getOrDefault(outcome.failedSkuId(), null);
                String message = displayName == null
                        ? "部分商品库存不足，请调整购买数量后再试"
                        : "「" + displayName + "」库存不足，请调整购买数量后再试";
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
                    couponUsage == null ? "" : couponUsage.namesText(),
                    couponUsage == null ? null : couponUsage.primaryUserCouponId(),
                    couponUsage == null ? List.of() : couponUsage.coupons().stream()
                            .map(c -> new OrderCreateCoupon(c.userCouponId(), c.couponId(),
                                    c.couponName(), c.discountAmount()))
                            .toList(),
                    seckillUsage == null ? null : seckillUsage.activityId(),
                    seckillUsage == null ? "" : seckillUsage.activityName(),
                    request.receiverName().trim(),
                    request.receiverPhone().trim(),
                    request.receiverAddress().trim(),
                    LocalDateTime.now(),
                    idempotencyKey,
                    idempotencyKey == null ? null : token,
                    couponUsage == null ? List.of() : couponUsage.shops().stream()
                            .map(shop -> new OrderCreateShopDiscount(shop.shopId(), shop.totalDiscount()))
                            .toList());
            try {
                orderCreatePublisher.publish(message);
            } catch (RuntimeException ex) {
                stockService.compensate(snapshot.quantities());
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

    private static List<CouponService.ShopCouponSelection> resolveCouponSelections(
            CreateOrderRequest request, List<CheckoutLineResolver.ResolvedLine> lines) {
        java.util.LinkedHashSet<Long> legacyIds = new java.util.LinkedHashSet<>();
        if (request.userCouponId() != null) {
            legacyIds.add(request.userCouponId());
        }
        if (request.userCouponIds() != null) {
            for (Long id : request.userCouponIds()) {
                if (id != null) {
                    legacyIds.add(id);
                }
            }
        }
        List<CouponService.ShopCouponSelection> shopSelections = request.shopCoupons() == null ? List.of()
                : request.shopCoupons().stream()
                        .map(selection -> new CouponService.ShopCouponSelection(
                                selection.shopId(), selection.userCouponIds()))
                        .toList();
        boolean hasShopSelections = !shopSelections.isEmpty();
        if (hasShopSelections && !legacyIds.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请按店铺选择优惠券，请勿同时提交整单优惠券");
        }
        if (hasShopSelections) {
            return shopSelections;
        }
        if (legacyIds.size() > CouponService.MAX_STACKABLE_COUPONS) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "每单最多叠加使用 3 张可叠加优惠券，请减少选择");
        }
        if (legacyIds.isEmpty()) {
            return List.of();
        }
        java.util.Set<Long> shopIds = new java.util.LinkedHashSet<>();
        for (CheckoutLineResolver.ResolvedLine line : lines) {
            shopIds.add(line.product().getShopId());
        }
        if (shopIds.size() != 1) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "多店铺订单请按店铺分别选择优惠券");
        }
        return List.of(new CouponService.ShopCouponSelection(
                shopIds.iterator().next(), new ArrayList<>(legacyIds)));
    }

    private OrderSnapshot buildSnapshot(List<CheckoutLineResolver.ResolvedLine> lines) {
        List<OrderCreateItem> items = new ArrayList<>();
        Map<Long, String> displayNames = new HashMap<>();
        TreeMap<Long, Integer> quantities = new TreeMap<>();
        BigDecimal totalAmount = ZERO_AMOUNT;
        Map<Long, String> shopNames = shopMapper.selectByIds(lines.stream()
                        .map(line -> line.product().getShopId())
                        .collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Shop::getId, Shop::getName, (left, right) -> left));
        for (CheckoutLineResolver.ResolvedLine line : lines) {
            Product product = line.product();
            ProductSku sku = line.sku();
            int quantity = line.quantity();
            BigDecimal unitPrice = line.unitPrice();
            BigDecimal subtotal = line.subtotal();
            totalAmount = totalAmount.add(subtotal);
            String imageUrl = sku.getImageUrl() != null && !sku.getImageUrl().isBlank()
                    ? sku.getImageUrl()
                    : (product.getImageUrl() == null ? "" : product.getImageUrl());
            String skuName = sku.getSpecSummary() == null ? "" : sku.getSpecSummary();
            items.add(new OrderCreateItem(
                    product.getId(),
                    sku.getId(),
                    product.getName(),
                    skuName,
                    imageUrl,
                    unitPrice,
                    quantity,
                    subtotal,
                    product.getShopId(),
                    shopNames.getOrDefault(product.getShopId(), "")));
            displayNames.put(sku.getId(), checkoutLineResolver.displayName(line));
            quantities.put(sku.getId(), quantity);
        }
        return new OrderSnapshot(items, displayNames, quantities, totalAmount);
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

    private record OrderSnapshot(List<OrderCreateItem> items, Map<Long, String> displayNames,
                                 TreeMap<Long, Integer> quantities, BigDecimal totalAmount) {
    }
}

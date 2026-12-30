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
import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderCouponMapper;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import com.flashmall.order.mq.OrderCreateCoupon;
import com.flashmall.order.mq.OrderCreateItem;
import com.flashmall.order.mq.OrderCreateMessage;
import com.flashmall.order.mq.OrderCreateShopDiscount;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.product.service.ProductSkuService;
import com.flashmall.seckill.service.SeckillService;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
    private final OrderSubOrderMapper orderSubOrderMapper;
    private final OrderCouponMapper orderCouponMapper;
    private final CartItemMapper cartItemMapper;
    private final ProductMapper productMapper;
    private final ProductSkuMapper skuMapper;
    private final ShopMapper shopMapper;
    private final ProductSkuService skuService;
    private final OrderTimeoutPublisher orderTimeoutPublisher;
    private final CouponService couponService;
    private final SeckillService seckillService;
    private final com.flashmall.product.service.LowStockAlertService lowStockAlertService;

    public OrderPersistenceService(OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                                   OrderSubOrderMapper orderSubOrderMapper,
                                   OrderCouponMapper orderCouponMapper, CartItemMapper cartItemMapper,
                                   ProductMapper productMapper, ProductSkuMapper skuMapper, ShopMapper shopMapper,
                                   ProductSkuService skuService,
                                   OrderTimeoutPublisher orderTimeoutPublisher, CouponService couponService,
                                   SeckillService seckillService,
                                   com.flashmall.product.service.LowStockAlertService lowStockAlertService) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderSubOrderMapper = orderSubOrderMapper;
        this.orderCouponMapper = orderCouponMapper;
        this.cartItemMapper = cartItemMapper;
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.shopMapper = shopMapper;
        this.skuService = skuService;
        this.orderTimeoutPublisher = orderTimeoutPublisher;
        this.couponService = couponService;
        this.seckillService = seckillService;
        this.lowStockAlertService = lowStockAlertService;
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

        List<ResolvedItem> resolvedItems = resolveItemShops(message.items());
        Map<Long, BigDecimal> shopOriginalAmounts = new LinkedHashMap<>();
        Map<Long, String> shopNames = new LinkedHashMap<>();
        BigDecimal itemOriginalTotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        for (ResolvedItem resolved : resolvedItems) {
            OrderCreateItem itemMessage = resolved.item();
            shopOriginalAmounts.merge(resolved.shopId(), itemMessage.subtotal(), BigDecimal::add);
            shopNames.putIfAbsent(resolved.shopId(), resolved.shopName());
            itemOriginalTotal = itemOriginalTotal.add(itemMessage.subtotal());
        }
        Map<Long, BigDecimal> shopDiscounts = resolveShopDiscounts(message.shopDiscounts(),
                shopOriginalAmounts, order.getDiscountAmount(), itemOriginalTotal);
        Map<Long, Long> subOrderIdsByShop = new LinkedHashMap<>();
        for (Map.Entry<Long, BigDecimal> entry : shopOriginalAmounts.entrySet()) {
            Long shopId = entry.getKey();
            BigDecimal original = entry.getValue().setScale(2, RoundingMode.HALF_UP);
            BigDecimal discount = shopDiscounts.getOrDefault(shopId, BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
            OrderSubOrder subOrder = new OrderSubOrder();
            subOrder.setOrderId(order.getId());
            subOrder.setSubOrderNo(message.orderNo() + "-S" + shopId);
            subOrder.setShopId(shopId);
            subOrder.setShopName(shopNames.get(shopId));
            subOrder.setStatus(OrderStatus.PENDING_PAYMENT.name());
            subOrder.setOriginalAmount(original);
            subOrder.setDiscountAmount(discount);
            subOrder.setTotalAmount(original.subtract(discount).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
            subOrder.setCreatedAt(createdAt);
            subOrder.setUpdatedAt(createdAt);
            orderSubOrderMapper.insert(subOrder);
            subOrderIdsByShop.put(shopId, subOrder.getId());
        }

        Set<Long> skuIds = new LinkedHashSet<>();
        Set<Long> productIds = new LinkedHashSet<>();
        for (ResolvedItem resolved : resolvedItems) {
            OrderCreateItem itemMessage = resolved.item();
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
            item.setSubOrderId(subOrderIdsByShop.get(resolved.shopId()));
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
        lowStockAlertService.checkSkus(skuIds);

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

    private List<ResolvedItem> resolveItemShops(List<OrderCreateItem> items) {
        List<ResolvedItem> resolved = new ArrayList<>(items.size());
        for (OrderCreateItem item : items) {
            Long shopId = item.shopId();
            String shopName = item.shopName();
            if (shopId == null || shopName == null || shopName.isBlank()) {
                Product product = productMapper.selectById(item.productId());
                if (product == null || product.getShopId() == null) {
                    throw new BusinessException(ErrorCode.CONFLICT, "商品店铺信息已变更，请重新下单");
                }
                shopId = product.getShopId();
                Shop shop = shopMapper.selectById(shopId);
                shopName = shop == null ? "" : shop.getName();
            }
            resolved.add(new ResolvedItem(item, shopId, shopName));
        }
        return resolved;
    }

    private static Map<Long, BigDecimal> resolveShopDiscounts(List<OrderCreateShopDiscount> provided,
                                                               Map<Long, BigDecimal> shopAmounts,
                                                               BigDecimal totalDiscount,
                                                               BigDecimal totalOriginal) {
        if (provided == null || provided.isEmpty()) {
            return allocateDiscounts(shopAmounts, totalDiscount, totalOriginal);
        }
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        for (Long shopId : shopAmounts.keySet()) {
            result.put(shopId, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        }
        for (OrderCreateShopDiscount discount : provided) {
            if (discount == null || discount.shopId() == null || discount.discountAmount() == null
                    || !result.containsKey(discount.shopId())) {
                continue;
            }
            BigDecimal amount = discount.discountAmount().max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal shopOriginal = shopAmounts.get(discount.shopId())
                    .setScale(2, RoundingMode.HALF_UP);
            result.put(discount.shopId(), amount.min(shopOriginal));
        }
        return result;
    }

    /**
     * Splits the order-level discount across shops proportionally to each shop's item subtotal,
     * using cent-level largest-remainder rounding so sub-order totals always add up to the order total.
     */
    private static Map<Long, BigDecimal> allocateDiscounts(Map<Long, BigDecimal> shopAmounts,
                                                            BigDecimal totalDiscount, BigDecimal totalOriginal) {
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        BigDecimal discount = totalDiscount == null ? BigDecimal.ZERO : totalDiscount.max(BigDecimal.ZERO);
        if (discount.signum() == 0 || totalOriginal.signum() <= 0 || shopAmounts.isEmpty()) {
            for (Long shopId : shopAmounts.keySet()) {
                result.put(shopId, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            }
            return result;
        }
        BigInteger originalCents = totalOriginal.movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP).toBigIntegerExact();
        BigInteger discountCents = discount.movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP).toBigIntegerExact()
                .min(originalCents);
        Map<Long, BigInteger> shopCents = new LinkedHashMap<>();
        for (Map.Entry<Long, BigDecimal> entry : shopAmounts.entrySet()) {
            shopCents.put(entry.getKey(), entry.getValue().movePointRight(2)
                    .setScale(0, RoundingMode.HALF_UP).toBigIntegerExact());
        }
        Map<Long, Long> baseByShop = new LinkedHashMap<>();
        Map<Long, BigInteger> remainderByShop = new LinkedHashMap<>();
        BigInteger allocated = BigInteger.ZERO;
        for (Map.Entry<Long, BigInteger> entry : shopCents.entrySet()) {
            BigInteger numerator = discountCents.multiply(entry.getValue());
            BigInteger[] quotientRemainder = numerator.divideAndRemainder(originalCents);
            long base = Math.min(quotientRemainder[0].longValueExact(), entry.getValue().longValueExact());
            baseByShop.put(entry.getKey(), base);
            remainderByShop.put(entry.getKey(), quotientRemainder[1]);
            allocated = allocated.add(BigInteger.valueOf(base));
        }
        long leftover = discountCents.subtract(allocated).longValueExact();
        List<Long> remainderOrder = new ArrayList<>(shopCents.keySet());
        remainderOrder.sort((left, right) -> remainderByShop.get(right).compareTo(remainderByShop.get(left)));
        while (leftover > 0) {
            boolean progressed = false;
            for (Long shopId : remainderOrder) {
                if (leftover == 0) {
                    break;
                }
                long capacity = shopCents.get(shopId).longValueExact() - baseByShop.get(shopId);
                if (capacity > 0) {
                    baseByShop.put(shopId, baseByShop.get(shopId) + 1);
                    leftover--;
                    progressed = true;
                }
            }
            if (!progressed) {
                break;
            }
        }
        for (Map.Entry<Long, Long> entry : baseByShop.entrySet()) {
            result.put(entry.getKey(), BigDecimal.valueOf(entry.getValue(), 2));
        }
        return result;
    }

    private record ResolvedItem(OrderCreateItem item, Long shopId, String shopName) {
    }
}

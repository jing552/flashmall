package com.flashmall.order.service;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.entity.Product;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.service.ProductSkuService;
import com.flashmall.product.service.StockService;
import com.flashmall.seckill.entity.SeckillActivity;
import com.flashmall.seckill.service.SeckillService;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Shared checkout line validation and pricing for coupon preview and order submission,
 * so both entry points enforce the same product, SKU, seckill, quota and stock rules.
 */
@Service
public class CheckoutLineResolver {

    private final ProductMapper productMapper;
    private final ProductSkuService skuService;
    private final ShopMapper shopMapper;
    private final StockService stockService;
    private final SeckillService seckillService;

    public CheckoutLineResolver(ProductMapper productMapper, ProductSkuService skuService,
                                ShopMapper shopMapper, StockService stockService,
                                SeckillService seckillService) {
        this.productMapper = productMapper;
        this.skuService = skuService;
        this.shopMapper = shopMapper;
        this.stockService = stockService;
        this.seckillService = seckillService;
    }

    public ResolvedCheckout resolve(Long userId, List<Item> requestItems, Long seckillId) {
        if (requestItems == null || requestItems.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "订单商品不能为空");
        }
        Set<Long> productIds = requestItems.stream()
                .map(Item::productId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Product> products = productIds.isEmpty() ? Map.of()
                : productMapper.selectByIds(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Function.identity()));
        assertNotOwnProducts(userId, products);

        Map<Long, RequestedLine> linesBySku = new LinkedHashMap<>();
        for (Item item : requestItems) {
            if (item.productId() == null || item.quantity() == null || item.quantity() <= 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请检查商品信息后重试");
            }
            Product product = products.get(item.productId());
            if (product == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "商品信息已更新，请刷新后重试");
            }
            if (!ProductStatus.ON_SALE.name().equals(product.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT,
                        "「" + product.getName() + "」已下架，请选择其他商品");
            }
            ProductSku sku = skuService.resolveSku(product.getId(), item.skuId());
            if (linesBySku.putIfAbsent(sku.getId(), new RequestedLine(product, sku, item.quantity())) != null) {
                String message = item.skuId() == null
                        ? "同一商品请合并购买数量后再下单"
                        : "同一商品规格请合并购买数量后再下单";
                throw new BusinessException(ErrorCode.BAD_REQUEST, message);
            }
        }

        List<RequestedLine> requestedLines = new ArrayList<>(linesBySku.values());
        SeckillActivity seckillActivity = null;
        if (seckillId != null) {
            if (requestedLines.size() != 1) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "秒杀订单一次只能购买一件秒杀商品，请重新选择");
            }
            RequestedLine line = requestedLines.get(0);
            seckillActivity = seckillService.requireActiveForSubmit(
                    seckillId, line.product().getId(), line.sku().getId(), line.quantity());
            seckillService.assertUserQuota(userId, seckillActivity, line.quantity());
        }

        Map<Long, Integer> stocks = stockService.currentStocks(requestedLines.stream()
                .map(line -> line.sku().getId())
                .toList());
        List<ResolvedLine> resolvedLines = new ArrayList<>();
        for (RequestedLine line : requestedLines) {
            int stock = stocks.getOrDefault(line.sku().getId(), 0);
            if (stock < line.quantity()) {
                throw new BusinessException(ErrorCode.CONFLICT,
                        "「" + skuService.displayName(line.product().getName(), line.sku())
                                + "」库存不足，请调整购买数量后再试");
            }
            BigDecimal unitPrice = seckillActivity != null
                    && Objects.equals(seckillActivity.getSkuId(), line.sku().getId())
                    ? seckillActivity.getSeckillPrice()
                    : line.sku().getPrice();
            BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(line.quantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            resolvedLines.add(new ResolvedLine(line.product(), line.sku(), line.quantity(), unitPrice, subtotal));
        }
        return new ResolvedCheckout(List.copyOf(resolvedLines), seckillActivity);
    }

    public String displayName(ResolvedLine line) {
        return skuService.displayName(line.product().getName(), line.sku());
    }

    private void assertNotOwnProducts(Long userId, Map<Long, Product> products) {
        if (userId == null || products.isEmpty()) {
            return;
        }
        Set<Long> shopIds = products.values().stream()
                .map(Product::getShopId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (shopIds.isEmpty()) {
            return;
        }
        boolean ownsProduct = shopMapper.selectByIds(shopIds).stream()
                .map(Shop::getSellerUserId)
                .anyMatch(ownerId -> userId.equals(ownerId));
        if (ownsProduct) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能购买自己店铺的商品，请移除后再下单");
        }
    }

    public record Item(Long productId, Long skuId, Integer quantity) {
    }

    public record ResolvedLine(Product product, ProductSku sku, int quantity,
                               BigDecimal unitPrice, BigDecimal subtotal) {
    }

    public record ResolvedCheckout(List<ResolvedLine> lines, SeckillActivity seckillActivity) {
        public boolean seckillOrder() {
            return seckillActivity != null;
        }
    }

    private record RequestedLine(Product product, ProductSku sku, int quantity) {
    }
}

package com.flashmall.cart.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.cart.dto.CartItemRequest;
import com.flashmall.cart.entity.CartItem;
import com.flashmall.cart.mapper.CartItemMapper;
import com.flashmall.cart.vo.CartItemView;
import com.flashmall.cart.vo.CartView;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.entity.Product;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.product.service.ProductSkuService;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CartService {

    private static final int MAX_QUANTITY = 9999;
    private static final BigDecimal ZERO_AMOUNT = new BigDecimal("0.00");

    private final CartItemMapper cartItemMapper;
    private final ProductMapper productMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductSkuService skuService;
    private final ShopMapper shopMapper;

    public CartService(CartItemMapper cartItemMapper, ProductMapper productMapper,
                       ProductSkuMapper skuMapper, ProductSkuService skuService, ShopMapper shopMapper) {
        this.cartItemMapper = cartItemMapper;
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.skuService = skuService;
        this.shopMapper = shopMapper;
    }

    @Transactional(readOnly = true)
    public CartView getCart(Long userId) {
        List<CartItem> items = cartItemMapper.selectList(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId)
                .orderByDesc(CartItem::getUpdatedAt)
                .orderByDesc(CartItem::getId));
        if (items.isEmpty()) {
            return new CartView(List.of(), 0, ZERO_AMOUNT);
        }
        List<Long> productIds = items.stream().map(CartItem::getProductId).distinct().toList();
        List<Long> skuIds = items.stream().map(CartItem::getSkuId).distinct().toList();
        Map<Long, Product> products = productMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, ProductSku> skus = skuMapper.selectByIds(skuIds).stream()
                .collect(Collectors.toMap(ProductSku::getId, Function.identity()));
        List<Long> shopIds = products.values().stream()
                .map(Product::getShopId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, String> shopNames = shopIds.isEmpty() ? Map.of()
                : shopMapper.selectByIds(shopIds).stream()
                        .collect(Collectors.toMap(Shop::getId, Shop::getName, (left, right) -> left));

        int totalQuantity = 0;
        BigDecimal totalAmount = ZERO_AMOUNT;
        List<CartItemView> views = new ArrayList<>();
        for (CartItem item : items) {
            Product product = products.get(item.getProductId());
            if (product == null) {
                continue;
            }
            ProductSku sku = skus.get(item.getSkuId());
            boolean skuValid = sku != null && Boolean.TRUE.equals(sku.getEnabled())
                    && product.getId().equals(sku.getProductId());
            int stock = skuValid && sku.getStock() != null ? sku.getStock() : 0;
            BigDecimal price = sku == null || sku.getPrice() == null ? product.getPrice() : sku.getPrice();
            BigDecimal subtotal = price
                    .multiply(BigDecimal.valueOf(item.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            boolean onSale = ProductStatus.ON_SALE.name().equals(product.getStatus()) && skuValid;
            String imageUrl = sku != null && sku.getImageUrl() != null && !sku.getImageUrl().isBlank()
                    ? sku.getImageUrl()
                    : product.getImageUrl();
            String skuName = sku == null ? "规格已失效" : sku.getSpecSummary();
            views.add(new CartItemView(
                    item.getId(),
                    product.getId(),
                    item.getSkuId(),
                    product.getShopId(),
                    shopNames.getOrDefault(product.getShopId(), ""),
                    product.getName(),
                    skuName,
                    imageUrl,
                    price,
                    stock,
                    item.getQuantity(),
                    subtotal,
                    onSale,
                    stock >= item.getQuantity()));
            totalQuantity += item.getQuantity();
            totalAmount = totalAmount.add(subtotal);
        }
        return new CartView(views, totalQuantity, totalAmount);
    }

    @Transactional
    public CartView addItem(Long userId, CartItemRequest request) {
        Product product = requireOnSaleProduct(request.productId());
        assertNotOwnProduct(userId, product);
        ProductSku sku = skuService.resolveSku(product.getId(), request.skuId());
        int stock = stockOf(sku);
        CartItem existing = findItem(userId, sku.getId());
        int currentQuantity = existing == null ? 0 : existing.getQuantity();
        int newQuantity = currentQuantity + request.quantity();
        if (newQuantity > MAX_QUANTITY) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "购买数量过多，请减少数量后再试");
        }
        String displayName = skuService.displayName(product.getName(), sku);
        if (newQuantity > stock) {
            String message = currentQuantity > 0
                    ? "「" + displayName + "」库存不足，请调整购物车中的数量后再试"
                    : "「" + displayName + "」库存不足，请减少购买数量后再试";
            throw new BusinessException(ErrorCode.CONFLICT, message);
        }
        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            CartItem item = new CartItem();
            item.setUserId(userId);
            item.setProductId(product.getId());
            item.setSkuId(sku.getId());
            item.setQuantity(newQuantity);
            item.setCreatedAt(now);
            item.setUpdatedAt(now);
            try {
                cartItemMapper.insert(item);
            } catch (DuplicateKeyException ex) {
                throw new BusinessException(ErrorCode.CONFLICT, "购物车更新失败，请稍后重试");
            }
        } else {
            existing.setQuantity(newQuantity);
            existing.setUpdatedAt(now);
            cartItemMapper.updateById(existing);
        }
        return getCart(userId);
    }

    @Transactional
    public CartView updateItem(Long userId, Long skuId, int quantity) {
        CartItem item = resolveCartItem(userId, skuId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "购物车中已没有这件商品，请刷新后重试");
        }
        Long resolvedSkuId = item.getSkuId();
        ProductSku sku = resolvedSkuId == null ? null : skuMapper.selectById(resolvedSkuId);
        if (sku == null || !Boolean.TRUE.equals(sku.getEnabled())) {
            throw new BusinessException(ErrorCode.CONFLICT, "所选商品规格已下架，请移除后重新选择");
        }
        Product product = requireOnSaleProduct(sku.getProductId());
        assertNotOwnProduct(userId, product);
        int stock = stockOf(sku);
        if (quantity > stock) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "「" + skuService.displayName(product.getName(), sku) + "」库存不足，请减少购买数量后再试");
        }
        item.setQuantity(quantity);
        item.setUpdatedAt(LocalDateTime.now());
        cartItemMapper.updateById(item);
        return getCart(userId);
    }

    @Transactional
    public void removeItem(Long userId, Long skuId) {
        CartItem item = resolveCartItem(userId, skuId);
        if (item == null) {
            return;
        }
        cartItemMapper.deleteById(item.getId());
    }

    /**
     * Resolves an item by SKU id first (current API), then falls back to product id so legacy
     * single-SKU callers using /cart/items/{productId} keep working.
     */
    private CartItem resolveCartItem(Long userId, Long pathId) {
        CartItem bySku = findItem(userId, pathId);
        if (bySku != null) {
            return bySku;
        }
        if (pathId == null) {
            return null;
        }
        List<CartItem> byProduct = cartItemMapper.selectList(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId)
                .eq(CartItem::getProductId, pathId)
                .orderByAsc(CartItem::getId));
        return byProduct.isEmpty() ? null : byProduct.get(0);
    }

    @Transactional
    public void clear(Long userId) {
        cartItemMapper.delete(Wrappers.<CartItem>lambdaQuery().eq(CartItem::getUserId, userId));
    }

    private CartItem findItem(Long userId, Long skuId) {
        if (skuId == null) {
            return null;
        }
        return cartItemMapper.selectOne(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId)
                .eq(CartItem::getSkuId, skuId));
    }

    private Product requireOnSaleProduct(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在，请刷新后重试");
        }
        if (!ProductStatus.ON_SALE.name().equals(product.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "商品已下架，请选择其他商品");
        }
        return product;
    }

    private void assertNotOwnProduct(Long userId, Product product) {
        if (product.getShopId() == null) {
            return;
        }
        Shop shop = shopMapper.selectById(product.getShopId());
        if (shop != null && userId != null && userId.equals(shop.getSellerUserId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能购买自己店铺的商品，请选择其他商品");
        }
    }

    private static int stockOf(ProductSku sku) {
        return sku == null || sku.getStock() == null ? 0 : sku.getStock();
    }
}

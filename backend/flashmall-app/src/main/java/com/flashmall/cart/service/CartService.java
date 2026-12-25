package com.flashmall.cart.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.cart.dto.CartItemRequest;
import com.flashmall.cart.entity.CartItem;
import com.flashmall.cart.mapper.CartItemMapper;
import com.flashmall.cart.vo.CartItemView;
import com.flashmall.cart.vo.CartView;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.entity.Inventory;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.InventoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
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
    private final InventoryMapper inventoryMapper;
    private final ShopMapper shopMapper;

    public CartService(CartItemMapper cartItemMapper, ProductMapper productMapper, InventoryMapper inventoryMapper,
                       ShopMapper shopMapper) {
        this.cartItemMapper = cartItemMapper;
        this.productMapper = productMapper;
        this.inventoryMapper = inventoryMapper;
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
        List<Long> productIds = items.stream().map(CartItem::getProductId).toList();
        Map<Long, Product> products = productMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, Inventory> inventories = inventoryMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(Inventory::getProductId, Function.identity()));

        int totalQuantity = 0;
        BigDecimal totalAmount = ZERO_AMOUNT;
        List<CartItemView> views = new java.util.ArrayList<>();
        for (CartItem item : items) {
            Product product = products.get(item.getProductId());
            if (product == null) {
                continue;
            }
            int stock = stockOf(inventories.get(item.getProductId()));
            BigDecimal subtotal = product.getPrice()
                    .multiply(BigDecimal.valueOf(item.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            boolean onSale = ProductStatus.ON_SALE.name().equals(product.getStatus());
            views.add(new CartItemView(
                    item.getId(),
                    product.getId(),
                    product.getName(),
                    product.getImageUrl(),
                    product.getPrice(),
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
        int stock = requireStock(product.getId());
        CartItem existing = findItem(userId, product.getId());
        int currentQuantity = existing == null ? 0 : existing.getQuantity();
        int newQuantity = currentQuantity + request.quantity();
        if (newQuantity > MAX_QUANTITY) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "购买数量过多，请减少数量后再试");
        }
        if (newQuantity > stock) {
            String message = currentQuantity > 0
                    ? "「" + product.getName() + "」库存不足，请调整购物车中的数量后再试"
                    : "「" + product.getName() + "」库存不足，请减少购买数量后再试";
            throw new BusinessException(ErrorCode.CONFLICT, message);
        }
        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            CartItem item = new CartItem();
            item.setUserId(userId);
            item.setProductId(product.getId());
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
    public CartView updateItem(Long userId, Long productId, int quantity) {
        CartItem item = findItem(userId, productId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "购物车中已没有这件商品，请刷新后重试");
        }
        Product product = requireOnSaleProduct(productId);
        assertNotOwnProduct(userId, product);
        int stock = requireStock(productId);
        if (quantity > stock) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "「" + product.getName() + "」库存不足，请减少购买数量后再试");
        }
        item.setQuantity(quantity);
        item.setUpdatedAt(LocalDateTime.now());
        cartItemMapper.updateById(item);
        return getCart(userId);
    }

    @Transactional
    public void removeItem(Long userId, Long productId) {
        cartItemMapper.delete(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId)
                .eq(CartItem::getProductId, productId));
    }

    @Transactional
    public void clear(Long userId) {
        cartItemMapper.delete(Wrappers.<CartItem>lambdaQuery().eq(CartItem::getUserId, userId));
    }

    private CartItem findItem(Long userId, Long productId) {
        return cartItemMapper.selectOne(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId)
                .eq(CartItem::getProductId, productId));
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

    private int requireStock(Long productId) {
        Inventory inventory = inventoryMapper.selectById(productId);
        return stockOf(inventory);
    }

    private static int stockOf(Inventory inventory) {
        return inventory == null || inventory.getStock() == null ? 0 : inventory.getStock();
    }
}

package com.flashmall.favorite.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.favorite.entity.ProductFavorite;
import com.flashmall.favorite.mapper.ProductFavoriteMapper;
import com.flashmall.favorite.vo.FavoriteToggleView;
import com.flashmall.favorite.vo.FavoriteView;
import com.flashmall.product.entity.Category;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.mapper.CategoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.service.ProductSkuService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FavoriteService {

    private final ProductFavoriteMapper favoriteMapper;
    private final ProductMapper productMapper;
    private final CategoryMapper categoryMapper;
    private final ProductSkuService skuService;

    public FavoriteService(ProductFavoriteMapper favoriteMapper, ProductMapper productMapper,
                           CategoryMapper categoryMapper, ProductSkuService skuService) {
        this.favoriteMapper = favoriteMapper;
        this.productMapper = productMapper;
        this.categoryMapper = categoryMapper;
        this.skuService = skuService;
    }

    public PageResult<FavoriteView> page(Long userId, long page, long size) {
        Page<ProductFavorite> result = favoriteMapper.selectPage(new Page<>(page, size),
                Wrappers.<ProductFavorite>lambdaQuery()
                        .eq(ProductFavorite::getUserId, userId)
                        .orderByDesc(ProductFavorite::getCreatedAt)
                        .orderByDesc(ProductFavorite::getId));
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        List<Long> productIds = result.getRecords().stream().map(ProductFavorite::getProductId).distinct().toList();
        Map<Long, Product> products = productMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, Integer> stocks = skuService.currentProductStocks(productIds);
        Map<Long, Long> skuCounts = skuService.listEnabledByProductIds(productIds).stream()
                .collect(Collectors.groupingBy(ProductSku::getProductId, Collectors.counting()));
        Set<Long> categoryIds = products.values().stream().map(Product::getCategoryId).collect(Collectors.toSet());
        Map<Long, String> categoryNames = categoryIds.isEmpty()
                ? Map.of()
                : categoryMapper.selectByIds(categoryIds).stream()
                        .collect(Collectors.toMap(Category::getId, Category::getName));
        List<FavoriteView> views = new ArrayList<>();
        for (ProductFavorite favorite : result.getRecords()) {
            Product product = products.get(favorite.getProductId());
            if (product == null) {
                continue;
            }
            views.add(new FavoriteView(
                    favorite.getId(),
                    product.getId(),
                    product.getName(),
                    categoryNames.getOrDefault(product.getCategoryId(), ""),
                    product.getImageUrl() == null ? "" : product.getImageUrl(),
                    product.getPrice(),
                    stocks.getOrDefault(product.getId(), 0),
                    skuCounts.getOrDefault(product.getId(), 0L).intValue(),
                    product.getSalesCount() == null ? 0 : product.getSalesCount(),
                    ProductStatus.ON_SALE.name().equals(product.getStatus()),
                    favorite.getCreatedAt()));
        }
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional
    public FavoriteToggleView add(Long userId, Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在或已下架");
        }
        if (findFavorite(userId, productId) == null) {
            ProductFavorite favorite = new ProductFavorite();
            favorite.setUserId(userId);
            favorite.setProductId(productId);
            favorite.setCreatedAt(LocalDateTime.now());
            try {
                favoriteMapper.insert(favorite);
            } catch (DuplicateKeyException ignored) {
                // 并发重复收藏：唯一约束兜底，视为已收藏
            }
        }
        return new FavoriteToggleView(productId, true);
    }

    @Transactional
    public FavoriteToggleView remove(Long userId, Long productId) {
        favoriteMapper.delete(Wrappers.<ProductFavorite>lambdaQuery()
                .eq(ProductFavorite::getUserId, userId)
                .eq(ProductFavorite::getProductId, productId));
        return new FavoriteToggleView(productId, false);
    }

    public FavoriteToggleView status(Long userId, Long productId) {
        if (productMapper.selectById(productId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        return new FavoriteToggleView(productId, findFavorite(userId, productId) != null);
    }

    private ProductFavorite findFavorite(Long userId, Long productId) {
        return favoriteMapper.selectOne(Wrappers.<ProductFavorite>lambdaQuery()
                .eq(ProductFavorite::getUserId, userId)
                .eq(ProductFavorite::getProductId, productId));
    }
}

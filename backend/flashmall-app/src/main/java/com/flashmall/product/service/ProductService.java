package com.flashmall.product.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.dto.BatchProductStatusRequest;
import com.flashmall.product.dto.BatchProductStockRequest;
import com.flashmall.product.dto.InventoryUpdateRequest;
import com.flashmall.product.dto.ProductCreateRequest;
import com.flashmall.product.dto.ProductStatusRequest;
import com.flashmall.product.dto.ProductUpdateRequest;
import com.flashmall.product.dto.SkuSaveRequest;
import com.flashmall.product.dto.SkuStockRequest;
import com.flashmall.product.entity.Category;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.CategoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.vo.InventoryView;
import com.flashmall.product.vo.ProductSkuView;
import com.flashmall.product.vo.ProductView;
import com.flashmall.product.vo.SkuStockView;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

    private static final int LOAD_LOCK_STRIPES = 64;
    private static final String DETAIL_NOT_FOUND_MESSAGE = "商品不存在或已下架";
    private static final Set<String> PUBLIC_SORTS = Set.of(
            "default", "newest", "sales_desc", "price_asc", "price_desc");

    private final ProductMapper productMapper;
    private final CategoryMapper categoryMapper;
    private final CategoryService categoryService;
    private final ProductCacheService cacheService;
    private final StockService stockService;
    private final ProductSkuService skuService;
    private final ShopMapper shopMapper;
    private final ObjectMapper objectMapper;
    private final ReentrantLock[] loadLocks = new ReentrantLock[LOAD_LOCK_STRIPES];

    public ProductService(ProductMapper productMapper, CategoryMapper categoryMapper,
                          CategoryService categoryService, ProductCacheService cacheService,
                          StockService stockService, ProductSkuService skuService,
                          ShopMapper shopMapper, ObjectMapper objectMapper) {
        this.productMapper = productMapper;
        this.categoryMapper = categoryMapper;
        this.categoryService = categoryService;
        this.cacheService = cacheService;
        this.stockService = stockService;
        this.skuService = skuService;
        this.shopMapper = shopMapper;
        this.objectMapper = objectMapper;
        for (int i = 0; i < LOAD_LOCK_STRIPES; i++) {
            loadLocks[i] = new ReentrantLock();
        }
    }

    @Transactional
    public ProductView create(ProductCreateRequest request, Long shopId) {
        Shop shop = shopMapper.selectById(shopId);
        if (shop == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "店铺不存在");
        }
        Category category = categoryService.requireCategory(request.categoryId());
        Product product = new Product();
        product.setCategoryId(category.getId());
        product.setShopId(shop.getId());
        product.setName(request.name().trim());
        product.setDescription(normalize(request.description()));
        product.setImageUrl(normalize(request.imageUrl()));
        product.setPrice(request.price());
        product.setStatus(ProductStatus.OFF_SHELF.name());
        productMapper.insert(product);

        List<SkuSaveRequest> skus = request.skus() == null || request.skus().isEmpty()
                ? List.of(new SkuSaveRequest(List.of(), request.price(), request.stock(), ""))
                : request.skus();
        skuService.replaceSkus(product, skus);
        cacheService.bumpProductVersion();
        return adminGet(product.getId());
    }

    @Transactional
    public ProductView update(Long id, ProductUpdateRequest request) {
        return updateInternal(requireProduct(id), request);
    }

    @Transactional
    public ProductView updateForShop(Long shopId, Long id, ProductUpdateRequest request) {
        return updateInternal(requireOwnedProduct(shopId, id), request);
    }

    private ProductView updateInternal(Product product, ProductUpdateRequest request) {
        Category category = categoryService.requireCategory(request.categoryId());
        product.setCategoryId(category.getId());
        product.setName(request.name().trim());
        product.setDescription(normalize(request.description()));
        product.setImageUrl(normalize(request.imageUrl()));
        productMapper.updateById(product);
        if (request.skus() != null && !request.skus().isEmpty()) {
            skuService.replaceSkus(product, request.skus());
        } else {
            skuService.applyLegacyPrice(product, request.price());
        }
        cacheService.bumpProductVersion();
        return adminGet(product.getId());
    }

    @Transactional
    public ProductView changeStatus(Long id, ProductStatusRequest request) {
        return changeStatusInternal(requireProduct(id), request);
    }

    @Transactional
    public ProductView changeStatusForShop(Long shopId, Long id, ProductStatusRequest request) {
        return changeStatusInternal(requireOwnedProduct(shopId, id), request);
    }

    @Transactional
    public Map<String, Object> batchChangeStatusForShop(Long shopId, BatchProductStatusRequest request) {
        ProductStatus status = ProductStatus.parse(request.status());
        List<Product> products = requireOwnedProducts(shopId, request.ids());
        for (Product product : products) {
            product.setStatus(status.name());
            productMapper.updateById(product);
        }
        cacheService.bumpProductVersion();
        return Map.of("updated", products.size());
    }

    @Transactional
    public Map<String, Object> batchAdjustStockForShop(Long shopId, BatchProductStockRequest request) {
        String mode = request.mode() == null ? "" : request.mode().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("INCREASE", "DECREASE", "SET").contains(mode)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的库存调整方式");
        }
        int value = request.value() == null ? 0 : request.value();
        List<Product> products = requireOwnedProducts(shopId, request.ids());
        int updatedSkus = 0;
        for (Product product : products) {
            for (ProductSkuView sku : skuService.viewsByProductId(product.getId())) {
                int current = sku.stock();
                int target = switch (mode) {
                    case "INCREASE" -> (int) Math.min(99999999L, (long) current + value);
                    case "DECREASE" -> Math.max(0, current - value);
                    default -> Math.min(99999999, value);
                };
                if (target != current) {
                    skuService.updateSkuStock(product.getId(), sku.id(), target);
                    updatedSkus++;
                }
            }
        }
        if (updatedSkus > 0) {
            cacheService.bumpProductVersion();
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("updatedProducts", products.size());
        result.put("updatedSkus", updatedSkus);
        return result;
    }

    private List<Product> requireOwnedProducts(Long shopId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择要操作的商品");
        }
        Set<Long> uniqueIds = new java.util.LinkedHashSet<>(ids);
        if (uniqueIds.contains(null)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "商品编号不正确");
        }
        List<Product> products = new ArrayList<>(uniqueIds.size());
        for (Long id : uniqueIds) {
            products.add(requireOwnedProduct(shopId, id));
        }
        return products;
    }

    private ProductView changeStatusInternal(Product product, ProductStatusRequest request) {
        product.setStatus(ProductStatus.parse(request.status()).name());
        productMapper.updateById(product);
        cacheService.bumpProductVersion();
        return adminGet(product.getId());
    }

    public ProductView adminGet(Long id) {
        return toView(requireProduct(id));
    }

    public ProductView getForShop(Long shopId, Long id) {
        return toView(requireOwnedProduct(shopId, id));
    }

    public PageResult<ProductView> adminPage(long page, long size, Long categoryId, String keyword, String status) {
        return pageInternal(page, size, null, categoryId, keyword, status);
    }

    public PageResult<ProductView> sellerPage(Long shopId, long page, long size, Long categoryId,
                                               String keyword, String status) {
        return pageInternal(page, size, shopId, categoryId, keyword, status);
    }

    private PageResult<ProductView> pageInternal(long page, long size, Long shopId, Long categoryId,
                                                 String keyword, String status) {
        ProductStatus statusFilter = status == null || status.isBlank() ? null : ProductStatus.parse(status);
        LambdaQueryWrapper<Product> query = Wrappers.<Product>lambdaQuery()
                .eq(shopId != null, Product::getShopId, shopId)
                .eq(categoryId != null, Product::getCategoryId, categoryId)
                .eq(statusFilter != null, Product::getStatus, statusFilter == null ? null : statusFilter.name())
                .like(keyword != null && !keyword.isBlank(), Product::getName, keyword == null ? "" : keyword.trim())
                .orderByDesc(Product::getId);
        Page<Product> result = productMapper.selectPage(new Page<>(page, size), query);
        return new PageResult<>(toViews(result.getRecords()), result.getTotal(), page, size);
    }

    public PageResult<ProductView> publicPage(long page, long size, Long categoryId, Long shopId,
                                              String keyword, String sort, BigDecimal minPrice,
                                              BigDecimal maxPrice, Boolean inStockOnly) {
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "最低价不能高于最高价");
        }
        String sortKey = normalizeSort(sort);
        boolean onlyInStock = Boolean.TRUE.equals(inStockOnly);
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        long version = cacheService.currentVersion();
        String cacheKey = cacheService.listKey(version, page, size, categoryId, shopId, normalizedKeyword,
                sortKey, minPrice, maxPrice, onlyInStock);
        JavaType pageType = objectMapper.getTypeFactory().constructParametricType(PageResult.class, ProductView.class);

        PageResult<ProductView> cached = readPageCache("product-list", cacheKey, pageType);
        if (cached != null) {
            return mergeStocks(cached);
        }

        String lockedKey = "list:" + cacheKey;
        ReentrantLock lock = lockFor(lockedKey);
        lock.lock();
        try {
            cached = readPageCache("product-list", cacheKey, pageType);
            if (cached != null) {
                return mergeStocks(cached);
            }
            LambdaQueryWrapper<Product> query = Wrappers.<Product>lambdaQuery()
                    .eq(Product::getStatus, ProductStatus.ON_SALE.name())
                    .eq(categoryId != null, Product::getCategoryId, categoryId)
                    .eq(shopId != null, Product::getShopId, shopId)
                    .like(!normalizedKeyword.isEmpty(), Product::getName, normalizedKeyword)
                    .ge(minPrice != null, Product::getPrice, minPrice)
                    .le(maxPrice != null, Product::getPrice, maxPrice)
                    .apply(onlyInStock,
                            "EXISTS (SELECT 1 FROM inventory i WHERE i.product_id = products.id AND i.stock > 0)");
            applyPublicSort(query, sortKey);
            Page<Product> result = productMapper.selectPage(new Page<>(page, size), query);
            List<ProductView> baseRecords = toViews(result.getRecords()).stream()
                    .map(this::stripStocks)
                    .toList();
            PageResult<ProductView> base = new PageResult<>(baseRecords, result.getTotal(), page, size);
            writeCache("product-list", cacheKey, base, cacheService.listTtl());
            return mergeStocks(base);
        } finally {
            lock.unlock();
        }
    }

    public List<ProductView> recommendations(String rawKeywords, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 24));
        List<String> keywords = parseKeywords(rawKeywords);
        List<ProductView> baseViews = toViews(productMapper.selectList(Wrappers.<Product>lambdaQuery()
                .eq(Product::getStatus, ProductStatus.ON_SALE.name())));
        if (baseViews.isEmpty()) {
            return List.of();
        }
        List<ProductView> views = mergeLiveStocks(baseViews);
        Map<Long, Long> scores = new HashMap<>();
        int weight = keywords.size();
        for (String keyword : keywords) {
            String lower = keyword.toLowerCase(Locale.ROOT);
            for (ProductView view : views) {
                long match = 0;
                if (containsIgnoreCase(view.name(), lower)) {
                    match += 100;
                }
                if (containsIgnoreCase(view.description(), lower)) {
                    match += 20;
                }
                if (containsIgnoreCase(view.categoryName(), lower)) {
                    match += 60;
                }
                if (containsIgnoreCase(view.shopName(), lower)) {
                    match += 30;
                }
                if (match > 0) {
                    scores.merge(view.id(), match * weight, Long::sum);
                }
            }
            weight--;
        }
        return views.stream()
                .sorted(Comparator
                        .comparingLong((ProductView view) -> scores.getOrDefault(view.id(), 0L)).reversed()
                        .thenComparing(view -> view.stock() > 0 ? 0 : 1)
                        .thenComparing(ProductView::salesCount, Comparator.reverseOrder())
                        .thenComparing(ProductView::id, Comparator.reverseOrder()))
                .limit(safeLimit)
                .toList();
    }

    private static List<String> parseKeywords(String rawKeywords) {
        if (rawKeywords == null || rawKeywords.isBlank()) {
            return List.of();
        }
        return Arrays.stream(rawKeywords.split(","))
                .map(String::trim)
                .filter(keyword -> !keyword.isEmpty() && keyword.length() <= 50)
                .distinct()
                .limit(10)
                .toList();
    }

    private static boolean containsIgnoreCase(String text, String lowerKeyword) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    public ProductView publicGet(Long id) {
        long version = cacheService.currentVersion();
        String cacheKey = cacheService.detailKey(version, id);
        ProductView cached = readDetailCache("product-detail", cacheKey, id);
        if (cached != null) {
            return mergeLiveStocks(List.of(cached)).get(0);
        }

        String lockedKey = "detail:" + id;
        ReentrantLock lock = lockFor(lockedKey);
        lock.lock();
        try {
            cached = readDetailCache("product-detail", cacheKey, id);
            if (cached != null) {
                return mergeLiveStocks(List.of(cached)).get(0);
            }
            Product product = productMapper.selectById(id);
            if (product == null || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
                cacheService.putNull(cacheKey);
                throw new BusinessException(ErrorCode.NOT_FOUND, DETAIL_NOT_FOUND_MESSAGE);
            }
            ProductView base = stripStocks(toView(product));
            writeCache("product-detail", cacheKey, base, cacheService.detailTtl());
            return mergeLiveStocks(List.of(base)).get(0);
        } finally {
            lock.unlock();
        }
    }

    public InventoryView getInventoryForShop(Long shopId, Long productId) {
        requireOwnedProduct(shopId, productId);
        return getInventory(productId);
    }

    @Transactional
    public InventoryView updateInventoryForShop(Long shopId, Long productId, InventoryUpdateRequest request) {
        requireOwnedProduct(shopId, productId);
        return updateInventory(productId, request);
    }

    public InventoryView getInventory(Long productId) {
        requireProduct(productId);
        return skuService.getTotalInventory(productId);
    }

    @Transactional
    public InventoryView updateInventory(Long productId, InventoryUpdateRequest request) {
        requireProduct(productId);
        return skuService.updateTotalInventory(productId, request.stock());
    }

    @Transactional
    public SkuStockView updateSkuStock(Long productId, Long skuId, SkuStockRequest request) {
        requireProduct(productId);
        return skuService.updateSkuStock(productId, skuId, request.stock());
    }

    @Transactional
    public SkuStockView updateSkuStockForShop(Long shopId, Long productId, Long skuId, SkuStockRequest request) {
        requireOwnedProduct(shopId, productId);
        return skuService.updateSkuStock(productId, skuId, request.stock());
    }

    private ProductView readDetailCache(String cacheName, String cacheKey, Long productId) {
        String raw = cacheService.getRaw(cacheName, cacheKey);
        if (raw == null) {
            return null;
        }
        if (ProductCacheService.NULL_MARKER.equals(raw)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, DETAIL_NOT_FOUND_MESSAGE);
        }
        try {
            ProductView view = objectMapper.readValue(raw, ProductView.class);
            // Cache entries written before multi-SKU support have no skus field; treat as a miss.
            return view.skus() == null ? null : view;
        } catch (JsonProcessingException ex) {
            cacheService.delete(cacheKey);
            return null;
        }
    }

    private PageResult<ProductView> readPageCache(String cacheName, String cacheKey, JavaType pageType) {
        String raw = cacheService.getRaw(cacheName, cacheKey);
        if (raw == null) {
            return null;
        }
        try {
            PageResult<ProductView> page = objectMapper.readValue(raw, pageType);
            if (page.records() != null && page.records().stream().anyMatch(view -> view.skus() == null)) {
                return null;
            }
            return page;
        } catch (JsonProcessingException ex) {
            cacheService.delete(cacheKey);
            return null;
        }
    }

    private void writeCache(String cacheName, String cacheKey, Object value, Duration ttl) {
        try {
            cacheService.putRaw(cacheKey, objectMapper.writeValueAsString(value), ttl);
        } catch (JsonProcessingException ex) {
            org.slf4j.LoggerFactory.getLogger(ProductService.class)
                    .warn("Failed to serialise {} cache entry {}: {}", cacheName, cacheKey, ex.getMessage());
        }
    }

    private PageResult<ProductView> mergeStocks(PageResult<ProductView> page) {
        return new PageResult<>(mergeLiveStocks(page.records()), page.total(), page.page(), page.size());
    }

    private List<ProductView> mergeLiveStocks(List<ProductView> views) {
        if (views.isEmpty()) {
            return views;
        }
        List<Long> skuIds = views.stream()
                .filter(view -> view.skus() != null)
                .flatMap(view -> view.skus().stream())
                .map(ProductSkuView::id)
                .toList();
        Map<Long, Integer> stocks = stockService.currentStocks(skuIds);
        return views.stream().map(view -> withSkuStocks(view, stocks)).toList();
    }

    private ProductView stripStocks(ProductView view) {
        return withSkuStocks(view, Map.of());
    }

    private ProductView withSkuStocks(ProductView view, Map<Long, Integer> stocks) {
        List<ProductSkuView> sourceSkus = view.skus() == null ? List.of() : view.skus();
        List<ProductSkuView> mergedSkus = new ArrayList<>(sourceSkus.size());
        int totalStock = 0;
        for (ProductSkuView sku : sourceSkus) {
            int stock = stocks.getOrDefault(sku.id(), 0);
            totalStock += stock;
            mergedSkus.add(new ProductSkuView(
                    sku.id(),
                    sku.productId(),
                    sku.specs(),
                    sku.specSummary(),
                    sku.price(),
                    stock,
                    sku.imageUrl(),
                    sku.enabled()));
        }
        return new ProductView(
                view.id(),
                view.categoryId(),
                view.categoryName(),
                view.shopId(),
                view.shopName(),
                view.name(),
                view.description(),
                view.imageUrl(),
                view.price(),
                totalStock,
                view.salesCount(),
                view.status(),
                view.createdAt(),
                view.updatedAt(),
                mergedSkus);
    }

    private ReentrantLock lockFor(String key) {
        return loadLocks[(key.hashCode() & Integer.MAX_VALUE) % LOAD_LOCK_STRIPES];
    }

    private static String normalizeSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return "default";
        }
        String value = sort.trim().toLowerCase(Locale.ROOT);
        if (!PUBLIC_SORTS.contains(value)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的排序方式: " + sort.trim());
        }
        return value;
    }

    private static void applyPublicSort(LambdaQueryWrapper<Product> query, String sortKey) {
        switch (sortKey) {
            case "newest" -> query.orderByDesc(Product::getCreatedAt).orderByDesc(Product::getId);
            case "sales_desc" -> query.orderByDesc(Product::getSalesCount).orderByDesc(Product::getId);
            case "price_asc" -> query.orderByAsc(Product::getPrice).orderByDesc(Product::getId);
            case "price_desc" -> query.orderByDesc(Product::getPrice).orderByDesc(Product::getId);
            default -> query.orderByDesc(Product::getId);
        }
    }

    private Product requireProduct(Long id) {
        Product product = productMapper.selectById(id);
        if (product == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        return product;
    }

    private Product requireOwnedProduct(Long shopId, Long id) {
        Product product = productMapper.selectById(id);
        if (product == null || shopId == null || !shopId.equals(product.getShopId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        return product;
    }

    private ProductView toView(Product product) {
        Category category = categoryMapper.selectById(product.getCategoryId());
        Shop shop = shopMapper.selectById(product.getShopId());
        return buildView(product,
                category == null ? "" : category.getName(),
                shop == null ? "" : shop.getName(),
                skuService.viewsByProductId(product.getId()));
    }

    private List<ProductView> toViews(List<Product> products) {
        if (products.isEmpty()) {
            return List.of();
        }
        List<Long> productIds = products.stream().map(Product::getId).toList();
        Map<Long, List<ProductSkuView>> skusByProduct = skuService.viewsByProductIds(productIds);
        Set<Long> categoryIds = products.stream().map(Product::getCategoryId).collect(Collectors.toSet());
        Map<Long, String> categoryNames = categoryMapper.selectByIds(categoryIds).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
        Set<Long> shopIds = products.stream().map(Product::getShopId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> shopNames = shopIds.isEmpty()
                ? Map.of()
                : shopMapper.selectByIds(shopIds).stream()
                        .collect(Collectors.toMap(Shop::getId, Shop::getName));
        return products.stream()
                .map(product -> buildView(
                        product,
                        categoryNames.getOrDefault(product.getCategoryId(), ""),
                        shopNames.getOrDefault(product.getShopId(), ""),
                        skusByProduct.getOrDefault(product.getId(), List.of())))
                .toList();
    }

    private ProductView buildView(Product product, String categoryName, String shopName,
                                  List<ProductSkuView> skus) {
        int totalStock = skus.stream().mapToInt(ProductSkuView::stock).sum();
        return new ProductView(
                product.getId(),
                product.getCategoryId(),
                categoryName,
                product.getShopId(),
                shopName,
                product.getName(),
                product.getDescription(),
                product.getImageUrl(),
                product.getPrice(),
                totalStock,
                product.getSalesCount() == null ? 0 : product.getSalesCount(),
                product.getStatus(),
                product.getCreatedAt(),
                product.getUpdatedAt(),
                skus);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}

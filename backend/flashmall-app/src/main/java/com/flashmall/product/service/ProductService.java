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
import com.flashmall.product.dto.InventoryUpdateRequest;
import com.flashmall.product.dto.ProductCreateRequest;
import com.flashmall.product.dto.ProductStatusRequest;
import com.flashmall.product.dto.ProductUpdateRequest;
import com.flashmall.product.entity.Category;
import com.flashmall.product.entity.Inventory;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.CategoryMapper;
import com.flashmall.product.mapper.InventoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.vo.InventoryView;
import com.flashmall.product.vo.ProductView;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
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
    private final InventoryMapper inventoryMapper;
    private final CategoryService categoryService;
    private final ProductCacheService cacheService;
    private final StockService stockService;
    private final ShopMapper shopMapper;
    private final ObjectMapper objectMapper;
    private final ReentrantLock[] loadLocks = new ReentrantLock[LOAD_LOCK_STRIPES];

    public ProductService(ProductMapper productMapper, CategoryMapper categoryMapper,
                          InventoryMapper inventoryMapper, CategoryService categoryService,
                          ProductCacheService cacheService, StockService stockService, ShopMapper shopMapper,
                          ObjectMapper objectMapper) {
        this.productMapper = productMapper;
        this.categoryMapper = categoryMapper;
        this.inventoryMapper = inventoryMapper;
        this.categoryService = categoryService;
        this.cacheService = cacheService;
        this.stockService = stockService;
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

        Inventory inventory = new Inventory();
        inventory.setProductId(product.getId());
        inventory.setStock(request.stock());
        inventoryMapper.insert(inventory);

        stockService.setStockAfterCommit(product.getId(), request.stock());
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
        product.setPrice(request.price());
        productMapper.updateById(product);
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

    public PageResult<ProductView> publicPage(long page, long size, Long categoryId, String keyword,
                                              String sort, BigDecimal minPrice, BigDecimal maxPrice,
                                              Boolean inStockOnly) {
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "最低价不能高于最高价");
        }
        String sortKey = normalizeSort(sort);
        boolean onlyInStock = Boolean.TRUE.equals(inStockOnly);
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        long version = cacheService.currentVersion();
        String cacheKey = cacheService.listKey(version, page, size, categoryId, normalizedKeyword,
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
                    .like(!normalizedKeyword.isEmpty(), Product::getName, normalizedKeyword)
                    .ge(minPrice != null, Product::getPrice, minPrice)
                    .le(maxPrice != null, Product::getPrice, maxPrice)
                    .apply(onlyInStock,
                            "EXISTS (SELECT 1 FROM inventory i WHERE i.product_id = products.id AND i.stock > 0)");
            applyPublicSort(query, sortKey);
            Page<Product> result = productMapper.selectPage(new Page<>(page, size), query);
            List<ProductView> baseRecords = toViews(result.getRecords()).stream()
                    .map(view -> withStock(view, 0))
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
        List<Long> ids = baseViews.stream().map(ProductView::id).toList();
        Map<Long, Integer> stocks = stockService.currentStocks(ids);
        List<ProductView> views = baseViews.stream()
                .map(view -> withStock(view, stocks.getOrDefault(view.id(), 0)))
                .toList();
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
            return withStock(cached, stockService.currentStock(id));
        }

        String lockedKey = "detail:" + id;
        ReentrantLock lock = lockFor(lockedKey);
        lock.lock();
        try {
            cached = readDetailCache("product-detail", cacheKey, id);
            if (cached != null) {
                return withStock(cached, stockService.currentStock(id));
            }
            Product product = productMapper.selectById(id);
            if (product == null || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
                cacheService.putNull(cacheKey);
                throw new BusinessException(ErrorCode.NOT_FOUND, DETAIL_NOT_FOUND_MESSAGE);
            }
            ProductView base = withStock(toView(product), 0);
            writeCache("product-detail", cacheKey, base, cacheService.detailTtl());
            return withStock(base, stockService.currentStock(id));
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
        Inventory inventory = inventoryMapper.selectById(productId);
        if (inventory == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "库存记录不存在");
        }
        return new InventoryView(productId, inventory.getStock());
    }

    @Transactional
    public InventoryView updateInventory(Long productId, InventoryUpdateRequest request) {
        requireProduct(productId);
        int updated = inventoryMapper.update(null, Wrappers.<Inventory>lambdaUpdate()
                .eq(Inventory::getProductId, productId)
                .set(Inventory::getStock, request.stock()));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "库存记录不存在");
        }
        stockService.setStockAfterCommit(productId, request.stock());
        Inventory inventory = inventoryMapper.selectById(productId);
        return new InventoryView(productId, inventory.getStock());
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
            return objectMapper.readValue(raw, ProductView.class);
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
            return objectMapper.readValue(raw, pageType);
        } catch (JsonProcessingException ex) {
            cacheService.delete(cacheKey);
            return null;
        }
    }

    private void writeCache(String cacheName, String cacheKey, Object value, java.time.Duration ttl) {
        try {
            cacheService.putRaw(cacheKey, objectMapper.writeValueAsString(value), ttl);
        } catch (JsonProcessingException ex) {
            org.slf4j.LoggerFactory.getLogger(ProductService.class)
                    .warn("Failed to serialise {} cache entry {}: {}", cacheName, cacheKey, ex.getMessage());
        }
    }

    private PageResult<ProductView> mergeStocks(PageResult<ProductView> page) {
        if (page.records().isEmpty()) {
            return page;
        }
        List<Long> ids = page.records().stream().map(ProductView::id).toList();
        Map<Long, Integer> stocks = stockService.currentStocks(ids);
        List<ProductView> merged = page.records().stream()
                .map(view -> withStock(view, stocks.getOrDefault(view.id(), 0)))
                .toList();
        return new PageResult<>(merged, page.total(), page.page(), page.size());
    }

    private ReentrantLock lockFor(String key) {
        return loadLocks[(key.hashCode() & Integer.MAX_VALUE) % LOAD_LOCK_STRIPES];
    }

    private static ProductView withStock(ProductView view, int stock) {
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
                stock,
                view.salesCount(),
                view.status(),
                view.createdAt(),
                view.updatedAt());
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
        Inventory inventory = inventoryMapper.selectById(product.getId());
        Shop shop = shopMapper.selectById(product.getShopId());
        return toView(product, category == null ? "" : category.getName(),
                shop == null ? "" : shop.getName(), inventory);
    }

    private List<ProductView> toViews(List<Product> products) {
        if (products.isEmpty()) {
            return List.of();
        }
        List<Long> productIds = products.stream().map(Product::getId).toList();
        Map<Long, Inventory> inventories = inventoryMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(Inventory::getProductId, Function.identity()));
        Set<Long> categoryIds = products.stream().map(Product::getCategoryId).collect(Collectors.toSet());
        Map<Long, String> categoryNames = categoryMapper.selectByIds(categoryIds).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
        Set<Long> shopIds = products.stream().map(Product::getShopId).collect(Collectors.toSet());
        Map<Long, String> shopNames = shopIds.isEmpty()
                ? Map.of()
                : shopMapper.selectByIds(shopIds).stream()
                        .collect(Collectors.toMap(Shop::getId, Shop::getName));
        return products.stream()
                .map(product -> toView(
                        product,
                        categoryNames.getOrDefault(product.getCategoryId(), ""),
                        shopNames.getOrDefault(product.getShopId(), ""),
                        inventories.get(product.getId())))
                .toList();
    }

    private ProductView toView(Product product, String categoryName, String shopName, Inventory inventory) {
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
                inventory == null ? 0 : inventory.getStock(),
                product.getSalesCount() == null ? 0 : product.getSalesCount(),
                product.getStatus(),
                product.getCreatedAt(),
                product.getUpdatedAt());
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}

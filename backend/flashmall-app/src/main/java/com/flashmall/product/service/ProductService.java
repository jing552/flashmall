package com.flashmall.product.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

    private final ProductMapper productMapper;
    private final CategoryMapper categoryMapper;
    private final InventoryMapper inventoryMapper;
    private final CategoryService categoryService;

    public ProductService(ProductMapper productMapper, CategoryMapper categoryMapper,
                          InventoryMapper inventoryMapper, CategoryService categoryService) {
        this.productMapper = productMapper;
        this.categoryMapper = categoryMapper;
        this.inventoryMapper = inventoryMapper;
        this.categoryService = categoryService;
    }

    @Transactional
    public ProductView create(ProductCreateRequest request) {
        Category category = categoryService.requireCategory(request.categoryId());
        Product product = new Product();
        product.setCategoryId(category.getId());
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

        return adminGet(product.getId());
    }

    @Transactional
    public ProductView update(Long id, ProductUpdateRequest request) {
        Product product = requireProduct(id);
        Category category = categoryService.requireCategory(request.categoryId());
        product.setCategoryId(category.getId());
        product.setName(request.name().trim());
        product.setDescription(normalize(request.description()));
        product.setImageUrl(normalize(request.imageUrl()));
        product.setPrice(request.price());
        productMapper.updateById(product);
        return adminGet(id);
    }

    @Transactional
    public ProductView changeStatus(Long id, ProductStatusRequest request) {
        Product product = requireProduct(id);
        product.setStatus(ProductStatus.parse(request.status()).name());
        productMapper.updateById(product);
        return adminGet(id);
    }

    public ProductView adminGet(Long id) {
        return toView(requireProduct(id));
    }

    public PageResult<ProductView> adminPage(long page, long size, Long categoryId, String keyword, String status) {
        ProductStatus statusFilter = status == null || status.isBlank() ? null : ProductStatus.parse(status);
        LambdaQueryWrapper<Product> query = Wrappers.<Product>lambdaQuery()
                .eq(categoryId != null, Product::getCategoryId, categoryId)
                .eq(statusFilter != null, Product::getStatus, statusFilter == null ? null : statusFilter.name())
                .like(keyword != null && !keyword.isBlank(), Product::getName, keyword == null ? "" : keyword.trim())
                .orderByDesc(Product::getId);
        Page<Product> result = productMapper.selectPage(new Page<>(page, size), query);
        return new PageResult<>(toViews(result.getRecords()), result.getTotal(), page, size);
    }

    public PageResult<ProductView> publicPage(long page, long size, Long categoryId, String keyword) {
        LambdaQueryWrapper<Product> query = Wrappers.<Product>lambdaQuery()
                .eq(Product::getStatus, ProductStatus.ON_SALE.name())
                .eq(categoryId != null, Product::getCategoryId, categoryId)
                .like(keyword != null && !keyword.isBlank(), Product::getName, keyword == null ? "" : keyword.trim())
                .orderByDesc(Product::getId);
        Page<Product> result = productMapper.selectPage(new Page<>(page, size), query);
        return new PageResult<>(toViews(result.getRecords()), result.getTotal(), page, size);
    }

    public ProductView publicGet(Long id) {
        Product product = productMapper.selectById(id);
        if (product == null || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在或已下架");
        }
        return toView(product);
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
        Inventory inventory = inventoryMapper.selectById(productId);
        return new InventoryView(productId, inventory.getStock());
    }

    private Product requireProduct(Long id) {
        Product product = productMapper.selectById(id);
        if (product == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        return product;
    }

    private ProductView toView(Product product) {
        Category category = categoryMapper.selectById(product.getCategoryId());
        Inventory inventory = inventoryMapper.selectById(product.getId());
        return toView(product, category == null ? "" : category.getName(), inventory);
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
        return products.stream()
                .map(product -> toView(
                        product,
                        categoryNames.getOrDefault(product.getCategoryId(), ""),
                        inventories.get(product.getId())))
                .toList();
    }

    private ProductView toView(Product product, String categoryName, Inventory inventory) {
        return new ProductView(
                product.getId(),
                product.getCategoryId(),
                categoryName,
                product.getName(),
                product.getDescription(),
                product.getImageUrl(),
                product.getPrice(),
                inventory == null ? 0 : inventory.getStock(),
                product.getStatus(),
                product.getCreatedAt(),
                product.getUpdatedAt());
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}

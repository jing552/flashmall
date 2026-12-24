package com.flashmall.product.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.dto.CategorySaveRequest;
import com.flashmall.product.entity.Category;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.CategoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.vo.CategoryView;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private static final Logger log = LoggerFactory.getLogger(CategoryService.class);

    private final CategoryMapper categoryMapper;
    private final ProductMapper productMapper;
    private final ProductCacheService cacheService;
    private final ObjectMapper objectMapper;
    private final JavaType categoryListType;

    public CategoryService(CategoryMapper categoryMapper, ProductMapper productMapper,
                           ProductCacheService cacheService, ObjectMapper objectMapper) {
        this.categoryMapper = categoryMapper;
        this.productMapper = productMapper;
        this.cacheService = cacheService;
        this.objectMapper = objectMapper;
        this.categoryListType = objectMapper.getTypeFactory().constructCollectionType(List.class, CategoryView.class);
    }

    public List<CategoryView> list() {
        String cacheKey = cacheService.categoriesKey();
        String raw = cacheService.getRaw("categories", cacheKey);
        if (raw != null) {
            try {
                return objectMapper.readValue(raw, categoryListType);
            } catch (JsonProcessingException ex) {
                cacheService.delete(cacheKey);
            }
        }
        List<CategoryView> views = categoryMapper.selectList(Wrappers.<Category>lambdaQuery()
                        .orderByAsc(Category::getSortOrder)
                        .orderByAsc(Category::getId))
                .stream()
                .map(CategoryView::from)
                .toList();
        try {
            cacheService.putRaw(cacheKey, objectMapper.writeValueAsString(views), cacheService.categoryTtl());
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialise category cache: {}", ex.getMessage());
        }
        return views;
    }

    @Transactional
    public CategoryView create(CategorySaveRequest request) {
        String name = request.name().trim();
        ensureNameAvailable(name, null);
        Category category = new Category();
        category.setName(name);
        category.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        try {
            categoryMapper.insert(category);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "分类名称已存在");
        }
        cacheService.evictCategories();
        return CategoryView.from(categoryMapper.selectById(category.getId()));
    }

    @Transactional
    public CategoryView update(Long id, CategorySaveRequest request) {
        Category existing = requireCategory(id);
        String name = request.name().trim();
        ensureNameAvailable(name, id);
        existing.setName(name);
        if (request.sortOrder() != null) {
            existing.setSortOrder(request.sortOrder());
        }
        try {
            categoryMapper.updateById(existing);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "分类名称已存在");
        }
        cacheService.evictCategories();
        cacheService.bumpProductVersion();
        return CategoryView.from(categoryMapper.selectById(id));
    }

    @Transactional
    public void delete(Long id) {
        requireCategory(id);
        long productCount = productMapper.selectCount(
                Wrappers.<Product>lambdaQuery().eq(Product::getCategoryId, id));
        if (productCount > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该分类下存在商品，无法删除");
        }
        categoryMapper.deleteById(id);
        cacheService.evictCategories();
        cacheService.bumpProductVersion();
    }

    public Category requireCategory(Long id) {
        Category category = categoryMapper.selectById(id);
        if (category == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        return category;
    }

    private void ensureNameAvailable(String name, Long excludeId) {
        long count = categoryMapper.selectCount(Wrappers.<Category>lambdaQuery()
                .eq(Category::getName, name)
                .ne(excludeId != null, Category::getId, excludeId));
        if (count > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "分类名称已存在");
        }
    }
}

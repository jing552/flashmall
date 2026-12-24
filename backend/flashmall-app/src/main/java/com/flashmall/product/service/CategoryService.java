package com.flashmall.product.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.dto.CategorySaveRequest;
import com.flashmall.product.entity.Category;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.CategoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.vo.CategoryView;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private final CategoryMapper categoryMapper;
    private final ProductMapper productMapper;

    public CategoryService(CategoryMapper categoryMapper, ProductMapper productMapper) {
        this.categoryMapper = categoryMapper;
        this.productMapper = productMapper;
    }

    public List<CategoryView> list() {
        return categoryMapper.selectList(Wrappers.<Category>lambdaQuery()
                        .orderByAsc(Category::getSortOrder)
                        .orderByAsc(Category::getId))
                .stream()
                .map(CategoryView::from)
                .toList();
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

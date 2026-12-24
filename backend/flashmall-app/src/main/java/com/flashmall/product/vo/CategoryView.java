package com.flashmall.product.vo;

import com.flashmall.product.entity.Category;

public record CategoryView(Long id, String name, int sortOrder) {

    public static CategoryView from(Category category) {
        return new CategoryView(category.getId(), category.getName(), category.getSortOrder());
    }
}

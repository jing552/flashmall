package com.flashmall.product.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.product.service.CategoryService;
import com.flashmall.product.vo.CategoryView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    public ApiResponse<List<CategoryView>> list() {
        return ApiResponse.ok(categoryService.list());
    }
}

package com.flashmall.product.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.product.service.ProductService;
import com.flashmall.product.vo.ProductView;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public ApiResponse<PageResult<ProductView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Long shopId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false)
            @DecimalMin(value = "0", message = "最低价不能小于 0") BigDecimal minPrice,
            @RequestParam(required = false)
            @DecimalMin(value = "0", message = "最高价不能小于 0") BigDecimal maxPrice,
            @RequestParam(required = false) Boolean inStockOnly) {
        return ApiResponse.ok(productService.publicPage(
                page, size, categoryId, shopId, keyword, sort, minPrice, maxPrice, inStockOnly));
    }

    @GetMapping("/recommendations")
    public ApiResponse<List<ProductView>> recommendations(
            @RequestParam(required = false) String keywords,
            @RequestParam(defaultValue = "16")
            @Min(value = 1, message = "推荐数量不能小于 1")
            @Max(value = 24, message = "推荐数量不能超过 24") int limit) {
        return ApiResponse.ok(productService.recommendations(keywords, limit));
    }

    @GetMapping("/{id}")
    public ApiResponse<ProductView> detail(@PathVariable Long id) {
        return ApiResponse.ok(productService.publicGet(id));
    }
}

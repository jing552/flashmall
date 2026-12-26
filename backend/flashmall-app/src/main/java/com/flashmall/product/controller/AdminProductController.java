package com.flashmall.product.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.product.dto.InventoryUpdateRequest;
import com.flashmall.product.dto.ProductCreateRequest;
import com.flashmall.product.dto.ProductStatusRequest;
import com.flashmall.product.dto.ProductUpdateRequest;
import com.flashmall.product.dto.SkuStockRequest;
import com.flashmall.product.service.ProductService;
import com.flashmall.product.vo.InventoryView;
import com.flashmall.product.vo.ProductView;
import com.flashmall.product.vo.SkuStockView;
import com.flashmall.shop.service.ShopService;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/products")
public class AdminProductController {

    private final ProductService productService;
    private final ShopService shopService;

    public AdminProductController(ProductService productService, ShopService shopService) {
        this.productService = productService;
        this.shopService = shopService;
    }

    @GetMapping
    public ApiResponse<PageResult<ProductView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(productService.adminPage(page, size, categoryId, keyword, status));
    }

    @PostMapping
    public ApiResponse<ProductView> create(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                           @Valid @RequestBody ProductCreateRequest request) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(productService.create(request, shopId));
    }

    @GetMapping("/{id}")
    public ApiResponse<ProductView> detail(@PathVariable Long id) {
        return ApiResponse.ok(productService.adminGet(id));
    }

    @PutMapping("/{id}")
    public ApiResponse<ProductView> update(@PathVariable Long id, @Valid @RequestBody ProductUpdateRequest request) {
        return ApiResponse.ok(productService.update(id, request));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<ProductView> changeStatus(@PathVariable Long id,
                                                 @Valid @RequestBody ProductStatusRequest request) {
        return ApiResponse.ok(productService.changeStatus(id, request));
    }

    @GetMapping("/{id}/inventory")
    public ApiResponse<InventoryView> inventory(@PathVariable Long id) {
        return ApiResponse.ok(productService.getInventory(id));
    }

    @PutMapping("/{id}/inventory")
    public ApiResponse<InventoryView> updateInventory(@PathVariable Long id,
                                                      @Valid @RequestBody InventoryUpdateRequest request) {
        return ApiResponse.ok(productService.updateInventory(id, request));
    }

    @PutMapping("/{id}/skus/{skuId}/inventory")
    public ApiResponse<SkuStockView> updateSkuInventory(@PathVariable Long id, @PathVariable Long skuId,
                                                        @Valid @RequestBody SkuStockRequest request) {
        return ApiResponse.ok(productService.updateSkuStock(id, skuId, request));
    }
}

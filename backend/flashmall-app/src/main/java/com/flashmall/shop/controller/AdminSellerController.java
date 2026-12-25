package com.flashmall.shop.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.shop.dto.SellerCreateRequest;
import com.flashmall.shop.service.ShopService;
import com.flashmall.shop.vo.SellerView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/sellers")
public class AdminSellerController {

    private final ShopService shopService;

    public AdminSellerController(ShopService shopService) {
        this.shopService = shopService;
    }

    @GetMapping
    public ApiResponse<PageResult<SellerView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(shopService.pageSellers(page, size, keyword));
    }

    @PostMapping
    public ApiResponse<SellerView> create(@Valid @RequestBody SellerCreateRequest request) {
        return ApiResponse.ok(shopService.createSeller(request));
    }
}

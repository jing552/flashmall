package com.flashmall.shop.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.shop.service.ShopService;
import com.flashmall.shop.vo.ShopPublicView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/shops")
public class ShopController {

    private final ShopService shopService;

    public ShopController(ShopService shopService) {
        this.shopService = shopService;
    }

    @GetMapping
    public ApiResponse<List<ShopPublicView>> list(@RequestParam(required = false) String keyword) {
        return ApiResponse.ok(shopService.publicList(keyword));
    }

    @GetMapping("/{id}")
    public ApiResponse<ShopPublicView> detail(@PathVariable Long id) {
        return ApiResponse.ok(shopService.publicView(id));
    }
}

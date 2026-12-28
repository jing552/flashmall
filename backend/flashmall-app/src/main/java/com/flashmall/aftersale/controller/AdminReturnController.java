package com.flashmall.aftersale.controller;

import com.flashmall.aftersale.service.OrderReturnService;
import com.flashmall.aftersale.vo.OrderReturnView;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/returns")
public class AdminReturnController {

    private final OrderReturnService orderReturnService;

    public AdminReturnController(OrderReturnService orderReturnService) {
        this.orderReturnService = orderReturnService;
    }

    @GetMapping
    public ApiResponse<PageResult<OrderReturnView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long shopId,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(orderReturnService.pageForAdmin(page, size, status, shopId, keyword));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderReturnView> detail(@PathVariable Long id) {
        return ApiResponse.ok(orderReturnService.getForAdmin(id));
    }
}

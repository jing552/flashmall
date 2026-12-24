package com.flashmall.order.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.order.service.OrderQueryService;
import com.flashmall.order.service.OrderService;
import com.flashmall.order.vo.OrderView;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/orders")
public class AdminOrderController {

    private final OrderQueryService orderQueryService;
    private final OrderService orderService;

    public AdminOrderController(OrderQueryService orderQueryService, OrderService orderService) {
        this.orderQueryService = orderQueryService;
        this.orderService = orderService;
    }

    @GetMapping
    public ApiResponse<PageResult<OrderView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(orderQueryService.pageForAdmin(page, size, status, keyword));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderView> detail(@PathVariable Long id) {
        return ApiResponse.ok(orderQueryService.getAdminView(id));
    }

    @PostMapping("/{id}/ship")
    public ApiResponse<OrderView> ship(@PathVariable Long id) {
        return ApiResponse.ok(orderService.ship(id));
    }
}

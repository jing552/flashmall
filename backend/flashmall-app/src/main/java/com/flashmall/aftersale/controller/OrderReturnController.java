package com.flashmall.aftersale.controller;

import com.flashmall.aftersale.dto.ApplyReturnRequest;
import com.flashmall.aftersale.dto.ShipReturnRequest;
import com.flashmall.aftersale.service.OrderReturnService;
import com.flashmall.aftersale.vo.OrderReturnView;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api")
public class OrderReturnController {

    private final OrderReturnService orderReturnService;

    public OrderReturnController(OrderReturnService orderReturnService) {
        this.orderReturnService = orderReturnService;
    }

    @PostMapping("/orders/{orderId}/items/{itemId}/returns")
    public ApiResponse<OrderReturnView> apply(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                              @PathVariable Long orderId,
                                              @PathVariable Long itemId,
                                              @Valid @RequestBody ApplyReturnRequest request) {
        return ApiResponse.ok(orderReturnService.apply(currentUser.id(), orderId, itemId, request));
    }

    @GetMapping("/returns")
    public ApiResponse<PageResult<OrderReturnView>> page(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(orderReturnService.pageForUser(currentUser.id(), page, size, status));
    }

    @GetMapping("/returns/{id}")
    public ApiResponse<OrderReturnView> detail(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                               @PathVariable Long id) {
        return ApiResponse.ok(orderReturnService.getOwned(currentUser.id(), id));
    }

    @PostMapping("/returns/{id}/cancel")
    public ApiResponse<OrderReturnView> cancel(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                               @PathVariable Long id) {
        return ApiResponse.ok(orderReturnService.cancel(currentUser.id(), id));
    }

    @PostMapping("/returns/{id}/ship")
    public ApiResponse<OrderReturnView> shipBack(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                 @PathVariable Long id,
                                                 @Valid @RequestBody ShipReturnRequest request) {
        return ApiResponse.ok(orderReturnService.shipBack(currentUser.id(), id, request));
    }
}

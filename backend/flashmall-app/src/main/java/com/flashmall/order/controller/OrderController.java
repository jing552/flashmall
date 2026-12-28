package com.flashmall.order.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.order.dto.CreateOrderRequest;
import com.flashmall.order.service.OrderCancellationService;
import com.flashmall.order.service.OrderQueryService;
import com.flashmall.order.service.OrderService;
import com.flashmall.order.service.OrderSubmissionService;
import com.flashmall.order.vo.CreateOrderResponse;
import com.flashmall.order.vo.OrderActiveCountView;
import com.flashmall.order.vo.OrderView;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderQueryService orderQueryService;
    private final OrderCancellationService orderCancellationService;
    private final OrderSubmissionService orderSubmissionService;

    public OrderController(OrderService orderService, OrderQueryService orderQueryService,
                           OrderCancellationService orderCancellationService,
                           OrderSubmissionService orderSubmissionService) {
        this.orderService = orderService;
        this.orderQueryService = orderQueryService;
        this.orderCancellationService = orderCancellationService;
        this.orderSubmissionService = orderSubmissionService;
    }

    @PostMapping
    public ApiResponse<CreateOrderResponse> create(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        return ApiResponse.ok(orderSubmissionService.submit(currentUser.id(), request, idempotencyKey));
    }

    @GetMapping("/submissions/{orderNo}")
    public ApiResponse<CreateOrderResponse> submission(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable String orderNo) {
        return ApiResponse.ok(orderSubmissionService.getSubmission(currentUser.id(), orderNo));
    }

    @GetMapping
    public ApiResponse<PageResult<OrderView>> page(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(orderQueryService.pageForUser(currentUser.id(), page, size, status));
    }

    @GetMapping("/active-count")
    public ApiResponse<OrderActiveCountView> activeCount(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(new OrderActiveCountView(orderQueryService.activeCount(currentUser.id())));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderView> detail(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                         @PathVariable Long id) {
        return ApiResponse.ok(orderQueryService.getOwnedView(currentUser.id(), id));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<OrderView> cancel(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                         @PathVariable Long id) {
        return ApiResponse.ok(orderCancellationService.cancelByUser(currentUser.id(), id));
    }

    @PostMapping("/{orderId}/sub-orders/{subOrderId}/confirm")
    public ApiResponse<OrderView> confirmSubOrder(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                  @PathVariable Long orderId,
                                                  @PathVariable Long subOrderId) {
        return ApiResponse.ok(orderService.confirmSubOrder(currentUser.id(), orderId, subOrderId));
    }
}

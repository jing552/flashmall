package com.flashmall.cart.controller;

import com.flashmall.cart.dto.CartItemRequest;
import com.flashmall.cart.dto.CartQuantityRequest;
import com.flashmall.cart.service.CartService;
import com.flashmall.cart.vo.CartView;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cart")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public ApiResponse<CartView> getCart(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(cartService.getCart(currentUser.id()));
    }

    @PostMapping("/items")
    public ApiResponse<CartView> addItem(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                         @Valid @RequestBody CartItemRequest request) {
        return ApiResponse.ok(cartService.addItem(currentUser.id(), request));
    }

    @PutMapping("/items/{productId}")
    public ApiResponse<CartView> updateItem(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                            @PathVariable Long productId,
                                            @Valid @RequestBody CartQuantityRequest request) {
        return ApiResponse.ok(cartService.updateItem(currentUser.id(), productId, request.quantity()));
    }

    @DeleteMapping("/items/{productId}")
    public ApiResponse<Void> removeItem(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                        @PathVariable Long productId) {
        cartService.removeItem(currentUser.id(), productId);
        return ApiResponse.ok();
    }

    @DeleteMapping
    public ApiResponse<Void> clear(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        cartService.clear(currentUser.id());
        return ApiResponse.ok();
    }
}

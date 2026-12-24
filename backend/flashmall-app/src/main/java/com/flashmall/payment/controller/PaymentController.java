package com.flashmall.payment.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.payment.service.PaymentService;
import com.flashmall.payment.vo.PaymentView;
import com.flashmall.user.security.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/{id}/pay")
    public ApiResponse<PaymentView> pay(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                        @PathVariable Long id) {
        return ApiResponse.ok(paymentService.pay(currentUser.id(), id));
    }
}

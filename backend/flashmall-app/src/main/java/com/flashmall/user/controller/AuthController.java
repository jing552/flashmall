package com.flashmall.user.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.user.dto.LoginRequest;
import com.flashmall.user.dto.LogoutRequest;
import com.flashmall.user.dto.RefreshTokenRequest;
import com.flashmall.user.dto.RegisterRequest;
import com.flashmall.user.dto.ResetPasswordRequest;
import com.flashmall.user.dto.SmsCodeRequest;
import com.flashmall.user.security.AuthenticatedUser;
import com.flashmall.user.service.AuthService;
import com.flashmall.user.service.SmsCodeService;
import com.flashmall.user.vo.AuthResponse;
import com.flashmall.user.vo.SmsCodeView;
import com.flashmall.user.vo.UserView;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final SmsCodeService smsCodeService;

    public AuthController(AuthService authService, SmsCodeService smsCodeService) {
        this.authService = authService;
        this.smsCodeService = smsCodeService;
    }

    @PostMapping("/sms-code")
    public ApiResponse<SmsCodeView> sendSmsCode(@Valid @RequestBody SmsCodeRequest request) {
        return ApiResponse.ok(smsCodeService.sendRegisterCode(request.phone()));
    }

    @PostMapping("/password-reset/sms-code")
    public ApiResponse<SmsCodeView> sendPasswordResetCode(@Valid @RequestBody SmsCodeRequest request) {
        return ApiResponse.ok(smsCodeService.sendPasswordResetCode(request.phone()));
    }

    @PostMapping("/password-reset")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request);
        return ApiResponse.ok();
    }

    @PostMapping("/register")
    public ApiResponse<UserView> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ApiResponse.ok(authService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestBody(required = false) LogoutRequest request) {
        authService.logout(currentUser, request == null ? null : request.refreshToken());
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<UserView> me(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(authService.me(currentUser.id()));
    }
}

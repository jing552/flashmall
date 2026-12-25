package com.flashmall.user.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.user.dto.AddressSaveRequest;
import com.flashmall.user.dto.ChangePasswordRequest;
import com.flashmall.user.dto.UpdateProfileRequest;
import com.flashmall.user.security.AuthenticatedUser;
import com.flashmall.user.service.AddressService;
import com.flashmall.user.service.UserProfileService;
import com.flashmall.user.vo.AddressView;
import com.flashmall.user.vo.UserProfileView;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/user")
public class UserCenterController {

    private final UserProfileService userProfileService;
    private final AddressService addressService;

    public UserCenterController(UserProfileService userProfileService, AddressService addressService) {
        this.userProfileService = userProfileService;
        this.addressService = addressService;
    }

    @GetMapping("/profile")
    public ApiResponse<UserProfileView> profile(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(userProfileService.get(currentUser.id()));
    }

    @PutMapping("/profile")
    public ApiResponse<UserProfileView> updateProfile(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok(userProfileService.updateProfile(currentUser.id(), request));
    }

    @PutMapping("/password")
    public ApiResponse<Void> changePassword(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody ChangePasswordRequest request) {
        userProfileService.changePassword(currentUser.id(), request);
        return ApiResponse.ok();
    }

    @GetMapping("/addresses")
    public ApiResponse<List<AddressView>> addresses(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(addressService.list(currentUser.id()));
    }

    @PostMapping("/addresses")
    public ApiResponse<AddressView> createAddress(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody AddressSaveRequest request) {
        return ApiResponse.ok(addressService.create(currentUser.id(), request));
    }

    @PutMapping("/addresses/{id}")
    public ApiResponse<AddressView> updateAddress(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id,
            @Valid @RequestBody AddressSaveRequest request) {
        return ApiResponse.ok(addressService.update(currentUser.id(), id, request));
    }

    @DeleteMapping("/addresses/{id}")
    public ApiResponse<Void> deleteAddress(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id) {
        addressService.delete(currentUser.id(), id);
        return ApiResponse.ok();
    }

    @PutMapping("/addresses/{id}/default")
    public ApiResponse<AddressView> setDefaultAddress(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id) {
        return ApiResponse.ok(addressService.setDefault(currentUser.id(), id));
    }
}

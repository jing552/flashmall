package com.flashmall.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import com.flashmall.user.dto.LoginRequest;
import com.flashmall.user.dto.RegisterRequest;
import com.flashmall.user.dto.ResetPasswordRequest;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import com.flashmall.user.security.AuthenticatedUser;
import com.flashmall.user.security.TokenService;
import com.flashmall.user.vo.AuthResponse;
import com.flashmall.user.vo.UserView;
import java.time.LocalDateTime;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final String ROLE_USER = "USER";

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final ShopMapper shopMapper;
    private final SmsCodeService smsCodeService;

    public AuthService(UserMapper userMapper, PasswordEncoder passwordEncoder, TokenService tokenService,
                       ShopMapper shopMapper, SmsCodeService smsCodeService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.shopMapper = shopMapper;
        this.smsCodeService = smsCodeService;
    }

    @Transactional
    public UserView register(RegisterRequest request) {
        String username = request.username().trim();
        String phone = request.phone().trim();
        String smsCode = request.smsCode().trim();
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getUsername, username)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该账号已被注册，请直接登录或更换账号");
        }
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getPhone, phone)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该手机号已被注册，请直接登录或更换手机号");
        }
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getPhone, username)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该账号已被使用，请更换账号");
        }
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getUsername, phone)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该手机号已被使用，请更换手机号");
        }
        smsCodeService.verifyRegisterCode(phone, smsCode);

        User user = new User();
        user.setUsername(username);
        user.setPhone(phone);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        String nickname = request.nickname() == null || request.nickname().isBlank()
                ? username
                : request.nickname().trim();
        user.setNickname(nickname);
        user.setRole(ROLE_USER);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "账号或手机号已被注册，请检查后重试");
        }
        return UserView.from(user, null);
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        String phone = request.phone().trim();
        User user = userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getPhone, phone));
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "该手机号尚未注册，请核对手机号或先注册账号");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "新密码不能与原密码相同");
        }
        smsCodeService.verifyPasswordResetCode(phone, request.smsCode().trim());
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    public AuthResponse login(LoginRequest request) {
        String identifier = request.username().trim();
        User user = userMapper.selectOne(
                Wrappers.<User>lambdaQuery().eq(User::getUsername, identifier));
        if (user == null) {
            user = userMapper.selectOne(
                    Wrappers.<User>lambdaQuery().eq(User::getPhone, identifier));
        }
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "账号或密码错误，请检查后重试");
        }
        return issueTokens(user);
    }

    public AuthResponse refresh(String refreshToken) {
        Long userId = tokenService.consumeRefreshToken(refreshToken)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "刷新令牌无效或已过期"));
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户不存在或已失效");
        }
        return issueTokens(user);
    }

    public void logout(AuthenticatedUser currentUser, String refreshToken) {
        tokenService.blacklistAccessToken(currentUser.tokenId(), currentUser.expiresAt());
        if (refreshToken != null && !refreshToken.isBlank()) {
            tokenService.revokeRefreshToken(refreshToken);
        }
    }

    public UserView me(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户不存在");
        }
        return toView(user);
    }

    private AuthResponse issueTokens(User user) {
        TokenService.AccessToken accessToken = tokenService.createAccessToken(user);
        String refreshToken = tokenService.createRefreshToken(user.getId());
        return new AuthResponse(
                accessToken.token(),
                refreshToken,
                "Bearer",
                tokenService.accessTokenTtl().toSeconds(),
                toView(user));
    }

    private UserView toView(User user) {
        Long shopId = null;
        if ("SELLER".equals(user.getRole()) || "ADMIN".equals(user.getRole())) {
            Shop shop = shopMapper.selectOne(Wrappers.<Shop>lambdaQuery()
                    .eq(Shop::getSellerUserId, user.getId()));
            shopId = shop == null ? null : shop.getId();
        }
        return UserView.from(user, shopId);
    }
}

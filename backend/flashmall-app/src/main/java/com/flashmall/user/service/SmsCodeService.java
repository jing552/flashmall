package com.flashmall.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.user.AuthProperties;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import com.flashmall.user.vo.SmsCodeView;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Registration SMS verification codes.
 *
 * <p>The current demo provider does not call a third-party SMS gateway; it stores a fixed
 * configurable code ({@code 111111} by default) in Redis with TTL, resend cooldown and one-time
 * consumption. Replacing {@link #sendCode} with a real provider keeps the verification flow intact.
 */
@Service
public class SmsCodeService {

    private static final Logger log = LoggerFactory.getLogger(SmsCodeService.class);
    private static final String CODE_KEY_PREFIX = "flashmall:auth:sms:register:code:";
    private static final String COOLDOWN_KEY_PREFIX = "flashmall:auth:sms:register:cooldown:";
    private static final String RESET_CODE_KEY_PREFIX = "flashmall:auth:sms:reset:code:";
    private static final String RESET_COOLDOWN_KEY_PREFIX = "flashmall:auth:sms:reset:cooldown:";

    private final AuthProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final UserMapper userMapper;

    public SmsCodeService(AuthProperties properties, StringRedisTemplate redisTemplate,
                          UserMapper userMapper) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.userMapper = userMapper;
    }

    public SmsCodeView sendRegisterCode(String rawPhone) {
        String phone = rawPhone.trim();
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getPhone, phone)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该手机号已被注册，请直接登录或更换手机号");
        }
        return issueCode(phone, CODE_KEY_PREFIX, COOLDOWN_KEY_PREFIX, "registration");
    }

    public SmsCodeView sendPasswordResetCode(String rawPhone) {
        String phone = rawPhone.trim();
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getPhone, phone)) == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "该手机号尚未注册，请核对手机号或先注册账号");
        }
        return issueCode(phone, RESET_CODE_KEY_PREFIX, RESET_COOLDOWN_KEY_PREFIX, "password reset");
    }

    public void verifyRegisterCode(String rawPhone, String rawCode) {
        verifyCode(rawPhone, rawCode, CODE_KEY_PREFIX);
    }

    public void verifyPasswordResetCode(String rawPhone, String rawCode) {
        verifyCode(rawPhone, rawCode, RESET_CODE_KEY_PREFIX);
    }

    private SmsCodeView issueCode(String phone, String codeKeyPrefix, String cooldownKeyPrefix, String purpose) {
        String cooldownKey = cooldownKeyPrefix + phone;
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                cooldownKey, "1", properties.smsResendInterval());
        if (!Boolean.TRUE.equals(acquired)) {
            Long ttl = redisTemplate.getExpire(cooldownKey, TimeUnit.SECONDS);
            long waitSeconds = ttl == null || ttl <= 0 ? 1 : ttl;
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                    "验证码发送过于频繁，请 " + waitSeconds + " 秒后再试");
        }
        String code = properties.mockSmsCode();
        redisTemplate.opsForValue().set(codeKeyPrefix + phone, code, properties.smsCodeTtl());
        log.info("Mock {} SMS code issued for phone ending {}", purpose, phone.substring(phone.length() - 4));
        return new SmsCodeView(
                (int) properties.smsCodeTtl().toSeconds(),
                (int) properties.smsResendInterval().toSeconds(),
                code);
    }

    private void verifyCode(String rawPhone, String rawCode, String codeKeyPrefix) {
        String phone = rawPhone.trim();
        String code = rawCode.trim();
        String key = codeKeyPrefix + phone;
        String stored = redisTemplate.opsForValue().get(key);
        if (stored == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "验证码已失效，请重新获取");
        }
        if (!stored.equals(code)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "验证码不正确，请重新输入");
        }
        redisTemplate.delete(key);
    }
}

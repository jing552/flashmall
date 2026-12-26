package com.flashmall.user.vo;

public record SmsCodeView(int expiresIn, int resendAfter, String demoCode) {
}

package com.flashmall.order.mq;

import java.math.BigDecimal;

public record OrderCreateShopDiscount(Long shopId, BigDecimal discountAmount) {
}

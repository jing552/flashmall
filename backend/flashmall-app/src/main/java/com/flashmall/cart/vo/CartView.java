package com.flashmall.cart.vo;

import java.math.BigDecimal;
import java.util.List;

public record CartView(List<CartItemView> items, int totalQuantity, BigDecimal totalAmount) {
}

package com.flashmall.order.vo;

/**
 * Result of an asynchronous order submission. {@code id} is null while the order is still being
 * created by the MQ consumer; {@code status} is {@code CREATING} or the persisted order status.
 */
public record CreateOrderResponse(Long id, String orderNo, String status) {
}

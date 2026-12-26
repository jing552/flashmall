ALTER TABLE coupons
    ADD COLUMN scope_type VARCHAR(20) NOT NULL DEFAULT 'ALL' AFTER discount_amount,
    ADD COLUMN scope_id BIGINT NULL AFTER scope_type,
    ADD COLUMN stackable TINYINT(1) NOT NULL DEFAULT 0 AFTER scope_id,
    ADD COLUMN exclude_seckill TINYINT(1) NOT NULL DEFAULT 0 AFTER stackable,
    ADD KEY idx_coupons_scope (scope_type, scope_id);

CREATE TABLE order_coupons (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    user_coupon_id BIGINT NOT NULL,
    coupon_id BIGINT NULL,
    coupon_name VARCHAR(100) NOT NULL,
    discount_amount DECIMAL(10, 2) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_coupons_order_user_coupon (order_id, user_coupon_id),
    KEY idx_order_coupons_user_coupon (user_coupon_id),
    KEY idx_order_coupons_coupon (coupon_id),
    CONSTRAINT fk_order_coupons_order FOREIGN KEY (order_id) REFERENCES orders (id),
    CONSTRAINT fk_order_coupons_user_coupon FOREIGN KEY (user_coupon_id) REFERENCES user_coupons (id),
    CONSTRAINT fk_order_coupons_coupon FOREIGN KEY (coupon_id) REFERENCES coupons (id),
    CONSTRAINT chk_order_coupons_discount CHECK (discount_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO order_coupons (order_id, user_coupon_id, coupon_id, coupon_name, discount_amount, created_at)
SELECT o.id, o.user_coupon_id, uc.coupon_id, o.coupon_name, o.discount_amount, o.created_at
FROM orders o
JOIN user_coupons uc ON uc.id = o.user_coupon_id
WHERE o.user_coupon_id IS NOT NULL
  AND o.discount_amount > 0;

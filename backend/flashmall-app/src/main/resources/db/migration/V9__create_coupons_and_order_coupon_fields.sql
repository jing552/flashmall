CREATE TABLE coupons (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    threshold_amount DECIMAL(10, 2) NOT NULL DEFAULT 0.00,
    discount_amount DECIMAL(10, 2) NOT NULL,
    total_quantity INT NOT NULL,
    claimed_count INT NOT NULL DEFAULT 0,
    claim_start DATETIME(3) NOT NULL,
    claim_end DATETIME(3) NOT NULL,
    valid_start DATETIME(3) NOT NULL,
    valid_end DATETIME(3) NOT NULL,
    description VARCHAR(255) NOT NULL DEFAULT '',
    status VARCHAR(20) NOT NULL DEFAULT 'ENABLED',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_coupons_status_time (status, claim_end, valid_end)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE user_coupons (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    coupon_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'UNUSED',
    order_id BIGINT NULL,
    locked_order_no VARCHAR(40) NULL,
    claimed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    used_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_coupons_user_coupon (user_id, coupon_id),
    KEY idx_user_coupons_user_status (user_id, status),
    KEY idx_user_coupons_coupon (coupon_id),
    KEY idx_user_coupons_lock (locked_order_no),
    CONSTRAINT fk_user_coupons_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_coupons_coupon FOREIGN KEY (coupon_id) REFERENCES coupons (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE orders
    ADD COLUMN original_amount DECIMAL(10, 2) NOT NULL DEFAULT 0.00 AFTER total_amount,
    ADD COLUMN discount_amount DECIMAL(10, 2) NOT NULL DEFAULT 0.00 AFTER original_amount,
    ADD COLUMN user_coupon_id BIGINT NULL AFTER discount_amount,
    ADD COLUMN coupon_name VARCHAR(100) NOT NULL DEFAULT '' AFTER user_coupon_id;

UPDATE orders
SET original_amount = total_amount
WHERE original_amount = 0.00;

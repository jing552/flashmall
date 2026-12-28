ALTER TABLE orders
    ADD COLUMN refunded_amount DECIMAL(12, 2) NOT NULL DEFAULT 0.00 AFTER total_amount;

ALTER TABLE order_sub_orders
    ADD COLUMN refunded_amount DECIMAL(12, 2) NOT NULL DEFAULT 0.00 AFTER total_amount;

ALTER TABLE order_items
    ADD COLUMN refunded_quantity INT NOT NULL DEFAULT 0 AFTER quantity;

CREATE TABLE order_returns (
    id BIGINT NOT NULL AUTO_INCREMENT,
    return_no VARCHAR(40) NOT NULL,
    order_id BIGINT NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    sub_order_id BIGINT NOT NULL,
    sub_order_no VARCHAR(64) NOT NULL,
    shop_id BIGINT NOT NULL,
    shop_name VARCHAR(50) NOT NULL,
    user_id BIGINT NOT NULL,
    order_item_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    product_name VARCHAR(120) NOT NULL,
    sku_name VARCHAR(255) NOT NULL DEFAULT '',
    image_url VARCHAR(500) NOT NULL DEFAULT '',
    quantity INT NOT NULL,
    refund_amount DECIMAL(12, 2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    reason VARCHAR(100) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    reject_reason VARCHAR(200) NOT NULL DEFAULT '',
    return_logistics_company VARCHAR(100) NOT NULL DEFAULT '',
    return_logistics_no VARCHAR(100) NOT NULL DEFAULT '',
    points_deducted INT NOT NULL DEFAULT 0,
    reviewed_at DATETIME(3) NULL,
    rejected_at DATETIME(3) NULL,
    returned_at DATETIME(3) NULL,
    completed_at DATETIME(3) NULL,
    cancelled_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_returns_no (return_no),
    KEY idx_order_returns_user_created (user_id, created_at),
    KEY idx_order_returns_shop_status (shop_id, status, created_at),
    KEY idx_order_returns_order (order_id),
    KEY idx_order_returns_item (order_item_id),
    CONSTRAINT fk_order_returns_order FOREIGN KEY (order_id) REFERENCES orders (id),
    CONSTRAINT fk_order_returns_sub_order FOREIGN KEY (sub_order_id) REFERENCES order_sub_orders (id),
    CONSTRAINT fk_order_returns_shop FOREIGN KEY (shop_id) REFERENCES shops (id),
    CONSTRAINT fk_order_returns_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_order_returns_item FOREIGN KEY (order_item_id) REFERENCES order_items (id),
    CONSTRAINT chk_order_returns_quantity CHECK (quantity > 0),
    CONSTRAINT chk_order_returns_refund CHECK (refund_amount >= 0),
    CONSTRAINT chk_order_returns_points CHECK (points_deducted >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

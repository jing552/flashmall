CREATE TABLE seckill_activities (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    product_id BIGINT NOT NULL,
    seckill_price DECIMAL(10, 2) NOT NULL,
    total_quantity INT NOT NULL,
    claimed_count INT NOT NULL DEFAULT 0,
    per_user_limit INT NOT NULL DEFAULT 1,
    start_time DATETIME(3) NOT NULL,
    end_time DATETIME(3) NOT NULL,
    description VARCHAR(255) NOT NULL DEFAULT '',
    status VARCHAR(20) NOT NULL DEFAULT 'ENABLED',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_seckill_activities_status_time (status, start_time, end_time),
    KEY idx_seckill_activities_product (product_id),
    CONSTRAINT fk_seckill_activities_product FOREIGN KEY (product_id) REFERENCES products (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE seckill_user_quotas (
    id BIGINT NOT NULL AUTO_INCREMENT,
    activity_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    used_quantity INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_seckill_user_quotas_activity_user (activity_id, user_id),
    CONSTRAINT fk_seckill_quotas_activity FOREIGN KEY (activity_id) REFERENCES seckill_activities (id),
    CONSTRAINT fk_seckill_quotas_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE seckill_orders (
    id BIGINT NOT NULL AUTO_INCREMENT,
    activity_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    order_no VARCHAR(40) NOT NULL,
    order_id BIGINT NULL,
    product_id BIGINT NOT NULL,
    seckill_price DECIMAL(10, 2) NOT NULL,
    quantity INT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'RESERVED',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_seckill_orders_order_no (order_no),
    KEY idx_seckill_orders_activity_user (activity_id, user_id, status),
    KEY idx_seckill_orders_order (order_id),
    CONSTRAINT fk_seckill_orders_activity FOREIGN KEY (activity_id) REFERENCES seckill_activities (id),
    CONSTRAINT fk_seckill_orders_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE orders
    ADD COLUMN seckill_activity_id BIGINT NULL AFTER coupon_name,
    ADD COLUMN seckill_name VARCHAR(100) NOT NULL DEFAULT '' AFTER seckill_activity_id;

INSERT INTO seckill_activities (name, product_id, seckill_price, total_quantity, claimed_count,
                                per_user_limit, start_time, end_time, description, status,
                                created_at, updated_at)
SELECT '机械键盘限时秒杀', p.id, 159.00, 20, 0, 1,
       DATE_SUB(NOW(3), INTERVAL 1 HOUR), DATE_ADD(NOW(3), INTERVAL 7 DAY),
       '机械键盘 Pro 限时特惠，数量有限，抢完即止', 'ENABLED', NOW(3), NOW(3)
FROM products p
WHERE p.name = '机械键盘 Pro' AND p.status = 'ON_SALE'
LIMIT 1;

INSERT INTO seckill_activities (name, product_id, seckill_price, total_quantity, claimed_count,
                                per_user_limit, start_time, end_time, description, status,
                                created_at, updated_at)
SELECT '防滑瑜伽垫限时秒杀', p.id, 99.00, 20, 0, 1,
       DATE_SUB(NOW(3), INTERVAL 1 HOUR), DATE_ADD(NOW(3), INTERVAL 7 DAY),
       '防滑瑜伽垫限时特惠，数量有限，抢完即止', 'ENABLED', NOW(3), NOW(3)
FROM products p
WHERE p.name = '防滑瑜伽垫' AND p.status = 'ON_SALE'
LIMIT 1;

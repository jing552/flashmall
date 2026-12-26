CREATE TABLE product_skus (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_id BIGINT NOT NULL,
    spec_values TEXT NOT NULL,
    spec_summary VARCHAR(255) NOT NULL DEFAULT '默认规格',
    price DECIMAL(10, 2) NOT NULL,
    stock INT NOT NULL DEFAULT 0,
    image_url VARCHAR(500) NOT NULL DEFAULT '',
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_product_skus_product_enabled (product_id, enabled),
    CONSTRAINT fk_product_skus_product FOREIGN KEY (product_id) REFERENCES products (id),
    CONSTRAINT chk_product_skus_price CHECK (price > 0),
    CONSTRAINT chk_product_skus_stock CHECK (stock >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO product_skus (product_id, spec_values, spec_summary, price, stock, image_url, enabled,
                          created_at, updated_at)
SELECT p.id, '[]', '默认规格', p.price, COALESCE(i.stock, 0), '', 1, NOW(3), NOW(3)
FROM products p
LEFT JOIN inventory i ON i.product_id = p.id
ORDER BY p.id;

UPDATE inventory i
SET stock = COALESCE((SELECT SUM(s.stock) FROM product_skus s
                      WHERE s.product_id = i.product_id AND s.enabled = 1), 0),
    updated_at = CURRENT_TIMESTAMP(3);

ALTER TABLE cart_items
    ADD COLUMN sku_id BIGINT NULL AFTER product_id;

UPDATE cart_items ci
JOIN product_skus s ON s.product_id = ci.product_id AND s.enabled = 1
SET ci.sku_id = s.id;

ALTER TABLE cart_items
    DROP INDEX uk_cart_items_user_product,
    MODIFY COLUMN sku_id BIGINT NOT NULL,
    ADD UNIQUE KEY uk_cart_items_user_sku (user_id, sku_id),
    ADD CONSTRAINT fk_cart_items_sku FOREIGN KEY (sku_id) REFERENCES product_skus (id);

ALTER TABLE order_items
    ADD COLUMN sku_id BIGINT NULL AFTER product_id,
    ADD COLUMN sku_name VARCHAR(255) NOT NULL DEFAULT '' AFTER product_name;

UPDATE order_items oi
JOIN product_skus s ON s.product_id = oi.product_id AND s.enabled = 1
SET oi.sku_id = s.id,
    oi.sku_name = s.spec_summary;

ALTER TABLE order_items
    DROP INDEX uk_order_items_order_product,
    MODIFY COLUMN sku_id BIGINT NOT NULL,
    ADD UNIQUE KEY uk_order_items_order_sku (order_id, sku_id),
    ADD KEY idx_order_items_sku (sku_id),
    ADD CONSTRAINT fk_order_items_sku FOREIGN KEY (sku_id) REFERENCES product_skus (id);

ALTER TABLE seckill_activities
    ADD COLUMN sku_id BIGINT NULL AFTER product_id;

UPDATE seckill_activities a
JOIN product_skus s ON s.product_id = a.product_id AND s.enabled = 1
SET a.sku_id = s.id;

ALTER TABLE seckill_activities
    MODIFY COLUMN sku_id BIGINT NOT NULL,
    ADD KEY idx_seckill_activities_sku (sku_id),
    ADD CONSTRAINT fk_seckill_activities_sku FOREIGN KEY (sku_id) REFERENCES product_skus (id);

ALTER TABLE seckill_orders
    ADD COLUMN sku_id BIGINT NULL AFTER product_id;

UPDATE seckill_orders so
JOIN seckill_activities a ON a.id = so.activity_id
SET so.sku_id = a.sku_id;

ALTER TABLE seckill_orders
    MODIFY COLUMN sku_id BIGINT NOT NULL,
    ADD KEY idx_seckill_orders_sku (sku_id),
    ADD CONSTRAINT fk_seckill_orders_sku FOREIGN KEY (sku_id) REFERENCES product_skus (id);

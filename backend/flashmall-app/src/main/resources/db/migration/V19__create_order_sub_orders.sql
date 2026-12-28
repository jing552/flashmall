CREATE TABLE order_sub_orders (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    sub_order_no VARCHAR(64) NOT NULL,
    shop_id BIGINT NOT NULL,
    shop_name VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    original_amount DECIMAL(12, 2) NOT NULL,
    discount_amount DECIMAL(12, 2) NOT NULL DEFAULT 0.00,
    total_amount DECIMAL(12, 2) NOT NULL,
    paid_at DATETIME(3) NULL,
    shipped_at DATETIME(3) NULL,
    received_at DATETIME(3) NULL,
    completed_at DATETIME(3) NULL,
    cancelled_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_sub_orders_no (sub_order_no),
    UNIQUE KEY uk_order_sub_orders_order_shop (order_id, shop_id),
    KEY idx_order_sub_orders_shop_status (shop_id, status),
    KEY idx_order_sub_orders_order (order_id),
    CONSTRAINT fk_order_sub_orders_order FOREIGN KEY (order_id) REFERENCES orders (id),
    CONSTRAINT fk_order_sub_orders_shop FOREIGN KEY (shop_id) REFERENCES shops (id),
    CONSTRAINT chk_order_sub_orders_amount CHECK (original_amount >= 0 AND discount_amount >= 0 AND total_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE order_items
    ADD COLUMN sub_order_id BIGINT NULL AFTER order_id,
    ADD KEY idx_order_items_sub_order (sub_order_id),
    ADD CONSTRAINT fk_order_items_sub_order FOREIGN KEY (sub_order_id) REFERENCES order_sub_orders (id);

INSERT INTO order_sub_orders (order_id, sub_order_no, shop_id, shop_name, status,
                              original_amount, discount_amount, total_amount,
                              paid_at, shipped_at, received_at, completed_at, cancelled_at,
                              created_at, updated_at)
SELECT o.id,
       CONCAT(o.order_no, '-S', s.id),
       s.id,
       s.name,
       CASE o.status
           WHEN 'PENDING_PAYMENT' THEN 'PENDING_PAYMENT'
           WHEN 'PAID' THEN 'PAID'
           WHEN 'SHIPPED' THEN 'SHIPPED'
           WHEN 'COMPLETED' THEN 'COMPLETED'
           WHEN 'CANCELLED' THEN 'CANCELLED'
           ELSE o.status
       END,
       agg.shop_amount,
       COALESCE(ROUND(o.discount_amount * agg.shop_amount / NULLIF(o.original_amount, 0), 2), 0.00),
       GREATEST(agg.shop_amount - COALESCE(ROUND(o.discount_amount * agg.shop_amount / NULLIF(o.original_amount, 0), 2), 0.00), 0.00),
       CASE WHEN o.status IN ('PAID', 'SHIPPED', 'COMPLETED') THEN o.paid_at ELSE NULL END,
       CASE WHEN o.status IN ('SHIPPED', 'COMPLETED') THEN COALESCE(o.shipped_at, o.completed_at, o.updated_at) ELSE NULL END,
       CASE WHEN o.status = 'COMPLETED' THEN COALESCE(o.completed_at, o.updated_at) ELSE NULL END,
       CASE WHEN o.status = 'COMPLETED' THEN COALESCE(o.completed_at, o.updated_at) ELSE NULL END,
       CASE WHEN o.status = 'CANCELLED' THEN COALESCE(o.cancelled_at, o.updated_at) ELSE NULL END,
       o.created_at,
       o.updated_at
FROM orders o
JOIN (
    SELECT oi.order_id, p.shop_id, SUM(oi.subtotal) AS shop_amount
    FROM order_items oi
    JOIN products p ON p.id = oi.product_id
    GROUP BY oi.order_id, p.shop_id
) agg ON agg.order_id = o.id
JOIN shops s ON s.id = agg.shop_id;

UPDATE order_items oi
JOIN products p ON p.id = oi.product_id
JOIN order_sub_orders so ON so.order_id = oi.order_id AND so.shop_id = p.shop_id
SET oi.sub_order_id = so.id
WHERE oi.sub_order_id IS NULL;

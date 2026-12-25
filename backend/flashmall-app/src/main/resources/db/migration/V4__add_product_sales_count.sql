ALTER TABLE products
    ADD COLUMN sales_count INT NOT NULL DEFAULT 0 AFTER status,
    ADD KEY idx_products_status_price (status, price),
    ADD KEY idx_products_status_sales (status, sales_count),
    ADD KEY idx_products_status_created (status, created_at);

UPDATE products p
LEFT JOIN (
    SELECT oi.product_id, SUM(oi.quantity) AS qty
    FROM order_items oi
    JOIN orders o ON oi.order_id = o.id
    WHERE o.status IN ('PAID', 'SHIPPED', 'COMPLETED')
    GROUP BY oi.product_id
) sales ON p.id = sales.product_id
SET p.sales_count = COALESCE(sales.qty, 0);

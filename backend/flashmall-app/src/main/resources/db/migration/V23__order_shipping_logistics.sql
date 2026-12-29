ALTER TABLE order_sub_orders
    ADD COLUMN logistics_company VARCHAR(100) NOT NULL DEFAULT '' AFTER shipped_at,
    ADD COLUMN logistics_no VARCHAR(100) NOT NULL DEFAULT '' AFTER logistics_company;

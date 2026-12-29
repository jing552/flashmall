ALTER TABLE shops
    ADD COLUMN return_address VARCHAR(255) NOT NULL DEFAULT '' AFTER description;

ALTER TABLE order_returns
    ADD COLUMN return_type VARCHAR(20) NOT NULL DEFAULT 'RETURN_REFUND' AFTER status,
    ADD COLUMN return_address VARCHAR(255) NOT NULL DEFAULT '' AFTER return_type,
    ADD COLUMN auto_closed TINYINT(1) NOT NULL DEFAULT 0 AFTER return_address,
    ADD COLUMN evidence_images TEXT NULL AFTER description;

CREATE TABLE return_reasons (
    id BIGINT NOT NULL AUTO_INCREMENT,
    label VARCHAR(100) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_return_reasons_label (label)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO return_reasons (label, sort_order, enabled) VALUES
    ('商品质量问题', 1, 1),
    ('商品与描述不符', 2, 1),
    ('收到商品损坏', 3, 1),
    ('拍错/多拍/不想要', 4, 1),
    ('尺寸/规格不合适', 5, 1),
    ('其他原因', 6, 1);

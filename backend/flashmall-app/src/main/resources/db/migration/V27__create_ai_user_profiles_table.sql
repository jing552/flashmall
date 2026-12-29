CREATE TABLE ai_user_profiles (
    user_id BIGINT NOT NULL,
    preferred_categories LONGTEXT NULL,
    budget_min DECIMAL(10, 2) NULL,
    budget_max DECIMAL(10, 2) NULL,
    preferred_brands LONGTEXT NULL,
    preferred_specs VARCHAR(500) NOT NULL DEFAULT '',
    communication_style VARCHAR(20) NOT NULL DEFAULT 'BALANCED',
    after_sales_preference VARCHAR(500) NOT NULL DEFAULT '',
    preferred_address_id BIGINT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

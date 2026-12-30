ALTER TABLE shops
    ADD COLUMN logo_url VARCHAR(500) NOT NULL DEFAULT '' AFTER description,
    ADD COLUMN announcement VARCHAR(500) NOT NULL DEFAULT '' AFTER logo_url,
    ADD COLUMN low_stock_threshold INT NOT NULL DEFAULT 10 AFTER announcement;

CREATE TABLE ai_message_feedback (
    id BIGINT NOT NULL AUTO_INCREMENT,
    message_id BIGINT NOT NULL,
    conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating VARCHAR(10) NOT NULL,
    reason VARCHAR(64) NOT NULL DEFAULT '',
    comment VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_message_feedback_user_message (user_id, message_id),
    KEY idx_ai_message_feedback_created (created_at),
    KEY idx_ai_message_feedback_rating (rating),
    CONSTRAINT fk_ai_message_feedback_message FOREIGN KEY (message_id) REFERENCES ai_messages (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE shop_return_reject_templates (
    id BIGINT NOT NULL AUTO_INCREMENT,
    shop_id BIGINT NOT NULL,
    content VARCHAR(200) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_shop_return_reject_templates_shop (shop_id),
    CONSTRAINT fk_shop_return_reject_templates_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

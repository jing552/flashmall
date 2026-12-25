CREATE TABLE shops (
    id BIGINT NOT NULL AUTO_INCREMENT,
    seller_user_id BIGINT NOT NULL,
    name VARCHAR(50) NOT NULL,
    description VARCHAR(255) NOT NULL DEFAULT '',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_shops_seller_user (seller_user_id),
    UNIQUE KEY uk_shops_name (name),
    CONSTRAINT fk_shops_seller FOREIGN KEY (seller_user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO shops (seller_user_id, name, description, status)
SELECT u.id, LEFT(CONCAT(u.nickname, '的店铺'), 50), '平台默认店铺', 'ACTIVE'
FROM users u
WHERE u.role = 'ADMIN'
ORDER BY u.id
LIMIT 1;

ALTER TABLE products
    ADD COLUMN shop_id BIGINT NULL AFTER category_id;

UPDATE products
SET shop_id = (SELECT id FROM shops ORDER BY id LIMIT 1)
WHERE shop_id IS NULL;

ALTER TABLE products
    MODIFY COLUMN shop_id BIGINT NOT NULL,
    ADD KEY idx_products_shop_status (shop_id, status),
    ADD CONSTRAINT fk_products_shop FOREIGN KEY (shop_id) REFERENCES shops (id);

CREATE TABLE chat_conversations (
    id BIGINT NOT NULL AUTO_INCREMENT,
    buyer_id BIGINT NOT NULL,
    shop_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    last_message VARCHAR(1000) NOT NULL DEFAULT '',
    last_message_at DATETIME(3) NULL,
    buyer_unread INT NOT NULL DEFAULT 0,
    seller_unread INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_chat_conv_buyer_shop_product (buyer_id, shop_id, product_id),
    KEY idx_chat_conv_shop_updated (shop_id, last_message_at),
    KEY idx_chat_conv_buyer_updated (buyer_id, last_message_at),
    CONSTRAINT fk_chat_conv_buyer FOREIGN KEY (buyer_id) REFERENCES users (id),
    CONSTRAINT fk_chat_conv_shop FOREIGN KEY (shop_id) REFERENCES shops (id),
    CONSTRAINT fk_chat_conv_product FOREIGN KEY (product_id) REFERENCES products (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE chat_messages (
    id BIGINT NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    sender_role VARCHAR(20) NOT NULL,
    content VARCHAR(1000) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    read_at DATETIME(3) NULL,
    PRIMARY KEY (id),
    KEY idx_chat_msg_conv_id (conversation_id, id),
    KEY idx_chat_msg_sender (sender_id, created_at),
    CONSTRAINT fk_chat_msg_conv FOREIGN KEY (conversation_id) REFERENCES chat_conversations (id),
    CONSTRAINT fk_chat_msg_sender FOREIGN KEY (sender_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

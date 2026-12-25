CREATE TABLE notifications (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    type VARCHAR(30) NOT NULL,
    title VARCHAR(100) NOT NULL,
    content VARCHAR(500) NOT NULL,
    link VARCHAR(255) NOT NULL DEFAULT '',
    biz_id BIGINT NULL,
    read_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_notifications_user_read (user_id, read_at, created_at),
    KEY idx_notifications_user_biz (user_id, type, biz_id),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE site_contents (
    id BIGINT NOT NULL AUTO_INCREMENT,
    type VARCHAR(30) NOT NULL,
    title VARCHAR(100) NOT NULL,
    subtitle VARCHAR(150) NOT NULL DEFAULT '',
    content VARCHAR(2000) NOT NULL DEFAULT '',
    image_url VARCHAR(500) NOT NULL DEFAULT '',
    link_url VARCHAR(255) NOT NULL DEFAULT '',
    link_text VARCHAR(30) NOT NULL DEFAULT '',
    sort_order INT NOT NULL DEFAULT 0,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    start_at DATETIME(3) NULL,
    end_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_site_contents_type_enabled_sort (type, enabled, sort_order),
    CONSTRAINT chk_site_contents_type CHECK (type IN ('BANNER', 'ANNOUNCEMENT', 'POPUP'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO site_contents (type, title, subtitle, content, image_url, link_url, link_text, sort_order, enabled) VALUES
('ANNOUNCEMENT', 'FlashMall 年终好物节开启', '', '演示环境已开启模拟支付与实时聊天，部分演示商品限时展示。遇到问题可在商品详情页点击「联系卖家」咨询。', '', '', '', 1, 1),
('POPUP', '欢迎来到 FlashMall', '', '精选数码、家居、服饰与食品好物，支持模拟支付、订单评价、商品收藏与实时聊天。祝你逛得开心！', '/demo-products/design-book.jpg', '/products/1', '去逛逛好物', 1, 1),
('BANNER', '数码焕新季', '机械键盘、降噪耳机与便携充电宝，一键焕新你的桌面。', '', '/demo-products/keyboard.jpg', '/products/1', '查看机械键盘', 1, 1),
('BANNER', '听见好声音', '主动降噪与长续航兼顾，通勤路上也能安静听歌。', '', '/demo-products/headphones.jpg', '/products/2', '查看无线耳机', 2, 1),
('BANNER', '轻装出行', '10000mAh 轻薄机身，支持多设备快充，出门随身携带更安心。', '', '/demo-products/power-bank.jpg', '/products/3', '查看充电宝', 3, 1);

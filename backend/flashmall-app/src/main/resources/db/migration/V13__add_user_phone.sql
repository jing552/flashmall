ALTER TABLE users
    ADD COLUMN phone VARCHAR(20) NULL AFTER username,
    ADD UNIQUE KEY uk_users_phone (phone);

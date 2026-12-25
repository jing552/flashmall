ALTER TABLE reviews
    ADD COLUMN reply_content VARCHAR(500) NULL AFTER content,
    ADD COLUMN replied_at DATETIME(3) NULL AFTER reply_content,
    ADD COLUMN replied_by BIGINT NULL AFTER replied_at,
    ADD CONSTRAINT fk_reviews_replied_by FOREIGN KEY (replied_by) REFERENCES users (id);

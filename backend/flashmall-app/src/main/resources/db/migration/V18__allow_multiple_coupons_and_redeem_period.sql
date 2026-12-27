ALTER TABLE user_coupons
    DROP INDEX uk_user_coupons_user_coupon,
    ADD COLUMN claim_token VARCHAR(20) NULL AFTER coupon_id;

UPDATE user_coupons
SET claim_token = 'CLAIM'
WHERE claim_token IS NULL;

CREATE UNIQUE INDEX uk_user_coupons_user_coupon_claim
    ON user_coupons (user_id, coupon_id, claim_token);

ALTER TABLE points_rewards
    ADD COLUMN limit_period VARCHAR(20) NOT NULL DEFAULT 'DAILY' AFTER per_user_limit,
    ADD CONSTRAINT chk_points_rewards_limit_period CHECK (limit_period IN ('NONE', 'DAILY', 'WEEKLY'));

CREATE INDEX idx_points_redemptions_user_reward_created
    ON points_redemptions (user_id, reward_id, created_at);

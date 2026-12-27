CREATE TABLE points_accounts (
    user_id BIGINT NOT NULL,
    balance INT NOT NULL DEFAULT 0,
    total_earned INT NOT NULL DEFAULT 0,
    total_spent INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id),
    CONSTRAINT fk_points_accounts_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT chk_points_accounts_balance CHECK (balance >= 0),
    CONSTRAINT chk_points_accounts_totals CHECK (total_earned >= 0 AND total_spent >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE points_ledger (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    change_amount INT NOT NULL,
    balance_after INT NOT NULL,
    biz_type VARCHAR(30) NOT NULL,
    biz_id VARCHAR(64) NOT NULL,
    description VARCHAR(200) NOT NULL DEFAULT '',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_points_ledger_user_biz (user_id, biz_type, biz_id),
    KEY idx_points_ledger_user_created (user_id, created_at),
    CONSTRAINT fk_points_ledger_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT chk_points_ledger_balance_after CHECK (balance_after >= 0),
    CONSTRAINT chk_points_ledger_change_nonzero CHECK (change_amount <> 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE points_checkins (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    checkin_date DATE NOT NULL,
    streak_days INT NOT NULL,
    points INT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_points_checkins_user_date (user_id, checkin_date),
    CONSTRAINT fk_points_checkins_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT chk_points_checkins_points CHECK (points > 0),
    CONSTRAINT chk_points_checkins_streak CHECK (streak_days > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

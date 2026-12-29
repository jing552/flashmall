CREATE TABLE ai_conversations (
    id BIGINT NOT NULL AUTO_INCREMENT,
    conversation_no VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL DEFAULT '新对话',
    provider VARCHAR(50) NOT NULL DEFAULT '',
    model VARCHAR(100) NOT NULL DEFAULT '',
    context_summary LONGTEXT NULL,
    compact_before_message_id BIGINT NULL,
    summary_updated_at DATETIME(3) NULL,
    last_message_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_conversations_no (conversation_no),
    KEY idx_ai_conversations_user (user_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_messages (
    id BIGINT NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL,
    message_type VARCHAR(30) NOT NULL DEFAULT 'TEXT',
    content LONGTEXT NOT NULL,
    metadata LONGTEXT NULL,
    trace_id VARCHAR(64) NOT NULL DEFAULT '',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_ai_messages_conversation (conversation_id, id),
    KEY idx_ai_messages_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_pending_actions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    action_no VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    conversation_id BIGINT NOT NULL,
    message_id BIGINT NULL,
    reply_id VARCHAR(128) NOT NULL DEFAULT '',
    tool_calls_json LONGTEXT NOT NULL,
    preview_json LONGTEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    idempotency_key VARCHAR(128) NOT NULL DEFAULT '',
    result_json LONGTEXT NULL,
    error_message VARCHAR(500) NOT NULL DEFAULT '',
    expires_at DATETIME(3) NOT NULL,
    executed_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_pending_actions_no (action_no),
    KEY idx_ai_pending_actions_user (user_id, status),
    KEY idx_ai_pending_actions_expire (status, expires_at),
    KEY idx_ai_pending_actions_conversation (conversation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_tool_calls (
    id BIGINT NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT NOT NULL,
    message_id BIGINT NULL,
    user_id BIGINT NOT NULL,
    tool_call_id VARCHAR(128) NOT NULL DEFAULT '',
    tool_name VARCHAR(100) NOT NULL,
    tool_type VARCHAR(20) NOT NULL DEFAULT 'READ',
    action_no VARCHAR(64) NOT NULL DEFAULT '',
    status VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',
    duration_ms INT NOT NULL DEFAULT 0,
    trace_id VARCHAR(64) NOT NULL DEFAULT '',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_ai_tool_calls_conversation (conversation_id, id),
    KEY idx_ai_tool_calls_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_model_calls (
    id BIGINT NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT NULL,
    message_id BIGINT NULL,
    user_id BIGINT NULL,
    call_type VARCHAR(20) NOT NULL DEFAULT 'CHAT',
    provider VARCHAR(50) NOT NULL DEFAULT '',
    model VARCHAR(100) NOT NULL DEFAULT '',
    prompt_tokens INT NULL,
    completion_tokens INT NULL,
    total_tokens INT NULL,
    latency_ms INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',
    error_category VARCHAR(50) NOT NULL DEFAULT '',
    trace_id VARCHAR(64) NOT NULL DEFAULT '',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_ai_model_calls_conversation (conversation_id, id),
    KEY idx_ai_model_calls_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE agentscope_sessions (
    session_id VARCHAR(255) NOT NULL,
    state_key VARCHAR(255) NOT NULL,
    item_index INT NOT NULL DEFAULT 0,
    state_data LONGTEXT NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (session_id, state_key, item_index)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

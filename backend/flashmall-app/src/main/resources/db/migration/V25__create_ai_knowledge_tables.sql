CREATE TABLE ai_knowledge_docs (
    id BIGINT NOT NULL AUTO_INCREMENT,
    doc_type VARCHAR(32) NOT NULL,
    owner_type VARCHAR(20) NOT NULL DEFAULT 'PLATFORM',
    shop_id BIGINT NULL,
    product_id BIGINT NULL,
    title VARCHAR(200) NOT NULL,
    content LONGTEXT NOT NULL,
    source_url VARCHAR(500) NOT NULL DEFAULT '',
    is_template TINYINT(1) NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'ENABLED',
    version INT NOT NULL DEFAULT 1,
    indexed_version INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_ai_knowledge_docs_type_status (doc_type, status),
    KEY idx_ai_knowledge_docs_shop (shop_id),
    KEY idx_ai_knowledge_docs_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_knowledge_chunks (
    id BIGINT NOT NULL AUTO_INCREMENT,
    doc_id BIGINT NOT NULL,
    chunk_index INT NOT NULL,
    content TEXT NOT NULL,
    embedding LONGTEXT NOT NULL,
    embedding_provider VARCHAR(50) NOT NULL DEFAULT '',
    embedding_model VARCHAR(100) NOT NULL DEFAULT '',
    token_count INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_knowledge_chunks_doc_index (doc_id, chunk_index),
    KEY idx_ai_knowledge_chunks_doc (doc_id),
    CONSTRAINT fk_ai_knowledge_chunks_doc FOREIGN KEY (doc_id) REFERENCES ai_knowledge_docs (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_shop_rule_selections (
    shop_id BIGINT NOT NULL,
    rule_doc_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (shop_id),
    KEY idx_ai_shop_rule_selections_doc (rule_doc_id),
    CONSTRAINT fk_ai_shop_rule_selections_doc FOREIGN KEY (rule_doc_id) REFERENCES ai_knowledge_docs (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

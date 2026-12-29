CREATE TABLE ai_knowledge_retrieval_logs (
    id BIGINT NOT NULL AUTO_INCREMENT,
    query_text VARCHAR(500) NOT NULL,
    rewritten_query VARCHAR(800) NULL,
    doc_type VARCHAR(32) NULL,
    product_id BIGINT NULL,
    shop_id BIGINT NULL,
    hit_count INT NOT NULL DEFAULT 0,
    top_score DECIMAL(8,4) NULL,
    latency_ms INT NOT NULL DEFAULT 0,
    embedding_provider VARCHAR(50) NULL,
    embedding_model VARCHAR(100) NULL,
    hits_json TEXT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_ai_knowledge_retrieval_created (created_at),
    KEY idx_ai_knowledge_retrieval_type (doc_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

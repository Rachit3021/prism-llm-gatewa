-- V3: Create semantic response cache table (pgvector)

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE semantic_cache_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    virtual_key_id UUID NOT NULL,
    model_id VARCHAR(150) NOT NULL,
    prompt_text TEXT NOT NULL,
    response_json TEXT NOT NULL,
    embedding vector(256) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_semantic_cache_virtual_key
        FOREIGN KEY (virtual_key_id)
            REFERENCES virtual_keys(id)
            ON DELETE CASCADE
);

CREATE INDEX idx_semantic_cache_virtual_key_model
    ON semantic_cache_entries(virtual_key_id, model_id);

-- Vector index for similarity search (cosine distance)
CREATE INDEX idx_semantic_cache_embedding_ivfflat
    ON semantic_cache_entries
    USING ivfflat (embedding vector_cosine_ops)
    WITH (lists = 100);

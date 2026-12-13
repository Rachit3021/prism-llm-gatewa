-- V4: Upgrade semantic cache for real 1536-d embeddings and embedding-kind isolation
-- Context:
-- - V3 created semantic_cache_entries with embedding vector(256) (lexical prototype).
-- - V3 is already applied in production/dev DB, so this migration is additive.
-- - Real semantic embeddings (OpenRouter / openai/text-embedding-3-small) use 1536 dims by default.
-- - Lexical fallback vectors must NEVER be compared with real embedding vectors.

CREATE EXTENSION IF NOT EXISTS vector;

-- 1) Clear derived cache rows. Existing rows are 256-d lexical vectors and cannot be
--    converted into valid 1536-d semantic embeddings. Cache entries are safely regenerable.
TRUNCATE TABLE semantic_cache_entries;

-- 2) Drop the IVFFlat vector index before changing the vector column type.
--    (Index definition depends on the old vector(256) column type/operator class.)
DROP INDEX IF EXISTS idx_semantic_cache_embedding_ivfflat;

-- 3) Add embedding kind identifier so lookups can restrict comparisons to the same
--    embedding method/space (e.g. "openrouter:openai/text-embedding-3-small:1536"
--    or "lexical_hash_v1:1536").
ALTER TABLE semantic_cache_entries
    ADD COLUMN IF NOT EXISTS embedding_kind VARCHAR(120);

-- 4) Expand the embedding column to the fixed 1536-dimension storage size.
--    Both real and lexical fallback embeddings will use this same dimension, but they
--    remain isolated by embedding_kind (never cross-compared).
ALTER TABLE semantic_cache_entries
    ALTER COLUMN embedding TYPE vector(1536)
    USING embedding::vector(1536);

-- 5) Require embedding_kind for all future cache rows.
--    (Safe because the table was truncated above; app code will always set it.)
ALTER TABLE semantic_cache_entries
    ALTER COLUMN embedding_kind SET NOT NULL;

-- 6) Recreate the IVFFlat cosine-distance index for vector(1536).
--    Kept as cosine ops to match similarity lookup (embedding <=> query_embedding).
CREATE INDEX IF NOT EXISTS idx_semantic_cache_embedding_ivfflat
    ON semantic_cache_entries
    USING ivfflat (embedding vector_cosine_ops)
    WITH (lists = 100);

-- 7) Add an additive lookup index that includes embedding_kind.
--    Future lookup filters by virtual_key_id + model_id + embedding_kind before vector ordering.
--    The existing idx_semantic_cache_virtual_key_model (virtual_key_id, model_id) is preserved.
CREATE INDEX IF NOT EXISTS idx_semantic_cache_virtual_key_model_kind
    ON semantic_cache_entries (virtual_key_id, model_id, embedding_kind);
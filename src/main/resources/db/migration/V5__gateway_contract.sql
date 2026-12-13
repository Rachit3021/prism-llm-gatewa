-- V5: Align the schema with the Prism gateway contract.
--   * per-key policy loaded from data/seed_keys.json (allowlist, tpm, cache settings)
--   * request_logs: one row per data-plane request, including rejections
--   * key_monthly_usage: atomic per-key monthly aggregates used for budget checks
--   * semantic cache: scoping/eviction columns, exact (non-ANN) similarity search

-- ---------------------------------------------------------------------------
-- 1. Virtual-key policy
-- ---------------------------------------------------------------------------
ALTER TABLE virtual_keys
    ADD COLUMN key_hint                   VARCHAR(40),
    ADD COLUMN model_allowlist            TEXT    NOT NULL DEFAULT '',
    ADD COLUMN tpm_limit                  INTEGER CHECK (tpm_limit IS NULL OR tpm_limit > 0),
    ADD COLUMN cache_enabled              BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN cache_similarity_threshold NUMERIC(5, 4)
        CHECK (cache_similarity_threshold IS NULL
            OR (cache_similarity_threshold > 0 AND cache_similarity_threshold <= 1));

-- ---------------------------------------------------------------------------
-- 2. Request log (the debugging trace for all AI traffic)
-- ---------------------------------------------------------------------------
CREATE TABLE request_logs (
    id                  UUID PRIMARY KEY,
    virtual_key_id      UUID REFERENCES virtual_keys (id) ON DELETE SET NULL,
    key_hint            VARCHAR(40),
    requested_model     VARCHAR(150),
    resolved_provider   VARCHAR(100),
    resolved_model      VARCHAR(150),
    status              VARCHAR(40)    NOT NULL,
    http_status         INTEGER        NOT NULL,
    stream              BOOLEAN        NOT NULL DEFAULT FALSE,
    prompt_tokens       BIGINT         NOT NULL DEFAULT 0 CHECK (prompt_tokens >= 0),
    completion_tokens   BIGINT         NOT NULL DEFAULT 0 CHECK (completion_tokens >= 0),
    cost_usd            NUMERIC(18, 12) NOT NULL DEFAULT 0 CHECK (cost_usd >= 0),
    classifier_cost_usd NUMERIC(18, 12) NOT NULL DEFAULT 0 CHECK (classifier_cost_usd >= 0),
    cache               VARCHAR(10),
    cache_similarity    DOUBLE PRECISION,
    fallback            BOOLEAN        NOT NULL DEFAULT FALSE,
    route_reason        TEXT,
    retries             INTEGER        NOT NULL DEFAULT 0,
    latency_ms          BIGINT         NOT NULL DEFAULT 0,
    upstream_latency_ms BIGINT,
    error_message       TEXT,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_request_logs_key_created ON request_logs (virtual_key_id, created_at DESC);
CREATE INDEX idx_request_logs_created ON request_logs (created_at DESC);

-- ---------------------------------------------------------------------------
-- 3. Monthly usage aggregates (cheap budget reads, atomic increments)
-- ---------------------------------------------------------------------------
CREATE TABLE key_monthly_usage (
    virtual_key_id    UUID           NOT NULL REFERENCES virtual_keys (id) ON DELETE CASCADE,
    month             DATE           NOT NULL,
    requests          BIGINT         NOT NULL DEFAULT 0,
    prompt_tokens     BIGINT         NOT NULL DEFAULT 0,
    completion_tokens BIGINT         NOT NULL DEFAULT 0,
    cost_usd          NUMERIC(18, 12) NOT NULL DEFAULT 0,
    updated_at        TIMESTAMPTZ    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (virtual_key_id, month)
);

-- The per-request usage_records table is superseded by request_logs (per request)
-- and key_monthly_usage (aggregates).
DROP TABLE IF EXISTS usage_records;

-- ---------------------------------------------------------------------------
-- 4. Semantic cache
-- ---------------------------------------------------------------------------
-- Existing rows were written by a prototype without the columns below; they are
-- derived data and safe to discard.
TRUNCATE TABLE semantic_cache_entries;

ALTER TABLE semantic_cache_entries
    ADD COLUMN context_hash  VARCHAR(64) NOT NULL DEFAULT '',
    ADD COLUMN provider_name VARCHAR(100),
    ADD COLUMN served_model  VARCHAR(150),
    ADD COLUMN hit_count     BIGINT      NOT NULL DEFAULT 0,
    ADD COLUMN last_hit_at   TIMESTAMPTZ,
    ADD COLUMN expires_at    TIMESTAMPTZ;

-- IVFFlat built on an empty table clusters badly and, combined with the per-key
-- filter, can miss the true nearest neighbour. Lookups are always scoped to a
-- single key + model + embedding kind, so an exact scan over that slice is both
-- correct and fast at gateway cache sizes.
DROP INDEX IF EXISTS idx_semantic_cache_embedding_ivfflat;
DROP INDEX IF EXISTS idx_semantic_cache_virtual_key_model;
DROP INDEX IF EXISTS idx_semantic_cache_virtual_key_model_kind;

CREATE INDEX idx_semantic_cache_scope
    ON semantic_cache_entries (virtual_key_id, model_id, embedding_kind, context_hash);
CREATE INDEX idx_semantic_cache_expires ON semantic_cache_entries (expires_at);


-- V2: Create usage_records table

-- Store token usage and cost for every API request
CREATE TABLE usage_records (

    -- Unique identifier for each usage record
                               id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    -- Virtual key that generated this usage
                               virtual_key_id UUID NOT NULL,

    -- Provider model used for the request
                               model_id VARCHAR(150) NOT NULL,

    -- Number of input tokens consumed
                               input_tokens BIGINT NOT NULL DEFAULT 0
                                   CHECK (input_tokens >= 0),

    -- Number of output tokens generated
                               output_tokens BIGINT NOT NULL DEFAULT 0
                                   CHECK (output_tokens >= 0),

    -- Total cost of the request in USD
                               cost_usd NUMERIC(18, 12) NOT NULL DEFAULT 0
                                   CHECK (cost_usd >= 0),

    -- Time when the usage was recorded
                               created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    -- Link usage to the virtual key that made the request
                               CONSTRAINT fk_usage_records_virtual_key
                                   FOREIGN KEY (virtual_key_id)
                                       REFERENCES virtual_keys(id)
                                       ON DELETE RESTRICT
);

-- Index for retrieving usage belonging to a virtual key
CREATE INDEX idx_usage_records_virtual_key_id
    ON usage_records(virtual_key_id);

-- Index for filtering usage by date
CREATE INDEX idx_usage_records_created_at
    ON usage_records(created_at);

-- Index for retrieving usage by model
CREATE INDEX idx_usage_records_model_id
    ON usage_records(model_id);

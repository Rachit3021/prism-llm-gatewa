
-- =========================================
-- V1: Create tenants and virtual_keys
-- =========================================

-- 1. Tenants table
CREATE TABLE tenants (
                         id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

                         name VARCHAR(150) NOT NULL,

                         status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
                             CHECK (status IN ('ACTIVE', 'INACTIVE', 'SUSPENDED')),

                         monthly_budget_usd NUMERIC(12, 6) NOT NULL
                             CHECK (monthly_budget_usd >= 0),

                         created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

                         updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. Virtual keys table
CREATE TABLE virtual_keys (
                              id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

                              tenant_id UUID NOT NULL,

                              name VARCHAR(100) NOT NULL,

                              key_hash VARCHAR(255) NOT NULL UNIQUE,

                              monthly_budget_usd NUMERIC(12, 6) NOT NULL
                                  CHECK (monthly_budget_usd >= 0),

                              rpm_limit INTEGER NOT NULL
                                  CHECK (rpm_limit > 0),

                              is_active BOOLEAN NOT NULL DEFAULT TRUE,

                              created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

                              expires_at TIMESTAMPTZ,

                              CONSTRAINT fk_virtual_keys_tenant
                                  FOREIGN KEY (tenant_id)
                                      REFERENCES tenants(id)
                                      ON DELETE RESTRICT,

                              CONSTRAINT uq_virtual_key_name_per_tenant
                                  UNIQUE (tenant_id, name)
);

-- 3. Index for finding keys belonging to a tenant
CREATE INDEX idx_virtual_keys_tenant_id
    ON virtual_keys(tenant_id);

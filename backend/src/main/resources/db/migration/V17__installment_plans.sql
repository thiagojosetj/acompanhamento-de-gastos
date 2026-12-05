CREATE TABLE installment_owner_tokens (
    owner_id TEXT PRIMARY KEY CHECK (length(owner_id) > 0),
    token UUID NOT NULL UNIQUE
);

CREATE TABLE installment_plans (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    request_id UUID NOT NULL,
    original_payload JSONB NOT NULL,
    name VARCHAR(120) NOT NULL CHECK (length(trim(name)) > 0),
    total_minor BIGINT NOT NULL CHECK (total_minor BETWEEN 1 AND 99999999999),
    part_count INTEGER NOT NULL CHECK (part_count BETWEEN 1 AND 120),
    first_date DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    UNIQUE (owner_id, request_id)
);

CREATE TABLE monthly_recurrences (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    request_id UUID NOT NULL,
    original_payload JSONB NOT NULL,
    name VARCHAR(120) NOT NULL CHECK (length(trim(name)) > 0),
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('EXPENSE', 'INCOME')),
    amount_minor BIGINT NOT NULL CHECK (amount_minor BETWEEN 1 AND 99999999999),
    day_of_month INTEGER NOT NULL CHECK (day_of_month BETWEEN 1 AND 31),
    start_month DATE NOT NULL CHECK (EXTRACT(DAY FROM start_month) = 1),
    end_month DATE CHECK (end_month IS NULL OR (EXTRACT(DAY FROM end_month) = 1 AND end_month >= start_month)),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    UNIQUE (owner_id, request_id)
);

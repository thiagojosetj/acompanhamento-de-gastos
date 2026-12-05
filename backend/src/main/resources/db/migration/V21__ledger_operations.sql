CREATE TABLE ledger_operations (
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    id UUID NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('APPLIED', 'CANCELED')),
    action VARCHAR(16) CHECK (action IN ('CREATE', 'EDIT', 'DELETE')),
    payload JSONB,
    transaction_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, id),
    CHECK ((status = 'CANCELED' AND action IS NULL AND payload IS NULL AND transaction_id IS NULL)
        OR (status = 'APPLIED' AND action IS NOT NULL AND payload IS NOT NULL AND transaction_id IS NOT NULL)),
    FOREIGN KEY (owner_id, transaction_id) REFERENCES manual_transactions (owner_id, id)
);

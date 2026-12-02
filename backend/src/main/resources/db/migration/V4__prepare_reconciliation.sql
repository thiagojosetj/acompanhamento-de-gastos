-- Storage skeleton only: no provider import or reconciliation workflow is enabled.
CREATE UNIQUE INDEX manual_transactions_owner_id_idx ON manual_transactions (owner_id, id);

CREATE TABLE reconciliation_sources (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(trim(owner_id)) > 0),
    UNIQUE (owner_id, id)
);

CREATE TABLE reconciliation_captures (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(trim(owner_id)) > 0),
    source_id UUID NOT NULL,
    captured_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (owner_id, id),
    FOREIGN KEY (owner_id, source_id) REFERENCES reconciliation_sources (owner_id, id)
);

CREATE TABLE reconciliation_links (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(trim(owner_id)) > 0),
    capture_id UUID NOT NULL,
    manual_transaction_id UUID NOT NULL,
    linked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    unlinked_at TIMESTAMPTZ,
    CHECK (unlinked_at IS NULL OR unlinked_at >= linked_at),
    FOREIGN KEY (owner_id, capture_id) REFERENCES reconciliation_captures (owner_id, id),
    FOREIGN KEY (owner_id, manual_transaction_id) REFERENCES manual_transactions (owner_id, id)
);

CREATE UNIQUE INDEX reconciliation_one_active_link_per_capture
    ON reconciliation_links (owner_id, capture_id) WHERE unlinked_at IS NULL;

CREATE TABLE reconciliation_conflicts (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(trim(owner_id)) > 0),
    capture_id UUID NOT NULL,
    incoming_amount_minor BIGINT,
    incoming_currency VARCHAR(3),
    incoming_occurred_on DATE,
    incoming_state VARCHAR(16) NOT NULL CHECK (incoming_state IN ('CONFIRMED', 'PENDING', 'UNKNOWN')),
    review_state VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (review_state IN ('OPEN', 'ACKNOWLEDGED')),
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    detected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (owner_id, id),
    FOREIGN KEY (owner_id, capture_id) REFERENCES reconciliation_captures (owner_id, id),
    CHECK ((incoming_currency IS NULL OR incoming_currency = 'BRL')
        AND (incoming_amount_minor IS NULL OR incoming_currency IS NOT DISTINCT FROM 'BRL'))
);
CREATE UNIQUE INDEX reconciliation_distinct_conflict ON reconciliation_conflicts
    (owner_id, capture_id, incoming_amount_minor, incoming_currency, incoming_occurred_on, incoming_state) NULLS NOT DISTINCT;
CREATE INDEX reconciliation_open_conflicts ON reconciliation_conflicts (owner_id, detected_at, id) WHERE review_state = 'OPEN';

CREATE TABLE reconciliation_conflict_reviews (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL,
    conflict_id UUID NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    action VARCHAR(16) NOT NULL CHECK (action IN ('ACKNOWLEDGE', 'REOPEN')),
    decided_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (owner_id, conflict_id, revision),
    FOREIGN KEY (owner_id, conflict_id) REFERENCES reconciliation_conflicts (owner_id, id)
);

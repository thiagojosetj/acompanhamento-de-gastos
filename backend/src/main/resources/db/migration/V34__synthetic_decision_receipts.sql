-- An event created before receipt support has no known operation ID.
ALTER TABLE synthetic_decision_events ADD UNIQUE (owner_id, capture_id, revision, action);

CREATE TABLE synthetic_decision_receipts (
    owner_id TEXT NOT NULL CHECK (length(trim(owner_id)) > 0),
    operation_id UUID NOT NULL,
    outcome VARCHAR(8) NOT NULL CHECK (outcome IN ('APPLIED', 'DECLINED')),
    source_id UUID,
    item_generation BIGINT,
    capture_id UUID,
    event_revision BIGINT,
    action VARCHAR(16),
    manual_transaction_id UUID,
    manual_revision BIGINT CHECK (manual_revision >= 0),
    PRIMARY KEY (owner_id, operation_id),
    UNIQUE (owner_id, capture_id, event_revision),
    FOREIGN KEY (owner_id, source_id, capture_id)
        REFERENCES reconciliation_captures (owner_id, source_id, id),
    FOREIGN KEY (owner_id, source_id, item_generation)
        REFERENCES synthetic_binding_history (owner_id, source_id, item_generation),
    FOREIGN KEY (owner_id, capture_id, event_revision, action)
        REFERENCES synthetic_decision_events (owner_id, capture_id, revision, action),
    FOREIGN KEY (owner_id, manual_transaction_id)
        REFERENCES manual_transactions (owner_id, id),
    -- Rejected input might refer to somebody else's data. Keep only the key and outcome.
    CHECK ((outcome = 'DECLINED' AND source_id IS NULL AND item_generation IS NULL
              AND capture_id IS NULL AND event_revision IS NULL AND action IS NULL
              AND manual_transaction_id IS NULL AND manual_revision IS NULL)
        OR (outcome = 'APPLIED' AND source_id IS NOT NULL AND item_generation IS NOT NULL
              AND capture_id IS NOT NULL AND event_revision IS NOT NULL AND action IS NOT NULL
              AND action IN ('LINK', 'UNLINK', 'REJECT', 'REOPEN')
              AND (action = 'LINK') = (manual_transaction_id IS NOT NULL)
              AND (action = 'LINK') = (manual_revision IS NOT NULL)))
);

-- Existing minimal captures remain unchanged and have unknown details.
ALTER TABLE reconciliation_captures ADD COLUMN external_account_key VARCHAR(128);
ALTER TABLE reconciliation_captures ADD COLUMN external_record_key VARCHAR(128);
ALTER TABLE reconciliation_captures ADD COLUMN amount_minor BIGINT;
ALTER TABLE reconciliation_captures ADD COLUMN currency VARCHAR(3);
ALTER TABLE reconciliation_captures ADD COLUMN occurred_on DATE;
ALTER TABLE reconciliation_captures ADD COLUMN capture_state VARCHAR(16);
ALTER TABLE reconciliation_captures ADD CONSTRAINT capture_key_pair CHECK (
    (external_account_key IS NULL AND external_record_key IS NULL) OR
    (external_account_key IS NOT NULL AND external_record_key IS NOT NULL
        AND length(trim(external_account_key)) > 0 AND length(trim(external_record_key)) > 0)
);
ALTER TABLE reconciliation_captures ADD CONSTRAINT capture_currency CHECK (
    (currency IS NULL OR currency = 'BRL') AND (amount_minor IS NULL OR currency IS NOT DISTINCT FROM 'BRL')
);
ALTER TABLE reconciliation_captures ADD CONSTRAINT capture_state_allowed CHECK (
    (capture_state IS NULL OR capture_state IN ('CONFIRMED', 'PENDING', 'UNKNOWN'))
    AND (external_record_key IS NULL OR capture_state IS NOT NULL)
);
CREATE UNIQUE INDEX reconciliation_capture_external_identity ON reconciliation_captures
    (owner_id, source_id, external_account_key, external_record_key)
    WHERE external_account_key IS NOT NULL AND external_record_key IS NOT NULL;

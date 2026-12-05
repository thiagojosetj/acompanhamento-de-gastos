ALTER TABLE manual_transactions
    ADD COLUMN revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    ADD COLUMN original_occurred_on DATE,
    ADD COLUMN original_description VARCHAR(120),
    ADD COLUMN original_amount_minor BIGINT,
    ADD COLUMN original_kind VARCHAR(32);

UPDATE manual_transactions
SET original_occurred_on = occurred_on,
    original_description = description,
    original_amount_minor = amount_minor,
    original_kind = kind
WHERE request_id IS NOT NULL;

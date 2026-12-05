CREATE TABLE manual_refunds (
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    id UUID NOT NULL,
    original_id UUID NOT NULL,
    occurred_on DATE NOT NULL,
    amount_minor BIGINT NOT NULL CHECK (amount_minor > 0 AND amount_minor <= 99999999999),
    original_date DATE NOT NULL,
    original_description VARCHAR(120) NOT NULL CHECK (length(trim(original_description)) > 0),
    original_amount_minor BIGINT NOT NULL CHECK (original_amount_minor > 0 AND original_amount_minor <= 99999999999),
    original_kind VARCHAR(16) NOT NULL CHECK (original_kind IN ('EXPENSE', 'CARD_PURCHASE')),
    category_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    voided_at TIMESTAMPTZ CHECK (voided_at IS NULL OR voided_at >= created_at),
    PRIMARY KEY (owner_id, id),
    FOREIGN KEY (owner_id, original_id) REFERENCES manual_transactions (owner_id, id),
    FOREIGN KEY (owner_id, category_id) REFERENCES manual_categories (owner_id, id)
);
CREATE INDEX manual_refunds_original_active ON manual_refunds (owner_id, original_id) WHERE voided_at IS NULL;
CREATE INDEX manual_refunds_month ON manual_refunds (owner_id, occurred_on);
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_action_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_action_check CHECK (action IN ('CREATE', 'EDIT', 'DELETE', 'CATEGORY', 'ACCOUNT', 'IMPORT', 'TRANSFER_LINK', 'TRANSFER_UNLINK', 'ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE', 'REFUND_CREATE', 'REFUND_DELETE'));

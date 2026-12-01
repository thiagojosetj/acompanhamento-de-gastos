CREATE TABLE manual_transactions (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    occurred_on DATE NOT NULL,
    description VARCHAR(120) NOT NULL CHECK (length(trim(description)) > 0),
    amount_minor BIGINT NOT NULL CHECK (amount_minor > 0 AND amount_minor <= 99999999999),
    kind VARCHAR(32) NOT NULL CHECK (kind IN ('EXPENSE', 'INCOME', 'CARD_PURCHASE', 'OWN_TRANSFER', 'INVOICE_PAYMENT', 'INVESTMENT_MOVEMENT')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

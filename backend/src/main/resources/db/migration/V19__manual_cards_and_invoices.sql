CREATE TABLE manual_cards (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    name VARCHAR(120) NOT NULL CHECK (length(trim(name)) > 0),
    UNIQUE (owner_id, id)
);

CREATE TABLE manual_invoices (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    card_id UUID NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL CHECK (period_end >= period_start),
    due_date DATE NOT NULL,
    total_minor BIGINT CHECK (total_minor IS NULL OR total_minor BETWEEN 0 AND 99999999999),
    FOREIGN KEY (owner_id, card_id) REFERENCES manual_cards (owner_id, id),
    UNIQUE (owner_id, id),
    UNIQUE (owner_id, card_id, period_start, period_end)
);

CREATE TABLE manual_finance_cancellations (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    canceled_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE manual_invoice_items (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL,
    invoice_id UUID NOT NULL,
    transaction_id UUID NOT NULL,
    transaction_revision BIGINT NOT NULL CHECK (transaction_revision >= 0),
    linked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    unlinked_at TIMESTAMPTZ,
    FOREIGN KEY (owner_id, invoice_id) REFERENCES manual_invoices (owner_id, id),
    FOREIGN KEY (owner_id, transaction_id) REFERENCES manual_transactions (owner_id, id),
    CHECK (unlinked_at IS NULL OR unlinked_at >= linked_at)
);
CREATE UNIQUE INDEX manual_invoice_items_active_transaction ON manual_invoice_items (owner_id, transaction_id) WHERE unlinked_at IS NULL;

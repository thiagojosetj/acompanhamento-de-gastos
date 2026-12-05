CREATE TABLE manual_invoice_payments (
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
CREATE UNIQUE INDEX manual_invoice_payments_active_transaction ON manual_invoice_payments (owner_id, transaction_id) WHERE unlinked_at IS NULL;

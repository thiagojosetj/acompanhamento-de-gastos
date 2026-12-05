ALTER TABLE installment_plans ADD CONSTRAINT installment_plans_owner_id_unique UNIQUE (owner_id, id);

CREATE TABLE installment_links (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL,
    plan_id UUID NOT NULL,
    part_number INTEGER NOT NULL CHECK (part_number BETWEEN 1 AND 120),
    manual_transaction_id UUID NOT NULL,
    transaction_revision BIGINT NOT NULL CHECK (transaction_revision >= 0),
    linked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    unlinked_at TIMESTAMPTZ,
    FOREIGN KEY (owner_id, plan_id) REFERENCES installment_plans (owner_id, id),
    FOREIGN KEY (owner_id, manual_transaction_id) REFERENCES manual_transactions (owner_id, id),
    CHECK (unlinked_at IS NULL OR unlinked_at >= linked_at)
);
CREATE UNIQUE INDEX installment_links_active_part ON installment_links (owner_id, plan_id, part_number) WHERE unlinked_at IS NULL;
CREATE UNIQUE INDEX installment_links_active_transaction ON installment_links (owner_id, manual_transaction_id) WHERE unlinked_at IS NULL;

CREATE TABLE installment_link_cancellations (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    canceled_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

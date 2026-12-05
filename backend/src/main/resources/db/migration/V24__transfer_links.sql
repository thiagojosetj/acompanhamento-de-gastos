ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_action_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_action_check CHECK (action IN ('CREATE', 'EDIT', 'DELETE', 'CATEGORY', 'ACCOUNT', 'IMPORT', 'TRANSFER_LINK', 'TRANSFER_UNLINK'));
CREATE TABLE transfer_links (
    owner_id TEXT NOT NULL,
    id UUID NOT NULL,
    first_id UUID NOT NULL,
    second_id UUID NOT NULL,
    linked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    unlinked_at TIMESTAMPTZ,
    PRIMARY KEY (owner_id, id),
    CHECK (first_id <> second_id),
    FOREIGN KEY (owner_id, first_id) REFERENCES manual_transactions (owner_id, id),
    FOREIGN KEY (owner_id, second_id) REFERENCES manual_transactions (owner_id, id)
);
CREATE TABLE transfer_members (
    owner_id TEXT NOT NULL,
    link_id UUID NOT NULL,
    transaction_id UUID NOT NULL,
    unlinked_at TIMESTAMPTZ,
    PRIMARY KEY (owner_id, link_id, transaction_id),
    FOREIGN KEY (owner_id, link_id) REFERENCES transfer_links (owner_id, id),
    FOREIGN KEY (owner_id, transaction_id) REFERENCES manual_transactions (owner_id, id)
);
CREATE UNIQUE INDEX transfer_members_active ON transfer_members (owner_id, transaction_id) WHERE unlinked_at IS NULL;

ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_action_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_action_check CHECK (action IN ('CREATE', 'EDIT', 'DELETE', 'CATEGORY', 'ACCOUNT', 'IMPORT'));
CREATE TABLE manual_csv_rows (
    owner_id TEXT NOT NULL,
    external_id VARCHAR(80) NOT NULL,
    transaction_id UUID NOT NULL,
    PRIMARY KEY (owner_id, external_id),
    FOREIGN KEY (owner_id, transaction_id) REFERENCES manual_transactions (owner_id, id)
);

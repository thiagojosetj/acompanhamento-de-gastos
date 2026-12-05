ALTER TABLE manual_accounts ADD COLUMN metadata_revision BIGINT NOT NULL DEFAULT 0 CHECK (metadata_revision >= 0);
CREATE TABLE account_commitment_keys (
    owner_id TEXT PRIMARY KEY CHECK (length(owner_id) > 0),
    key_id UUID NOT NULL,
    secret BYTEA NOT NULL CHECK (octet_length(secret) = 32)
);
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_action_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_action_check CHECK (action IN ('CREATE', 'EDIT', 'DELETE', 'CATEGORY', 'ACCOUNT', 'IMPORT', 'TRANSFER_LINK', 'TRANSFER_UNLINK', 'ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE'));
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_check CHECK (
    (status = 'CANCELED' AND action IS NULL AND payload IS NULL AND transaction_id IS NULL)
    OR (status = 'APPLIED' AND action IS NOT NULL AND payload IS NOT NULL AND (
        (action IN ('ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE') AND transaction_id IS NULL)
        OR (action NOT IN ('ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE') AND transaction_id IS NOT NULL)
    ))
);

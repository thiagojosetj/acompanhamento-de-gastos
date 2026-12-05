ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_action_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_action_check CHECK (action IN ('CREATE', 'EDIT', 'DELETE', 'CATEGORY', 'ACCOUNT', 'IMPORT', 'TRANSFER_LINK', 'TRANSFER_UNLINK', 'ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE', 'REFUND_CREATE', 'REFUND_DELETE', 'GOAL_CREATE', 'GOAL_UPDATE', 'BUDGET_SET'));
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_check CHECK (
    (status = 'CANCELED' AND action IS NULL AND payload IS NULL AND transaction_id IS NULL)
    OR (status = 'APPLIED' AND action IS NOT NULL AND payload IS NOT NULL AND (
        (action IN ('ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE', 'GOAL_CREATE', 'GOAL_UPDATE', 'BUDGET_SET') AND transaction_id IS NULL)
        OR (action NOT IN ('ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE', 'GOAL_CREATE', 'GOAL_UPDATE', 'BUDGET_SET') AND transaction_id IS NOT NULL)
    ))
);
CREATE TABLE budget_operation_reservations (
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    operation_id UUID NOT NULL,
    budget_month DATE NOT NULL CHECK (EXTRACT(DAY FROM budget_month) = 1),
    category_id UUID NOT NULL,
    amount_minor BIGINT CHECK (amount_minor BETWEEN 0 AND 99999999999),
    revision BIGINT CHECK (revision >= 0 AND revision < 9223372036854775807),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, operation_id),
    CHECK (amount_minor IS NOT NULL OR revision IS NOT NULL)
);

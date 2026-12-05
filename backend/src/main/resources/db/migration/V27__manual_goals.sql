-- A goal keeps its current state and an immutable snapshot for each accepted revision.
CREATE TABLE manual_goals (
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    id UUID NOT NULL,
    name VARCHAR(120) NOT NULL CHECK (length(trim(name)) > 0),
    target_minor BIGINT NOT NULL CHECK (target_minor > 0),
    deadline DATE CHECK (deadline IS NULL OR deadline BETWEEN DATE '0001-01-01' AND DATE '9998-12-31'),
    progress_minor BIGINT CHECK (progress_minor IS NULL OR progress_minor >= 0),
    progress_date DATE CHECK (progress_date IS NULL OR progress_date BETWEEN DATE '0001-01-01' AND DATE '9998-12-31'),
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    PRIMARY KEY (owner_id, id),
    CHECK ((progress_minor IS NULL) = (progress_date IS NULL))
);
CREATE TABLE manual_goal_history (
    owner_id TEXT NOT NULL,
    goal_id UUID NOT NULL,
    revision BIGINT NOT NULL CHECK (revision >= 0),
    name VARCHAR(120) NOT NULL CHECK (length(trim(name)) > 0),
    target_minor BIGINT NOT NULL CHECK (target_minor > 0),
    deadline DATE CHECK (deadline IS NULL OR deadline BETWEEN DATE '0001-01-01' AND DATE '9998-12-31'),
    progress_minor BIGINT CHECK (progress_minor IS NULL OR progress_minor >= 0),
    progress_date DATE CHECK (progress_date IS NULL OR progress_date BETWEEN DATE '0001-01-01' AND DATE '9998-12-31'),
    archived BOOLEAN NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, goal_id, revision),
    FOREIGN KEY (owner_id, goal_id) REFERENCES manual_goals (owner_id, id),
    CHECK ((progress_minor IS NULL) = (progress_date IS NULL))
);
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_action_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_action_check CHECK (action IN ('CREATE', 'EDIT', 'DELETE', 'CATEGORY', 'ACCOUNT', 'IMPORT', 'TRANSFER_LINK', 'TRANSFER_UNLINK', 'ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE', 'REFUND_CREATE', 'REFUND_DELETE', 'GOAL_CREATE', 'GOAL_UPDATE'));
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_check CHECK (
    (status = 'CANCELED' AND action IS NULL AND payload IS NULL AND transaction_id IS NULL)
    OR (status = 'APPLIED' AND action IS NOT NULL AND payload IS NOT NULL AND (
        (action IN ('ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE', 'GOAL_CREATE', 'GOAL_UPDATE') AND transaction_id IS NULL)
        OR (action NOT IN ('ACCOUNT_CREATE', 'ACCOUNT_EDIT', 'ACCOUNT_DELETE', 'ACCOUNT_BALANCE', 'GOAL_CREATE', 'GOAL_UPDATE') AND transaction_id IS NOT NULL)
    ))
);

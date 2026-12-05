ALTER TABLE manual_accounts
    ADD COLUMN balance_minor BIGINT,
    ADD COLUMN balance_date DATE,
    ADD COLUMN balance_revision BIGINT NOT NULL DEFAULT 0 CHECK (balance_revision >= 0),
    ADD CONSTRAINT manual_balance_complete CHECK (
        (balance_minor IS NULL AND balance_date IS NULL)
        OR (balance_minor IS NOT NULL AND balance_date IS NOT NULL
            AND balance_minor BETWEEN -99999999999 AND 99999999999)
    );

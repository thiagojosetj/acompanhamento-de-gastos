CREATE TABLE manual_accounts (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    name VARCHAR(80) NOT NULL CHECK (length(trim(name)) > 0),
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('ACCOUNT', 'WALLET')),
    UNIQUE (owner_id, id),
    UNIQUE (owner_id, name)
);
ALTER TABLE manual_transactions ADD COLUMN account_id UUID;
ALTER TABLE manual_transactions ADD CONSTRAINT manual_account_owner_fk
    FOREIGN KEY (owner_id, account_id) REFERENCES manual_accounts (owner_id, id);

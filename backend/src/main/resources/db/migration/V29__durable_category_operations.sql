ALTER TABLE manual_categories ADD COLUMN revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0);
CREATE FUNCTION advance_category_revision() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.revision = 9223372036854775807 THEN RAISE EXCEPTION 'category revision exhausted' USING ERRCODE = '23514'; END IF;
    NEW.revision := OLD.revision + 1;
    RETURN NEW;
END $$;
CREATE TRIGGER advance_category_revision BEFORE UPDATE ON manual_categories FOR EACH ROW EXECUTE FUNCTION advance_category_revision();
CREATE TABLE category_operation_reservations (
    owner_id TEXT NOT NULL CHECK (length(owner_id)>0), operation_id UUID NOT NULL,
    action TEXT NOT NULL CHECK (action IN ('CATEGORY_CREATE','CATEGORY_RENAME','CATEGORY_DELETE','CATEGORY_PARENT')),
    category_id UUID, revision BIGINT CHECK (revision >= 0 AND revision < 9223372036854775807),
    name VARCHAR(80), parent_id UUID, created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, operation_id)
);
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_action_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_action_check CHECK (action IN ('CREATE','EDIT','DELETE','CATEGORY','ACCOUNT','IMPORT','TRANSFER_LINK','TRANSFER_UNLINK','ACCOUNT_CREATE','ACCOUNT_EDIT','ACCOUNT_DELETE','ACCOUNT_BALANCE','REFUND_CREATE','REFUND_DELETE','GOAL_CREATE','GOAL_UPDATE','BUDGET_SET','CATEGORY_CREATE','CATEGORY_RENAME','CATEGORY_DELETE','CATEGORY_PARENT'));
ALTER TABLE ledger_operations DROP CONSTRAINT ledger_operations_check;
ALTER TABLE ledger_operations ADD CONSTRAINT ledger_operations_check CHECK (
    (status='CANCELED' AND action IS NULL AND payload IS NULL AND transaction_id IS NULL)
    OR (status='APPLIED' AND action IS NOT NULL AND payload IS NOT NULL AND (
        (action IN ('ACCOUNT_CREATE','ACCOUNT_EDIT','ACCOUNT_DELETE','ACCOUNT_BALANCE','GOAL_CREATE','GOAL_UPDATE','BUDGET_SET','CATEGORY_CREATE','CATEGORY_RENAME','CATEGORY_DELETE','CATEGORY_PARENT') AND transaction_id IS NULL)
        OR (action NOT IN ('ACCOUNT_CREATE','ACCOUNT_EDIT','ACCOUNT_DELETE','ACCOUNT_BALANCE','GOAL_CREATE','GOAL_UPDATE','BUDGET_SET','CATEGORY_CREATE','CATEGORY_RENAME','CATEGORY_DELETE','CATEGORY_PARENT') AND transaction_id IS NOT NULL)
    ))
);
CREATE TABLE category_identity_tombstones (id UUID PRIMARY KEY, owner_id TEXT NOT NULL CHECK (length(owner_id)>0));
INSERT INTO category_identity_tombstones(id,owner_id) SELECT id,owner_id FROM manual_categories;
CREATE FUNCTION reserve_category_identity() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO category_identity_tombstones(id,owner_id) VALUES (NEW.id,NEW.owner_id) ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN RAISE EXCEPTION 'category identity already used' USING ERRCODE = '23505'; END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER reserve_category_identity BEFORE INSERT ON manual_categories FOR EACH ROW EXECUTE FUNCTION reserve_category_identity();

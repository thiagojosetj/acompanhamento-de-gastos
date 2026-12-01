ALTER TABLE manual_transactions ADD COLUMN deleted_at TIMESTAMPTZ;
CREATE INDEX manual_transactions_owner_date_idx ON manual_transactions (owner_id, occurred_on) WHERE deleted_at IS NULL;

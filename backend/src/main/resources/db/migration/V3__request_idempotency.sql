ALTER TABLE manual_transactions ADD COLUMN request_id UUID;
CREATE UNIQUE INDEX manual_transactions_owner_request_idx ON manual_transactions (owner_id, request_id) WHERE request_id IS NOT NULL;

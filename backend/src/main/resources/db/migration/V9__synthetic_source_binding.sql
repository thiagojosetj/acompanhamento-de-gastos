-- Synthetic preparation only; identifiers are not encrypted.
CREATE TABLE synthetic_source_bindings (
    owner_id TEXT NOT NULL,
    source_id UUID NOT NULL,
    item_id UUID NOT NULL,
    PRIMARY KEY (owner_id, source_id),
    UNIQUE (owner_id, item_id),
    FOREIGN KEY (owner_id, source_id) REFERENCES reconciliation_sources (owner_id, id)
);

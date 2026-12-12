-- Synthetic test evidence only; never represents an actual provider or bank authorization.
CREATE TABLE synthetic_personal_evidence (
    owner_id TEXT NOT NULL,
    source_id UUID NOT NULL,
    item_id UUID NOT NULL,
    layer TEXT NOT NULL CHECK (layer IN ('PROVIDER', 'BANK')),
    active BOOLEAN NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (owner_id, source_id, layer),
    FOREIGN KEY (owner_id, source_id) REFERENCES synthetic_source_bindings (owner_id, source_id)
);

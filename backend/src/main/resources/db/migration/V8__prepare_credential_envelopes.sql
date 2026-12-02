-- The key remains outside PostgreSQL. Historical nonces are reserved across envelope replacements.
CREATE TABLE credential_nonce_registry (
    key_version INTEGER NOT NULL CHECK (key_version > 0),
    nonce BYTEA NOT NULL CHECK (octet_length(nonce) = 12),
    owner_id TEXT NOT NULL,
    source_id UUID NOT NULL,
    reserved_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (key_version, nonce),
    UNIQUE (key_version, nonce, owner_id, source_id),
    FOREIGN KEY (owner_id, source_id) REFERENCES reconciliation_sources (owner_id, id)
);
CREATE TABLE credential_envelopes (
    owner_id TEXT NOT NULL,
    source_id UUID NOT NULL,
    key_version INTEGER NOT NULL CHECK (key_version > 0),
    revision BIGINT NOT NULL CHECK (revision > 0),
    envelope BYTEA NOT NULL CHECK (octet_length(envelope) BETWEEN 30 AND 16413),
    envelope_nonce BYTEA GENERATED ALWAYS AS (substring(envelope FROM 2 FOR 12)) STORED,
    disabled_at TIMESTAMPTZ,
    disabled_consent_revision BIGINT,
    CHECK ((disabled_at IS NULL AND disabled_consent_revision IS NULL) OR
           (disabled_at IS NOT NULL AND disabled_consent_revision IS NOT NULL AND disabled_consent_revision >= 0)),
    PRIMARY KEY (owner_id, source_id),
    FOREIGN KEY (owner_id, source_id) REFERENCES reconciliation_sources (owner_id, id),
    FOREIGN KEY (key_version, envelope_nonce, owner_id, source_id)
        REFERENCES credential_nonce_registry (key_version, nonce, owner_id, source_id)
);

-- Existing sources remain denied until explicitly enabled.
ALTER TABLE reconciliation_sources ADD COLUMN local_consent_revision BIGINT NOT NULL DEFAULT 0 CHECK (local_consent_revision >= 0);
ALTER TABLE reconciliation_sources ADD COLUMN local_consent_active BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE reconciliation_sources ADD COLUMN local_consent_granted_at TIMESTAMPTZ;
ALTER TABLE reconciliation_sources ADD COLUMN local_consent_expires_at TIMESTAMPTZ;
ALTER TABLE reconciliation_sources ADD CONSTRAINT local_consent_valid_interval CHECK (
    NOT local_consent_active OR (local_consent_granted_at IS NOT NULL AND local_consent_expires_at IS NOT NULL
        AND local_consent_expires_at > local_consent_granted_at)
);

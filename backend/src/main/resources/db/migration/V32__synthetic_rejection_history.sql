-- Existing active rejections remain at revision zero with unknown prior history.
ALTER TABLE synthetic_capture_provenance ADD COLUMN decision_revision BIGINT NOT NULL DEFAULT 0
    CHECK (decision_revision >= 0);
ALTER TABLE synthetic_capture_provenance ADD COLUMN prior_decision_history_unknown BOOLEAN NOT NULL DEFAULT FALSE;
-- All V31 captures predate the event log; don't infer their prior history.
UPDATE synthetic_capture_provenance SET prior_decision_history_unknown = TRUE;

CREATE TABLE synthetic_decision_events (
    owner_id TEXT NOT NULL,
    capture_id UUID NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    action VARCHAR(16) NOT NULL CHECK (action IN ('LINK', 'UNLINK', 'UNLINK_DELETED', 'REJECT', 'REOPEN')),
    decided_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, capture_id, revision),
    FOREIGN KEY (owner_id, capture_id) REFERENCES synthetic_capture_provenance (owner_id, capture_id)
);

-- Every link transition for a synthetic capture advances the same decision revision,
-- including automatic unlink when the manual entry is deleted.
CREATE FUNCTION synthetic_record_link_decision() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE next_revision BIGINT;
DECLARE decision_action VARCHAR(16);
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.unlinked_at IS NOT NULL THEN RETURN NEW; END IF;
        decision_action := 'LINK';
    ELSE
        IF OLD.unlinked_at IS NOT NULL OR NEW.unlinked_at IS NULL THEN RETURN NEW; END IF;
        IF EXISTS (SELECT 1 FROM manual_transactions m WHERE m.owner_id = NEW.owner_id
                AND m.id = NEW.manual_transaction_id AND m.deleted_at IS NOT NULL) THEN
            decision_action := 'UNLINK_DELETED';
        ELSE
            decision_action := 'UNLINK';
        END IF;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM synthetic_capture_provenance p
            WHERE p.owner_id = NEW.owner_id AND p.capture_id = NEW.capture_id) THEN RETURN NEW; END IF;
    PERFORM s.id FROM reconciliation_sources s JOIN reconciliation_captures c
        ON c.owner_id = s.owner_id AND c.source_id = s.id
        WHERE c.owner_id = NEW.owner_id AND c.id = NEW.capture_id FOR UPDATE OF s;
    UPDATE synthetic_capture_provenance SET decision_revision = decision_revision + 1
        WHERE owner_id = NEW.owner_id AND capture_id = NEW.capture_id
        AND decision_revision < 9223372036854775807 RETURNING decision_revision INTO next_revision;
    IF NOT FOUND THEN
        -- Keep manual operations available at saturation, but never claim a complete history.
        UPDATE synthetic_capture_provenance SET prior_decision_history_unknown = TRUE
            WHERE owner_id = NEW.owner_id AND capture_id = NEW.capture_id
            AND decision_revision = 9223372036854775807;
        IF NOT FOUND THEN RAISE EXCEPTION 'Synthetic decision revision unavailable'; END IF;
        RETURN NEW;
    END IF;
    INSERT INTO synthetic_decision_events (owner_id, capture_id, revision, action)
        VALUES (NEW.owner_id, NEW.capture_id, next_revision, decision_action);
    RETURN NEW;
END $$;
CREATE TRIGGER synthetic_link_decision AFTER INSERT OR UPDATE OF unlinked_at ON reconciliation_links
    FOR EACH ROW EXECUTE FUNCTION synthetic_record_link_decision();

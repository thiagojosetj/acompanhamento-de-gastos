-- A migrated binding is the first observed value, not evidence of an uninterrupted history.
ALTER TABLE synthetic_source_bindings ADD COLUMN item_generation BIGINT NOT NULL DEFAULT 1
    CHECK (item_generation > 0);

CREATE TABLE synthetic_binding_history (
    owner_id TEXT NOT NULL,
    source_id UUID NOT NULL,
    item_generation BIGINT NOT NULL CHECK (item_generation > 0),
    item_id UUID NOT NULL,
    previous_item_id UUID,
    prior_history_unknown BOOLEAN NOT NULL DEFAULT FALSE,
    observed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (owner_id, source_id, item_generation),
    UNIQUE (owner_id, source_id, item_generation, item_id),
    FOREIGN KEY (owner_id, source_id) REFERENCES synthetic_source_bindings (owner_id, source_id),
    CHECK ((item_generation = 1 AND previous_item_id IS NULL)
        OR (item_generation > 1 AND previous_item_id IS NOT NULL AND previous_item_id <> item_id
            AND NOT prior_history_unknown))
);

INSERT INTO synthetic_binding_history (owner_id, source_id, item_generation, item_id, prior_history_unknown)
    SELECT owner_id, source_id, item_generation, item_id, TRUE FROM synthetic_source_bindings;

-- Do not acquire a source lock after a binding lock. Application commands lock the source first.
CREATE FUNCTION synthetic_binding_transition() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Synthetic binding history must be preserved';
    ELSIF TG_OP = 'INSERT' THEN
        IF NEW.item_generation IS DISTINCT FROM 1 THEN
            RAISE EXCEPTION 'Invalid initial synthetic generation';
        END IF;
    ELSE
        IF (OLD.owner_id, OLD.source_id, OLD.item_generation)
                IS DISTINCT FROM (NEW.owner_id, NEW.source_id, NEW.item_generation) THEN
            RAISE EXCEPTION 'Synthetic binding identity is immutable';
        END IF;
        IF OLD.item_id IS DISTINCT FROM NEW.item_id THEN
            IF OLD.item_generation = 9223372036854775807 THEN
                RAISE EXCEPTION 'Synthetic generation exhausted';
            END IF;
            NEW.item_generation := OLD.item_generation + 1;
        END IF;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER synthetic_binding_transition BEFORE INSERT OR UPDATE OR DELETE ON synthetic_source_bindings
    FOR EACH ROW EXECUTE FUNCTION synthetic_binding_transition();

CREATE FUNCTION synthetic_record_binding() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND OLD.item_id IS NOT DISTINCT FROM NEW.item_id THEN RETURN NEW; END IF;
    INSERT INTO synthetic_binding_history (owner_id, source_id, item_generation, item_id, previous_item_id)
        VALUES (NEW.owner_id, NEW.source_id, NEW.item_generation, NEW.item_id, OLD.item_id);
    RETURN NEW;
END $$;

CREATE TRIGGER synthetic_record_binding AFTER INSERT OR UPDATE OF item_id ON synthetic_source_bindings
    FOR EACH ROW EXECUTE FUNCTION synthetic_record_binding();

-- Acknowledgement authorizes use of this generation only. No earlier capture or evidence changes owner or origin.
CREATE TABLE synthetic_binding_reviews (
    owner_id TEXT NOT NULL,
    source_id UUID NOT NULL,
    item_generation BIGINT NOT NULL,
    item_id UUID NOT NULL,
    reviewed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (owner_id, source_id, item_generation),
    FOREIGN KEY (owner_id, source_id, item_generation, item_id)
        REFERENCES synthetic_binding_history (owner_id, source_id, item_generation, item_id)
);

CREATE VIEW synthetic_reviewed_bindings AS
    SELECT b.owner_id, b.source_id, b.item_generation, b.item_id
    FROM synthetic_source_bindings b
    JOIN synthetic_binding_history h USING (owner_id, source_id, item_generation, item_id)
    LEFT JOIN synthetic_binding_reviews r USING (owner_id, source_id, item_generation, item_id)
    WHERE (b.item_generation = 1 AND NOT h.prior_history_unknown) OR r.reviewed_at IS NOT NULL;

-- Legacy evidence and captures retain their recorded item, with no assumed generation.
ALTER TABLE synthetic_personal_evidence ADD COLUMN item_generation BIGINT,
    ADD FOREIGN KEY (owner_id, source_id, item_generation, item_id)
        REFERENCES synthetic_binding_history (owner_id, source_id, item_generation, item_id);

ALTER TABLE reconciliation_captures ADD UNIQUE (owner_id, source_id, id);
ALTER TABLE synthetic_capture_provenance
    ADD COLUMN source_id UUID,
    ADD COLUMN item_generation BIGINT,
    ADD COLUMN reader VARCHAR(8),
    ADD CHECK ((source_id IS NULL AND item_generation IS NULL AND reader IS NULL)
        OR (source_id IS NOT NULL AND item_generation IS NOT NULL AND reader IS NOT NULL
            AND reader IN ('PERSONAL', 'SANDBOX'))),
    ADD FOREIGN KEY (owner_id, source_id, capture_id)
        REFERENCES reconciliation_captures (owner_id, source_id, id),
    ADD FOREIGN KEY (owner_id, source_id, item_generation, item_id)
        REFERENCES synthetic_binding_history (owner_id, source_id, item_generation, item_id);

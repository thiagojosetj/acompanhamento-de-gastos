-- Synthetic provenance is recorded prospectively; existing captures are not attributed.
CREATE TABLE synthetic_capture_provenance (
    owner_id TEXT NOT NULL,
    capture_id UUID NOT NULL,
    item_id UUID NOT NULL,
    PRIMARY KEY (owner_id, capture_id),
    FOREIGN KEY (owner_id, capture_id) REFERENCES reconciliation_captures (owner_id, id)
);

CREATE TABLE synthetic_capture_rejections (
    owner_id TEXT NOT NULL,
    capture_id UUID NOT NULL,
    rejected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, capture_id),
    FOREIGN KEY (owner_id, capture_id) REFERENCES synthetic_capture_provenance (owner_id, capture_id)
);

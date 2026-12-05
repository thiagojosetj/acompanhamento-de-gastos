CREATE TABLE manual_categories (
    id UUID PRIMARY KEY,
    owner_id TEXT NOT NULL CHECK (length(owner_id) > 0),
    name VARCHAR(80) NOT NULL CHECK (length(trim(name)) > 0),
    UNIQUE (owner_id, id),
    UNIQUE (owner_id, name)
);

ALTER TABLE manual_transactions ADD COLUMN category_id UUID;
ALTER TABLE manual_transactions ADD CONSTRAINT manual_category_owner_fk
    FOREIGN KEY (owner_id, category_id) REFERENCES manual_categories (owner_id, id);

ALTER TABLE manual_categories ADD COLUMN parent_id UUID;
ALTER TABLE manual_categories ADD CONSTRAINT category_parent_owner_fk
    FOREIGN KEY (owner_id, parent_id) REFERENCES manual_categories (owner_id, id);
ALTER TABLE manual_categories ADD CONSTRAINT category_not_own_parent CHECK (id <> parent_id);

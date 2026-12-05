CREATE TABLE monthly_category_budgets (
    owner_id TEXT NOT NULL,
    category_id UUID NOT NULL,
    budget_month DATE NOT NULL CHECK (EXTRACT(DAY FROM budget_month) = 1),
    amount_minor BIGINT CHECK (amount_minor BETWEEN 0 AND 99999999999),
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    PRIMARY KEY (owner_id, category_id, budget_month),
    FOREIGN KEY (owner_id, category_id) REFERENCES manual_categories (owner_id, id)
);

ALTER TABLE settlement
    ADD COLUMN points_usage_amount DECIMAL(15,0) NULL CHECK (points_usage_amount >= 0);

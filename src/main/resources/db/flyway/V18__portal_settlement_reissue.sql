ALTER TABLE settlement ADD COLUMN reissue_count INT NOT NULL DEFAULT 0,
    ADD COLUMN reissued_at DATETIME NULL,
    ADD COLUMN reissue_reason VARCHAR(1000) NULL,
    ADD CONSTRAINT ck_settlement_reissue_count CHECK (reissue_count>=0);
ALTER TABLE settlement_line ADD COLUMN adjusted_amount DECIMAL(15,0) NULL;

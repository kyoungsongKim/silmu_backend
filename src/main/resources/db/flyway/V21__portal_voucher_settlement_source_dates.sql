ALTER TABLE quick_voucher
    ADD COLUMN end_date DATE NULL,
    ADD COLUMN source_settlement_id BIGINT NULL,
    ADD COLUMN source_key VARCHAR(50) NULL,
    ADD CONSTRAINT fk_voucher_source_statement FOREIGN KEY (source_settlement_id) REFERENCES settlement(id),
    ADD UNIQUE KEY uq_voucher_source (source_settlement_id,source_key);
UPDATE quick_voucher SET end_date=voucher_date;
ALTER TABLE quick_voucher MODIFY end_date DATE NOT NULL;

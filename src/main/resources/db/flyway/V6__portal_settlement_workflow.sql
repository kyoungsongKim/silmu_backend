ALTER TABLE card_user ADD auth_version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE settlement ADD version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE settlement ADD token_enc VARBINARY(512);
-- Late manual issuance must preserve both the actual issuance timestamp and fixed deadline.
ALTER TABLE settlement DROP CONSTRAINT ck_settlement_due;
ALTER TABLE mail_log
    ADD delivery_key VARCHAR(150) UNIQUE,
    ADD settlement_id BIGINT,
    ADD body_enc LONGBLOB,
    ADD next_attempt_at DATETIME,
    ADD claimed_at DATETIME,
    ADD CONSTRAINT fk_mail_settlement FOREIGN KEY (settlement_id) REFERENCES settlement(id);
ALTER TABLE `transaction`
    ADD card_no_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    ADD account_no_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin;
INSERT INTO setting(`key`,`value`) VALUES
('settlement.link_valid_days','90');
-- TODO(자료 대기): actual business units, category codes, Shinhan mapping, accounting workbook, SMTP.

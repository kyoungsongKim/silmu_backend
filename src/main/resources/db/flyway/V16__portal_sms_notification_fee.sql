ALTER TABLE card_user ADD COLUMN sms_fee_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE settlement ADD COLUMN sms_fee_cas DECIMAL(15,0) NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_settlement_sms_fee CHECK (sms_fee_cas IN (0,100));

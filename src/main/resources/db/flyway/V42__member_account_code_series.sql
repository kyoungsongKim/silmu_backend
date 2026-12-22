ALTER TABLE card_user
    ADD COLUMN account_code_series VARCHAR(1) NOT NULL DEFAULT '8',
    ADD CONSTRAINT ck_card_user_account_code_series CHECK (account_code_series IN ('5', '8'));

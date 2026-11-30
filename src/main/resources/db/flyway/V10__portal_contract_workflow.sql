ALTER TABLE contract ADD token_enc VARBINARY(512), ADD created_by BIGINT,
    ADD rejection_reason VARCHAR(1000), ADD version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT fk_contract_creator FOREIGN KEY(created_by) REFERENCES admin_user(id);
ALTER TABLE contract_template ADD seal_path VARCHAR(1000);
ALTER TABLE mail_log ADD contract_id BIGINT, ADD attachment_path VARCHAR(1000),
    ADD CONSTRAINT fk_mail_contract FOREIGN KEY(contract_id) REFERENCES contract(id);
INSERT INTO setting(`key`,`value`) VALUES ('contract.reminder_days_before','3');
-- TODO(자료 대기): register approved multilingual contract clauses and company seal explicitly.

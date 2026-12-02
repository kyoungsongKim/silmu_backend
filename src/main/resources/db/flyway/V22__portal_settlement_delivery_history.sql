ALTER TABLE mail_log
    ADD COLUMN scheduled_at DATETIME NULL,
    ADD COLUMN request_key VARCHAR(150) NULL,
    ADD COLUMN requested_by BIGINT NULL,
    ADD COLUMN error_code VARCHAR(40) NULL;
UPDATE mail_log SET scheduled_at=created_at,
    request_key=COALESCE(SUBSTRING_INDEX(delivery_key,':to:',1),CONCAT('legacy:',id));
ALTER TABLE mail_log MODIFY scheduled_at DATETIME NOT NULL,
    MODIFY request_key VARCHAR(150) NOT NULL,
    ADD CONSTRAINT fk_mail_requester FOREIGN KEY (requested_by) REFERENCES admin_user(id),
    ADD INDEX ix_mail_statement_request (settlement_id,request_key,id);
CREATE TABLE mail_attempt (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    mail_log_id BIGINT NOT NULL,
    started_at DATETIME NOT NULL,
    finished_at DATETIME NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('SENDING','SENT','FAILED')),
    error_code VARCHAR(40) NULL,
    CONSTRAINT fk_mail_attempt_log FOREIGN KEY (mail_log_id) REFERENCES mail_log(id) ON DELETE CASCADE,
    INDEX ix_mail_attempt_log (mail_log_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE settlement_issue_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    settlement_id BIGINT NOT NULL,
    kind VARCHAR(20) NOT NULL CHECK (kind IN ('INITIAL','REISSUE')),
    revision INT NOT NULL,
    issued_at DATETIME NOT NULL,
    due_at DATETIME NULL,
    total_amount DECIMAL(15,0) NULL,
    reason VARCHAR(1000) NULL,
    actor_id BIGINT NULL,
    legacy BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fk_issue_history_statement FOREIGN KEY (settlement_id) REFERENCES settlement(id) ON DELETE CASCADE,
    CONSTRAINT fk_issue_history_actor FOREIGN KEY (actor_id) REFERENCES admin_user(id),
    UNIQUE KEY uq_statement_revision (settlement_id,revision)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
INSERT INTO settlement_issue_history(settlement_id,kind,revision,issued_at,due_at,total_amount,legacy)
SELECT id,'INITIAL',0,issued_at,IF(reissue_count=0,due_at,NULL),IF(reissue_count=0,total_amount,NULL),TRUE FROM settlement;
INSERT INTO settlement_issue_history(settlement_id,kind,revision,issued_at,due_at,total_amount,reason,legacy)
SELECT id,'REISSUE',reissue_count,reissued_at,due_at,total_amount,reissue_reason,TRUE FROM settlement WHERE reissue_count>0 AND reissued_at IS NOT NULL;
INSERT INTO setting(`key`,`value`) VALUES ('portal.instance_id',UUID());

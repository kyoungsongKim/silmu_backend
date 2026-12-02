ALTER TABLE mail_log
    MODIFY COLUMN status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','SENDING','SENT','FAILED','CANCELLED')),
    ADD COLUMN cancelled_at DATETIME NULL,
    ADD COLUMN cancelled_by BIGINT NULL,
    ADD CONSTRAINT fk_mail_canceller FOREIGN KEY (cancelled_by) REFERENCES admin_user(id);

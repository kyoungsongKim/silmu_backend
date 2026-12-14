ALTER TABLE card_point_movement
    MODIFY COLUMN kind VARCHAR(16) NOT NULL CHECK (kind IN ('DEBIT','RESTORE','ACCRUAL','ACCRUAL_REVERSE','ADJUST','RECONCILE','MANUAL_CREDIT','CREDIT_CANCEL')),
    DROP CONSTRAINT ck_point_movement_kind,
    ADD CONSTRAINT ck_point_movement_kind CHECK ((kind IN ('DEBIT','ACCRUAL_REVERSE','CREDIT_CANCEL') AND amount>0) OR (kind IN ('RESTORE','ACCRUAL','MANUAL_CREDIT') AND amount<0) OR kind IN ('ADJUST','RECONCILE')),
    ADD COLUMN note VARCHAR(500) NULL,
    ADD COLUMN cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN reverses_id BIGINT NULL,
    ADD UNIQUE KEY uq_point_credit_cancel (reverses_id),
    ADD CONSTRAINT fk_point_credit_cancel FOREIGN KEY (reverses_id) REFERENCES card_point_movement(id);

ALTER TABLE point_accrual
    MODIFY COLUMN state VARCHAR(20) NOT NULL CHECK (state IN ('PENDING','POSTED','REVERSED','CANCELLED'));

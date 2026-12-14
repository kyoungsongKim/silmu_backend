CREATE TABLE card_point_opening (
    card_id BIGINT PRIMARY KEY,
    registered_points BIGINT NULL,
    opening_balance BIGINT NULL,
    source VARCHAR(20) NOT NULL CHECK (source IN ('INITIAL','HISTORY_START')),
    opened_at DATETIME(6) NOT NULL,
    actor_id BIGINT NULL,
    CONSTRAINT fk_point_opening_card FOREIGN KEY (card_id) REFERENCES card(id),
    CONSTRAINT fk_point_opening_actor FOREIGN KEY (actor_id) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO card_point_opening(card_id,registered_points,opening_balance,source,opened_at,actor_id)
SELECT c.id,NULL,COALESCE(m.balance_before,c.remaining_points),'HISTORY_START',COALESCE(m.recorded_at,CURRENT_TIMESTAMP(6)),NULL
FROM card c LEFT JOIN card_point_movement m ON m.id=(SELECT MIN(p.id) FROM card_point_movement p WHERE p.card_id=c.id);

CREATE TABLE point_accrual_rate (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    effective_month CHAR(7) NOT NULL,
    percent INT NOT NULL CHECK (percent IN (1,2)),
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_point_rate_month (user_id,effective_month),
    CONSTRAINT fk_point_rate_user FOREIGN KEY (user_id) REFERENCES card_user(id),
    CONSTRAINT fk_point_rate_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE point_accrual (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    settlement_id BIGINT NOT NULL,
    card_id BIGINT NOT NULL,
    policy_id BIGINT NOT NULL,
    usage_month CHAR(7) NOT NULL,
    accrual_month CHAR(7) NOT NULL,
    percent INT NOT NULL CHECK (percent IN (1,2)),
    eligible_amount DECIMAL(15,0) NOT NULL,
    points BIGINT NOT NULL CHECK (points>=0),
    granted BIGINT NOT NULL CHECK (granted>=0),
    state VARCHAR(20) NOT NULL CHECK (state IN ('PENDING','POSTED','REVERSED')),
    source_version BIGINT NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    credited_at DATETIME(6) NULL,
    UNIQUE KEY uq_point_accrual (settlement_id,card_id),
    KEY ix_point_accrual_month (accrual_month,state,id),
    CONSTRAINT fk_point_accrual_statement FOREIGN KEY (settlement_id) REFERENCES settlement(id),
    CONSTRAINT fk_point_accrual_card FOREIGN KEY (card_id) REFERENCES card(id),
    CONSTRAINT fk_point_accrual_policy FOREIGN KEY (policy_id) REFERENCES point_accrual_rate(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE card_point_movement
    MODIFY COLUMN settlement_id BIGINT NULL,
    MODIFY COLUMN statement_version BIGINT NULL,
    MODIFY COLUMN kind VARCHAR(16) NOT NULL CHECK (kind IN ('DEBIT','RESTORE','ACCRUAL','ACCRUAL_REVERSE','ADJUST','RECONCILE')),
    MODIFY COLUMN actor_id BIGINT NULL,
    DROP CONSTRAINT ck_point_movement_kind,
    ADD CONSTRAINT ck_point_movement_kind CHECK ((kind IN ('DEBIT','ACCRUAL_REVERSE') AND amount>0) OR (kind IN ('RESTORE','ACCRUAL') AND amount<0) OR kind IN ('ADJUST','RECONCILE')),
    ADD COLUMN source_month CHAR(7) NULL,
    ADD COLUMN eligible_amount DECIMAL(15,0) NULL,
    ADD COLUMN rate_percent INT NULL;

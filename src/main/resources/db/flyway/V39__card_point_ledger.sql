ALTER TABLE card
    MODIFY COLUMN remaining_points BIGINT NULL CHECK (remaining_points BETWEEN -999999999999999 AND 999999999999999),
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE settlement_point_request (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_id BIGINT NOT NULL,
    card_id BIGINT NOT NULL,
    amount DECIMAL(15,0) NOT NULL CHECK (amount >= 0),
    CONSTRAINT fk_point_request_statement FOREIGN KEY (settlement_id) REFERENCES settlement(id),
    CONSTRAINT fk_point_request_card FOREIGN KEY (card_id) REFERENCES card(id),
    UNIQUE KEY uq_point_request (settlement_id, card_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE card_point_movement (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_id BIGINT NOT NULL,
    card_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    `year_month` CHAR(7) NOT NULL,
    name VARCHAR(100) NOT NULL,
    unit_name VARCHAR(100) NOT NULL,
    card_last4 CHAR(4) NOT NULL,
    bank VARCHAR(100) NOT NULL,
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('DEBIT','RESTORE')),
    amount BIGINT NOT NULL CHECK (amount BETWEEN -999999999999999 AND 999999999999999 AND amount <> 0),
    balance_before BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    statement_version BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_point_movement_statement FOREIGN KEY (settlement_id) REFERENCES settlement(id),
    CONSTRAINT fk_point_movement_card FOREIGN KEY (card_id) REFERENCES card(id),
    CONSTRAINT fk_point_movement_user FOREIGN KEY (user_id) REFERENCES card_user(id),
    CONSTRAINT fk_point_movement_actor FOREIGN KEY (actor_id) REFERENCES admin_user(id),
    CONSTRAINT ck_point_movement_balance CHECK (balance_after = balance_before - amount),
    CONSTRAINT ck_point_movement_kind CHECK ((kind='DEBIT' AND amount>0) OR (kind='RESTORE' AND amount<0)),
    UNIQUE KEY uq_point_movement (settlement_id,card_id,kind,statement_version),
    KEY ix_point_movement_month (`year_month`,user_id,card_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

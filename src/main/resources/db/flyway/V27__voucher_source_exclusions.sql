CREATE TABLE voucher_source_exclusion (
    settlement_id BIGINT NOT NULL,
    source_key VARCHAR(50) NOT NULL,
    excluded_by BIGINT NOT NULL,
    excluded_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (settlement_id,source_key),
    CONSTRAINT fk_voucher_exclusion_statement FOREIGN KEY (settlement_id) REFERENCES settlement(id),
    CONSTRAINT fk_voucher_exclusion_actor FOREIGN KEY (excluded_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

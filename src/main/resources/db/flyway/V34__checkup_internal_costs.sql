CREATE TABLE checkup_internal_cost (
    cost_year SMALLINT NOT NULL PRIMARY KEY CHECK (cost_year BETWEEN 1900 AND 9999),
    payload LONGTEXT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_checkup_internal_cost_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

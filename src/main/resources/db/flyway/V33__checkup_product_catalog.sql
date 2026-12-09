CREATE TABLE checkup_product_catalog (
    price_year SMALLINT NOT NULL PRIMARY KEY CHECK (price_year BETWEEN 1900 AND 9999),
    payload LONGTEXT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_checkup_catalog_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

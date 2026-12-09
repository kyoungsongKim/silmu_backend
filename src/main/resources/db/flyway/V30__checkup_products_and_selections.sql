CREATE TABLE checkup_product_price (
    price_year SMALLINT NOT NULL CHECK (price_year BETWEEN 1900 AND 9999),
    product_kind VARCHAR(16) NOT NULL CHECK (product_kind IN ('BASIC','ADVANCED')),
    cost DECIMAL(15,0) NOT NULL CHECK (cost >= 0),
    price DECIMAL(15,0) NOT NULL CHECK (price >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (price_year,product_kind),
    CONSTRAINT fk_checkup_product_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE checkup_selection (
    recipient_id BIGINT NOT NULL,
    checkup_year SMALLINT NOT NULL CHECK (checkup_year BETWEEN 1900 AND 9999),
    payload BLOB NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (recipient_id,checkup_year),
    CONSTRAINT fk_checkup_selection_recipient FOREIGN KEY (recipient_id) REFERENCES checkup_recipient(id),
    CONSTRAINT fk_checkup_selection_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

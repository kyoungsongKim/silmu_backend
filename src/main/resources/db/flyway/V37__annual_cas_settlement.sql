CREATE TABLE cas_person (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_year SMALLINT NOT NULL CHECK (settlement_year BETWEEN 1900 AND 9999),
    code_hash CHAR(64) NOT NULL,
    profile_enc BLOB NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_cas_year_code (settlement_year,code_hash),
    CONSTRAINT fk_cas_person_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE cas_amount (
    person_id BIGINT NOT NULL,
    category VARCHAR(20) NOT NULL CHECK (category IN ('CAS','SALARY','HEALTH','PENSION','EMPLOYMENT','INDUSTRIAL','RETIREMENT','RESIDENT','PREVIOUS')),
    amounts_enc BLOB NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (person_id,category),
    CONSTRAINT fk_cas_amount_person FOREIGN KEY (person_id) REFERENCES cas_person(id),
    CONSTRAINT fk_cas_amount_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE cas_import_ticket (
    ticket CHAR(43) NOT NULL PRIMARY KEY,
    created_by BIGINT NOT NULL,
    payload_enc MEDIUMBLOB NOT NULL,
    expires_at DATETIME NOT NULL,
    confirmed_at DATETIME NULL,
    row_count INT NOT NULL,
    CONSTRAINT fk_cas_import_actor FOREIGN KEY (created_by) REFERENCES admin_user(id),
    INDEX ix_cas_import_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

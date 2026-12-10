CREATE TABLE cas_import_mapping (
    ticket CHAR(43) NOT NULL PRIMARY KEY,
    plan_enc MEDIUMBLOB NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_cas_mapping_ticket FOREIGN KEY (ticket) REFERENCES cas_import_ticket(ticket) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE cas_settlement_year (
    settlement_year SMALLINT NOT NULL PRIMARY KEY CHECK (settlement_year BETWEEN 1900 AND 9999)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE quick_voucher (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    voucher_date DATE NOT NULL,
    direction VARCHAR(12) NOT NULL CHECK (direction IN ('WITHDRAWAL','DEPOSIT')),
    account_id BIGINT NOT NULL,
    summary_code VARCHAR(40) NOT NULL,
    summary VARCHAR(255) NOT NULL,
    total DECIMAL(15,0) NOT NULL CHECK (total>0),
    lines_json JSON NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_by BIGINT NOT NULL,
    updated_by BIGINT NOT NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    CONSTRAINT fk_quick_voucher_account FOREIGN KEY (account_id) REFERENCES card(id),
    CONSTRAINT fk_quick_voucher_creator FOREIGN KEY (created_by) REFERENCES admin_user(id),
    CONSTRAINT fk_quick_voucher_editor FOREIGN KEY (updated_by) REFERENCES admin_user(id),
    INDEX ix_quick_voucher_date (voucher_date,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE quick_voucher_preset (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL UNIQUE,
    payload JSON NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME NOT NULL,
    CONSTRAINT fk_quick_preset_creator FOREIGN KEY (created_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
UPDATE page SET phase=1 WHERE page_code IN ('M-ACC','ACC-01');

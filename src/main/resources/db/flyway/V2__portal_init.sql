-- All DATETIME values represent KST. AES-GCM payloads include nonce and tag.
CREATE TABLE role_group (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    super_admin BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE admin_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    login_id VARCHAR(100) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(254) NOT NULL UNIQUE,
    role_group_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    login_fail_count INT NOT NULL DEFAULT 0 CHECK (login_fail_count >= 0),
    locked_until DATETIME,
    CONSTRAINT fk_admin_group FOREIGN KEY (role_group_id) REFERENCES role_group(id),
    CONSTRAINT ck_admin_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE page (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    page_code VARCHAR(40) NOT NULL UNIQUE,
    menu_path VARCHAR(300) NOT NULL,
    name_ko VARCHAR(100) NOT NULL,
    name_en VARCHAR(150) NOT NULL,
    name_vi VARCHAR(150) NOT NULL,
    name_th VARCHAR(150) NOT NULL,
    url VARCHAR(255) UNIQUE,
    sort INT NOT NULL,
    parent_id BIGINT,
    page_type VARCHAR(20) NOT NULL DEFAULT 'ADMIN',
    menu_visible BOOLEAN NOT NULL DEFAULT TRUE,
    super_only BOOLEAN NOT NULL DEFAULT FALSE,
    phase SMALLINT NOT NULL DEFAULT 1 CHECK (phase IN (1, 2)),
    CONSTRAINT fk_page_parent FOREIGN KEY (parent_id) REFERENCES page(id),
    CONSTRAINT ck_page_type CHECK (page_type IN ('FOLDER', 'ADMIN', 'PUBLIC', 'CARD_USER')),
    INDEX ix_page_parent_sort (parent_id, sort)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Separate foreign keys prevent dangling polymorphic subject_id references.
-- NULL permissions inherit; FALSE explicitly denies; TRUE explicitly grants.
CREATE TABLE page_permission (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    page_id BIGINT NOT NULL,
    role_group_id BIGINT,
    admin_user_id BIGINT,
    can_view BOOLEAN,
    can_create BOOLEAN,
    can_edit BOOLEAN,
    can_delete BOOLEAN,
    can_download BOOLEAN,
    can_send BOOLEAN,
    CONSTRAINT fk_permission_page FOREIGN KEY (page_id) REFERENCES page(id),
    CONSTRAINT fk_permission_group FOREIGN KEY (role_group_id) REFERENCES role_group(id),
    CONSTRAINT fk_permission_user FOREIGN KEY (admin_user_id) REFERENCES admin_user(id),
    CONSTRAINT ck_permission_subject CHECK (
        (role_group_id IS NOT NULL AND admin_user_id IS NULL) OR
        (role_group_id IS NULL AND admin_user_id IS NOT NULL)
    ),
    UNIQUE KEY uq_permission_group (page_id, role_group_id),
    UNIQUE KEY uq_permission_user (page_id, admin_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE business_unit (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    code VARCHAR(40) NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE card_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(254) NOT NULL UNIQUE,
    business_unit_id BIGINT NOT NULL,
    lang CHAR(2) NOT NULL DEFAULT 'KO' CHECK (lang IN ('KO', 'EN', 'VI', 'TH')),
    pin_hash VARCHAR(100) NOT NULL,
    pin_change_required BOOLEAN NOT NULL DEFAULT TRUE,
    pin_fail_count INT NOT NULL DEFAULT 0 CHECK (pin_fail_count >= 0),
    locked_until DATETIME,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    CONSTRAINT fk_card_user_unit FOREIGN KEY (business_unit_id) REFERENCES business_unit(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE card (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    card_user_id BIGINT NOT NULL,
    card_no_enc VARBINARY(512) NOT NULL,
    card_no_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    card_no_last4 CHAR(4) NOT NULL CHECK (card_no_last4 REGEXP '^[0-9]{4}$'),
    bank_name VARCHAR(100) NOT NULL,
    account_no_enc VARBINARY(512) NOT NULL,
    account_no_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    account_no_last4 CHAR(4) NOT NULL CHECK (account_no_last4 REGEXP '^[0-9]{4}$'),
    contract_start DATE,
    contract_end DATE,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    CONSTRAINT fk_card_user FOREIGN KEY (card_user_id) REFERENCES card_user(id),
    CONSTRAINT ck_card_period CHECK (contract_end >= contract_start),
    INDEX ix_card_account_hash (account_no_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE tx_mapping (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    header_row INT NOT NULL CHECK (header_row >= 1),
    column_map JSON NOT NULL,
    active BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE tx_upload (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    `year_month` CHAR(7) NOT NULL CHECK (`year_month` REGEXP '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    file_path VARCHAR(1000) NOT NULL,
    file_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    mapping_id BIGINT NOT NULL,
    row_count INT NOT NULL CHECK (row_count >= 0),
    uploaded_by BIGINT NOT NULL,
    uploaded_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_upload_mapping FOREIGN KEY (mapping_id) REFERENCES tx_mapping(id),
    CONSTRAINT fk_upload_admin FOREIGN KEY (uploaded_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `transaction` (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    upload_id BIGINT NOT NULL,
    card_id BIGINT,
    tx_date DATE NOT NULL,
    merchant VARCHAR(255) NOT NULL,
    amount DECIMAL(15,0) NOT NULL,
    approval_no VARCHAR(100),
    dedup_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    raw JSON NOT NULL COMMENT 'Non-sensitive original fields only; no plaintext card/account numbers',
    CONSTRAINT fk_tx_upload FOREIGN KEY (upload_id) REFERENCES tx_upload(id),
    CONSTRAINT fk_tx_card FOREIGN KEY (card_id) REFERENCES card(id),
    INDEX ix_tx_card_date (card_id, tx_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE expense_category (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name_ko VARCHAR(100) NOT NULL,
    name_en VARCHAR(150) NOT NULL,
    name_vi VARCHAR(150) NOT NULL,
    name_th VARCHAR(150) NOT NULL,
    account_code VARCHAR(100),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    sort INT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE settlement (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    card_user_id BIGINT NOT NULL,
    `year_month` CHAR(7) NOT NULL CHECK (`year_month` REGEXP '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    total_amount DECIMAL(15,0) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED', 'DRAFT', 'SUBMITTED', 'APPROVED')),
    issued_at DATETIME NOT NULL,
    due_at DATETIME NOT NULL,
    submitted_at DATETIME,
    approved_at DATETIME,
    approved_by BIGINT,
    rejection_reason TEXT,
    is_late BOOLEAN NOT NULL DEFAULT FALSE,
    late_waived BOOLEAN NOT NULL DEFAULT FALSE,
    waiver_reason TEXT,
    waived_by BIGINT,
    waived_at DATETIME,
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    token_expires_at DATETIME NOT NULL,
    CONSTRAINT fk_settlement_user FOREIGN KEY (card_user_id) REFERENCES card_user(id),
    CONSTRAINT fk_settlement_approver FOREIGN KEY (approved_by) REFERENCES admin_user(id),
    CONSTRAINT fk_settlement_waiver FOREIGN KEY (waived_by) REFERENCES admin_user(id),
    CONSTRAINT ck_settlement_due CHECK (due_at >= issued_at),
    CONSTRAINT ck_settlement_waiver CHECK (late_waived = FALSE OR
        (is_late = TRUE AND waiver_reason IS NOT NULL AND CHAR_LENGTH(TRIM(waiver_reason)) > 0
         AND waived_by IS NOT NULL AND waived_at IS NOT NULL)),
    UNIQUE KEY uq_settlement_user_month (card_user_id, `year_month`),
    INDEX ix_settlement_month_status (`year_month`, status),
    INDEX ix_settlement_due (due_at, submitted_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE settlement_line (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    settlement_id BIGINT NOT NULL,
    transaction_id BIGINT NOT NULL UNIQUE,
    category_id BIGINT,
    project_name VARCHAR(255),
    content TEXT,
    internal_people VARCHAR(500),
    external_people VARCHAR(500),
    CONSTRAINT fk_line_settlement FOREIGN KEY (settlement_id) REFERENCES settlement(id),
    CONSTRAINT fk_line_transaction FOREIGN KEY (transaction_id) REFERENCES `transaction`(id),
    CONSTRAINT fk_line_category FOREIGN KEY (category_id) REFERENCES expense_category(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE settlement_attachment (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    settlement_line_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    file_path VARCHAR(1000) NOT NULL,
    uploaded_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_attachment_line FOREIGN KEY (settlement_line_id) REFERENCES settlement_line(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE export_template (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    file_path VARCHAR(1000) NOT NULL,
    start_row INT NOT NULL CHECK (start_row >= 1),
    cell_map JSON NOT NULL,
    code_map JSON NOT NULL,
    version INT NOT NULL CHECK (version >= 1),
    effective_from DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT FALSE,
    active_slot TINYINT GENERATED ALWAYS AS (CASE WHEN active THEN 1 ELSE NULL END) PERSISTENT,
    UNIQUE KEY uq_export_active (active_slot),
    UNIQUE KEY uq_export_version (name, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE contract_template (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    version INT NOT NULL CHECK (version >= 1),
    clauses JSON NOT NULL,
    variables JSON NOT NULL,
    UNIQUE KEY uq_contract_template_version (name, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE contract (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    template_id BIGINT NOT NULL,
    card_user_id BIGINT NOT NULL,
    content_snapshot JSON NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'SENT', 'VIEWED', 'SIGNED', 'REJECTED', 'EXPIRED', 'CANCELLED')),
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin UNIQUE,
    sent_at DATETIME,
    expires_at DATETIME,
    signed_at DATETIME,
    contract_start DATE,
    contract_end DATE,
    CONSTRAINT fk_contract_template FOREIGN KEY (template_id) REFERENCES contract_template(id),
    CONSTRAINT fk_contract_user FOREIGN KEY (card_user_id) REFERENCES card_user(id),
    CONSTRAINT ck_contract_period CHECK (contract_end >= contract_start),
    INDEX ix_contract_status_expiry (status, expires_at),
    INDEX ix_contract_end (contract_end)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE signature (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    contract_id BIGINT NOT NULL UNIQUE,
    image_path VARCHAR(1000),
    typed_name VARCHAR(100),
    signed_at DATETIME NOT NULL,
    ip VARCHAR(45) NOT NULL,
    user_agent VARCHAR(1000) NOT NULL,
    doc_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    pdf_path VARCHAR(1000) NOT NULL,
    CONSTRAINT fk_signature_contract FOREIGN KEY (contract_id) REFERENCES contract(id),
    CONSTRAINT ck_signature_input CHECK (image_path IS NOT NULL OR typed_name IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE mail_template (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    type VARCHAR(40) NOT NULL,
    lang CHAR(2) NOT NULL CHECK (lang IN ('KO', 'EN', 'VI', 'TH')),
    subject VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    UNIQUE KEY uq_mail_template_language (type, lang)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE mail_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    type VARCHAR(40) NOT NULL,
    to_email VARCHAR(254) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'FAILED')),
    retry_count INT NOT NULL DEFAULT 0 CHECK (retry_count BETWEEN 0 AND 3),
    sent_at DATETIME,
    error TEXT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX ix_mail_retry (status, retry_count, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE audit_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    actor_type VARCHAR(20) NOT NULL CHECK (actor_type IN ('ADMIN', 'CARD_USER', 'SYSTEM')),
    actor_id BIGINT,
    action VARCHAR(100) NOT NULL,
    target VARCHAR(255) NOT NULL,
    ip VARCHAR(45),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX ix_audit_target_time (target, created_at),
    INDEX ix_audit_actor_time (actor_type, actor_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE setting (
    `key` VARCHAR(100) PRIMARY KEY,
    `value` TEXT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Count waivers separately from effective lateness. Late submissions retain is_late.
CREATE VIEW late_summary AS
SELECT yearly.card_user_id, yearly.`year`, yearly.late_count,
       totals.total_late_count, yearly.avg_late_days, yearly.recent_late_month
FROM (
    SELECT card_user_id, CAST(LEFT(`year_month`, 4) AS UNSIGNED) AS `year`,
           SUM(is_late AND NOT late_waived) AS late_count,
           AVG(CASE WHEN is_late AND NOT late_waived THEN
               GREATEST(0, DATEDIFF(COALESCE(submitted_at, CURRENT_TIMESTAMP), due_at)) END) AS avg_late_days,
           MAX(CASE WHEN is_late AND NOT late_waived THEN `year_month` END) AS recent_late_month
    FROM settlement
    GROUP BY card_user_id, CAST(LEFT(`year_month`, 4) AS UNSIGNED)
) yearly
JOIN (
    SELECT card_user_id, SUM(is_late AND NOT late_waived) AS total_late_count
    FROM settlement GROUP BY card_user_id
) totals ON totals.card_user_id = yearly.card_user_id;

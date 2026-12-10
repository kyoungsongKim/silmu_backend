CREATE TABLE portal_mail_contact (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scope VARCHAR(20) NOT NULL CHECK (scope IN ('HEALTHCARE','CAS')),
    name VARCHAR(100) NOT NULL,
    email VARCHAR(254) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    active_slot TINYINT GENERATED ALWAYS AS (CASE WHEN active THEN 1 ELSE NULL END) PERSISTENT,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_portal_mail_contact (scope,email,active_slot),
    CONSTRAINT fk_portal_mail_contact_actor FOREIGN KEY (updated_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE portal_mail_request (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scope VARCHAR(20) NOT NULL CHECK (scope IN ('STATEMENTS','HEALTHCARE','CAS')),
    client_key CHAR(36) NOT NULL UNIQUE,
    payload_hash CHAR(64) NOT NULL,
    subject VARCHAR(200) NOT NULL,
    body_enc MEDIUMBLOB NOT NULL,
    recipients_enc MEDIUMBLOB NOT NULL,
    requested_by BIGINT NOT NULL,
    created_at DATETIME NOT NULL,
    CONSTRAINT fk_portal_mail_request_actor FOREIGN KEY (requested_by) REFERENCES admin_user(id),
    INDEX ix_portal_mail_scope (scope,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE mail_log
    ADD COLUMN portal_request_id BIGINT NULL,
    ADD COLUMN portal_contact_id BIGINT NULL,
    ADD CONSTRAINT fk_mail_portal_request FOREIGN KEY (portal_request_id) REFERENCES portal_mail_request(id),
    ADD INDEX ix_mail_portal_request (portal_request_id,id);

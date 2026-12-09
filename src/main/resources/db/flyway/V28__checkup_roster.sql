CREATE TABLE checkup_recipient (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    identity_hash CHAR(64) NOT NULL,
    encrypted_details BLOB NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_checkup_recipient_identity UNIQUE (identity_hash),
    CONSTRAINT fk_checkup_recipient_actor FOREIGN KEY (created_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

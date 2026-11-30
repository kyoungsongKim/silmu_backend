UPDATE page SET name_ko='사용자 리스크 평가', name_en='User Risk Assessment',
name_vi='Đánh giá rủi ro người dùng', name_th='การประเมินความเสี่ยงผู้ใช้' WHERE page_code='CB-SET-06';

CREATE TABLE risk_criteria (
    id BIGINT PRIMARY KEY CHECK (id = 1),
    missing_weight INT CHECK (missing_weight BETWEEN 0 AND 10000),
    payment_weight INT CHECK (payment_weight BETWEEN 0 AND 10000),
    evidence_weight INT CHECK (evidence_weight BETWEEN 0 AND 10000),
    personal_weight INT CHECK (personal_weight BETWEEN 0 AND 10000),
    a_max BIGINT CHECK (a_max >= 0),
    b_max BIGINT,
    c_max BIGINT,
    d_max BIGINT,
    e_max BIGINT,
    updated_by BIGINT,
    updated_at DATETIME,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_risk_criteria_admin FOREIGN KEY (updated_by) REFERENCES admin_user(id),
    CONSTRAINT ck_risk_thresholds CHECK (a_max < b_max AND b_max < c_max AND c_max < d_max AND d_max < e_max)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
-- No arbitrary production grading policy: the administrator must configure all fields.
INSERT INTO risk_criteria(id) VALUES (1);

CREATE TABLE risk_assessment (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    card_user_id BIGINT NOT NULL,
    evaluation_year INT NOT NULL CHECK (evaluation_year BETWEEN 1900 AND 9999),
    payment_count INT NOT NULL CHECK (payment_count BETWEEN 0 AND 1000000),
    evidence_count INT NOT NULL CHECK (evidence_count BETWEEN 0 AND 1000000),
    personal_count INT NOT NULL CHECK (personal_count BETWEEN 0 AND 1000000),
    note VARCHAR(1000),
    updated_by BIGINT NOT NULL,
    updated_at DATETIME NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_risk_user FOREIGN KEY (card_user_id) REFERENCES card_user(id),
    CONSTRAINT fk_risk_admin FOREIGN KEY (updated_by) REFERENCES admin_user(id),
    UNIQUE KEY uq_risk_user_year (card_user_id,evaluation_year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

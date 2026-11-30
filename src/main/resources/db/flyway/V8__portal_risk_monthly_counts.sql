CREATE TABLE risk_assessment_month (
    assessment_id BIGINT NOT NULL,
    month INT NOT NULL CHECK (month BETWEEN 1 AND 12),
    payment_count INT NOT NULL CHECK (payment_count BETWEEN 0 AND 1000000),
    evidence_count INT NOT NULL CHECK (evidence_count BETWEEN 0 AND 1000000),
    personal_count INT NOT NULL CHECK (personal_count BETWEEN 0 AND 1000000),
    PRIMARY KEY (assessment_id,month),
    CONSTRAINT fk_risk_month_assessment FOREIGN KEY (assessment_id) REFERENCES risk_assessment(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
-- Existing annual counts remain unchanged and are displayed as month unregistered.

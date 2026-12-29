-- Requested occurrence-based policy: A 0-1, B 2-3, C 4-5, D 6-7, E 8-9, F 10+.
UPDATE risk_criteria
SET missing_weight=1, payment_weight=1, evidence_weight=1, personal_weight=1,
    a_max=1, b_max=3, c_max=5, d_max=7, e_max=9,
    updated_by=NULL, updated_at=CURRENT_TIMESTAMP, version=version+1
WHERE id=1;

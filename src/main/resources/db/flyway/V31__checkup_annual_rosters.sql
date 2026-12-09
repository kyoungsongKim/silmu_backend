ALTER TABLE checkup_recipient ADD COLUMN checkup_year SMALLINT NULL;
UPDATE checkup_recipient SET checkup_year=YEAR(created_at);
ALTER TABLE checkup_recipient
    MODIFY checkup_year SMALLINT NOT NULL DEFAULT (YEAR(CURRENT_DATE)),
    ADD CONSTRAINT ck_checkup_recipient_year CHECK (checkup_year BETWEEN 1900 AND 9999),
    DROP INDEX uk_checkup_recipient_identity,
    ADD CONSTRAINT uk_checkup_recipient_year_identity UNIQUE (checkup_year,identity_hash);

-- Preserve selections already recorded in a year other than the original roster.
INSERT INTO checkup_recipient(identity_hash,encrypted_details,created_by,created_at,checkup_year)
SELECT r.identity_hash,r.encrypted_details,r.created_by,r.created_at,s.checkup_year
FROM checkup_recipient r JOIN checkup_selection s ON s.recipient_id=r.id
WHERE s.checkup_year<>r.checkup_year;

UPDATE checkup_selection s
JOIN checkup_recipient original ON original.id=s.recipient_id
JOIN checkup_recipient annual ON annual.identity_hash=original.identity_hash AND annual.checkup_year=s.checkup_year
SET s.recipient_id=annual.id
WHERE original.checkup_year<>s.checkup_year;

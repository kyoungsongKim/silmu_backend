-- Existing users have no reliable registration timestamp; preserve their evaluated grades.
ALTER TABLE card_user ADD created_at DATETIME NULL DEFAULT NULL;
ALTER TABLE card_user ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP;

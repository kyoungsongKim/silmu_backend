ALTER TABLE settlement ADD COLUMN late_at DATETIME NULL;
UPDATE settlement SET late_at=due_at WHERE is_late=TRUE;

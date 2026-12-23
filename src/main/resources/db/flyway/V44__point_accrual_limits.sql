INSERT INTO setting(`key`,`value`) VALUES
('points.accrual_limits','{"onePercent":30000,"twoPercent":60000,"version":0}');

ALTER TABLE point_accrual
    ADD COLUMN limit_amount BIGINT NULL CHECK (limit_amount IS NULL OR limit_amount >= 0);

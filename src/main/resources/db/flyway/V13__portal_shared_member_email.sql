ALTER TABLE card_user DROP INDEX email;
CREATE INDEX ix_card_user_email ON card_user(email);

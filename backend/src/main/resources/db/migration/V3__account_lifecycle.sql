-- V3: account lifecycle fields.
ALTER TABLE sys_user
    ADD COLUMN must_change_password TINYINT(1) NOT NULL DEFAULT 0 AFTER password_hash,
    ADD COLUMN password_updated_at DATETIME(3) NULL AFTER must_change_password;

ALTER TABLE sys_user
    ADD COLUMN initial_password_cipher VARCHAR(512) NULL AFTER password_updated_at;

-- Only the platform administrator may read this value through the platform API.
-- It is encrypted with AES-GCM by PasswordVault; password_hash remains the
-- authoritative credential used for login.

DROP TABLE IF EXISTS oauth2_registered_client;

ALTER TABLE app_users
    ALTER COLUMN password_hash DROP NOT NULL,
    ADD COLUMN email VARCHAR(255),
    ADD COLUMN google_sub VARCHAR(255);

ALTER TABLE app_users
    ADD CONSTRAINT uq_app_users_google_sub
        UNIQUE (google_sub),
    ADD CONSTRAINT chk_app_users_login_method
        CHECK (password_hash IS NOT NULL OR google_sub IS NOT NULL);

CREATE TABLE refresh_tokens
(
    id                   UUID PRIMARY KEY,
    user_id              UUID         NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    family_id            UUID         NOT NULL,
    token_hash           VARCHAR(64)  NOT NULL UNIQUE,
    expires_at           TIMESTAMPTZ  NOT NULL,
    revoked_at           TIMESTAMPTZ,
    replaced_by_token_id UUID REFERENCES refresh_tokens (id),
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT chk_refresh_token_hash_length
        CHECK (char_length(token_hash) = 64),

    CONSTRAINT chk_refresh_token_expiry_valid
        CHECK (expires_at > created_at)
);

CREATE INDEX idx_refresh_tokens_user_id
    ON refresh_tokens (user_id);

CREATE INDEX idx_refresh_tokens_family_id
    ON refresh_tokens (family_id);

CREATE INDEX idx_refresh_tokens_active_expiry
    ON refresh_tokens (expires_at)
    WHERE revoked_at IS NULL;

-- Telefam V2: Owner Profile, Media Sanitization Storage & Generalized Rate Limits with Strict RLS

ALTER TABLE users
    ALTER COLUMN display_name SET DEFAULT 'Telefam User';

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS username TEXT UNIQUE,
    ADD COLUMN IF NOT EXISTS bio TEXT NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS date_of_birth DATE,
    ADD COLUMN IF NOT EXISTS gender TEXT,
    ADD COLUMN IF NOT EXISTS country_iso TEXT,
    ADD COLUMN IF NOT EXISTS auth_provider TEXT NOT NULL DEFAULT 'PHONE',
    ADD COLUMN IF NOT EXISTS phone_verified BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS background_photos_json JSONB NOT NULL DEFAULT '[]'::jsonb;

CREATE TABLE IF NOT EXISTS media_assets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK (kind IN ('AVATAR', 'BACKGROUND')),
    slot_index INT NOT NULL DEFAULT 0 CHECK (slot_index >= 0 AND slot_index <= 4),
    storage_key TEXT NOT NULL UNIQUE,
    mime_type TEXT NOT NULL CHECK (mime_type = 'image/jpeg'),
    byte_size BIGINT NOT NULL CHECK (byte_size > 0),
    width INT NOT NULL CHECK (width > 0 AND width <= 4096),
    height INT NOT NULL CHECK (height > 0 AND height <= 4096),
    sha256_hex TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_media_assets_user ON media_assets(user_id, kind, slot_index);

CREATE TABLE IF NOT EXISTS api_rate_limits (
    id BIGSERIAL PRIMARY KEY,
    action_name TEXT NOT NULL,
    bucket_key_hash TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_api_rate_limits_lookup
    ON api_rate_limits(action_name, bucket_key_hash, expires_at);

ALTER TABLE media_assets ENABLE ROW LEVEL SECURITY;
ALTER TABLE media_assets FORCE ROW LEVEL SECURITY;

ALTER TABLE api_rate_limits ENABLE ROW LEVEL SECURITY;
ALTER TABLE api_rate_limits FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS media_assets_self_manage ON media_assets;
CREATE POLICY media_assets_self_manage ON media_assets
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS api_rate_limits_engine_only ON api_rate_limits;
CREATE POLICY api_rate_limits_engine_only ON api_rate_limits
    FOR ALL
    USING (current_setting('app.service_role', true) = 'telefam_auth_engine')
    WITH CHECK (current_setting('app.service_role', true) = 'telefam_auth_engine');

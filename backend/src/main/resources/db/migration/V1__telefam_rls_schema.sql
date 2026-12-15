-- Telefam PostgreSQL Zero-Trust Schema with Strict Row-Level Security (RLS)

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    firebase_uid TEXT UNIQUE,
    phone_e164 TEXT UNIQUE,
    google_sub TEXT UNIQUE,
    apple_sub TEXT UNIQUE,
    display_name TEXT NOT NULL DEFAULT 'Telefam Developer',
    avatar_url TEXT,
    is_verified BOOLEAN NOT NULL DEFAULT FALSE,
    risk_status TEXT NOT NULL DEFAULT 'TRUSTED' CHECK (risk_status IN ('TRUSTED', 'ELEVATED', 'RESTRICTED')),
    sync_version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT users_at_least_one_identity CHECK (
        firebase_uid IS NOT NULL OR phone_e164 IS NOT NULL OR google_sub IS NOT NULL OR apple_sub IS NOT NULL
    )
);

CREATE TABLE IF NOT EXISTS auth_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id_hash TEXT NOT NULL,
    device_key_thumbprint TEXT NOT NULL,
    device_public_key_b64 TEXT NOT NULL,
    platform TEXT NOT NULL CHECK (platform IN ('ANDROID', 'IOS', 'IPADOS', 'WATCHOS', 'DESKTOP')),
    risk_level TEXT NOT NULL CHECK (risk_level IN ('TRUSTED', 'WARNED', 'BLOCKED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_auth_sessions_user ON auth_sessions(user_id);

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES auth_sessions(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_family_id UUID NOT NULL,
    token_hash TEXT NOT NULL UNIQUE,
    used_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_family ON refresh_tokens(token_family_id);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user ON refresh_tokens(user_id);

CREATE TABLE IF NOT EXISTS otp_rate_limits (
    id BIGSERIAL PRIMARY KEY,
    bucket_type TEXT NOT NULL CHECK (bucket_type IN ('DEVICE', 'IP', 'PHONE')),
    bucket_key_hash TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_otp_rate_limits_lookup
    ON otp_rate_limits(bucket_type, bucket_key_hash, expires_at);

CREATE TABLE IF NOT EXISTS device_attestations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id_hash TEXT NOT NULL,
    platform TEXT NOT NULL,
    provider TEXT NOT NULL CHECK (provider IN ('PLAY_INTEGRITY', 'APPLE_APP_ATTEST', 'DESKTOP_ATTEST')),
    verdict TEXT NOT NULL CHECK (verdict IN ('TRUSTED', 'WARNED', 'BLOCKED')),
    summary_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    verified_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS audit_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id UUID,
    session_id UUID,
    event_type TEXT NOT NULL,
    ip_hash TEXT,
    device_id_hash TEXT,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_audit_logs_user_time ON audit_logs(user_id, created_at DESC);

-- Enable and force Row-Level Security on ALL tables
ALTER TABLE users ENABLE ROW LEVEL SECURITY;
ALTER TABLE users FORCE ROW LEVEL SECURITY;

ALTER TABLE auth_sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE auth_sessions FORCE ROW LEVEL SECURITY;

ALTER TABLE refresh_tokens ENABLE ROW LEVEL SECURITY;
ALTER TABLE refresh_tokens FORCE ROW LEVEL SECURITY;

ALTER TABLE otp_rate_limits ENABLE ROW LEVEL SECURITY;
ALTER TABLE otp_rate_limits FORCE ROW LEVEL SECURITY;

ALTER TABLE device_attestations ENABLE ROW LEVEL SECURITY;
ALTER TABLE device_attestations FORCE ROW LEVEL SECURITY;

ALTER TABLE audit_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_logs FORCE ROW LEVEL SECURITY;

-- Strict tenant isolation policies
DROP POLICY IF EXISTS users_self_select ON users;
CREATE POLICY users_self_select ON users
    FOR SELECT
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS users_self_update ON users;
CREATE POLICY users_self_update ON users
    FOR UPDATE
    USING (id = NULLIF(current_setting('app.current_user_id', true), '')::uuid)
    WITH CHECK (id = NULLIF(current_setting('app.current_user_id', true), '')::uuid);

DROP POLICY IF EXISTS users_auth_insert ON users;
CREATE POLICY users_auth_insert ON users
    FOR INSERT
    WITH CHECK (current_setting('app.service_role', true) = 'telefam_auth_engine');

DROP POLICY IF EXISTS sessions_isolation ON auth_sessions;
CREATE POLICY sessions_isolation ON auth_sessions
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS refresh_tokens_isolation ON refresh_tokens;
CREATE POLICY refresh_tokens_isolation ON refresh_tokens
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS otp_rate_limits_engine_only ON otp_rate_limits;
CREATE POLICY otp_rate_limits_engine_only ON otp_rate_limits
    FOR ALL
    USING (current_setting('app.service_role', true) = 'telefam_auth_engine')
    WITH CHECK (current_setting('app.service_role', true) = 'telefam_auth_engine');

DROP POLICY IF EXISTS device_attestations_engine_only ON device_attestations;
CREATE POLICY device_attestations_engine_only ON device_attestations
    FOR ALL
    USING (current_setting('app.service_role', true) = 'telefam_auth_engine')
    WITH CHECK (current_setting('app.service_role', true) = 'telefam_auth_engine');

DROP POLICY IF EXISTS audit_logs_read_own_insert_engine ON audit_logs;
CREATE POLICY audit_logs_read_own_insert_engine ON audit_logs
    FOR SELECT
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS audit_logs_insert_engine ON audit_logs;
CREATE POLICY audit_logs_insert_engine ON audit_logs
    FOR INSERT
    WITH CHECK (current_setting('app.service_role', true) = 'telefam_auth_engine');

-- Telefam V3: Contacts Graph, Follow Idempotency, Strong Indexes & Strict RLS

CREATE TABLE IF NOT EXISTS user_follows (
    follower_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    followee_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (follower_id, followee_id),
    CONSTRAINT user_follows_no_self CHECK (follower_id <> followee_id)
);

CREATE INDEX IF NOT EXISTS idx_user_follows_follower
    ON user_follows(follower_id, followee_id);

CREATE INDEX IF NOT EXISTS idx_user_follows_followee
    ON user_follows(followee_id, follower_id);

CREATE INDEX IF NOT EXISTS idx_users_country_updated
    ON users(country_iso, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_users_username_lower
    ON users(lower(username));

CREATE INDEX IF NOT EXISTS idx_users_display_name_lower
    ON users(lower(display_name));

CREATE TABLE IF NOT EXISTS follow_idempotency (
    idempotency_key TEXT NOT NULL,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    follow_action BOOLEAN NOT NULL,
    result_i_follow BOOLEAN NOT NULL,
    result_follows_me BOOLEAN NOT NULL,
    result_is_friend BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (idempotency_key, user_id)
);

CREATE INDEX IF NOT EXISTS idx_follow_idempotency_expires
    ON follow_idempotency(expires_at);

ALTER TABLE user_follows ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_follows FORCE ROW LEVEL SECURITY;

ALTER TABLE follow_idempotency ENABLE ROW LEVEL SECURITY;
ALTER TABLE follow_idempotency FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS user_follows_select_involved ON user_follows;
CREATE POLICY user_follows_select_involved ON user_follows
    FOR SELECT
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR follower_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
        OR followee_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS user_follows_insert_own ON user_follows;
CREATE POLICY user_follows_insert_own ON user_follows
    FOR INSERT
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR follower_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS user_follows_delete_own ON user_follows;
CREATE POLICY user_follows_delete_own ON user_follows
    FOR DELETE
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR follower_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS follow_idempotency_own ON follow_idempotency;
CREATE POLICY follow_idempotency_own ON follow_idempotency
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

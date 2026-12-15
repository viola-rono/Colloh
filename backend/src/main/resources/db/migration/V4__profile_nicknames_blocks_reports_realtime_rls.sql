-- Telefam V4: Private Nicknames, Bidirectional User Blocks, Multi-Step User Reports & Strict RLS

CREATE TABLE IF NOT EXISTS user_nicknames (
    viewer_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    nickname TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (viewer_id, target_user_id),
    CONSTRAINT user_nicknames_no_self CHECK (viewer_id <> target_user_id)
);

CREATE INDEX IF NOT EXISTS idx_user_nicknames_viewer_target
    ON user_nicknames(viewer_id, target_user_id);

CREATE TABLE IF NOT EXISTS user_blocks (
    blocker_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    blocked_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (blocker_id, blocked_id),
    CONSTRAINT user_blocks_no_self CHECK (blocker_id <> blocked_id)
);

CREATE INDEX IF NOT EXISTS idx_user_blocks_blocker
    ON user_blocks(blocker_id, blocked_id);

CREATE INDEX IF NOT EXISTS idx_user_blocks_blocked
    ON user_blocks(blocked_id, blocker_id);

CREATE TABLE IF NOT EXISTS user_reports (
    id UUID PRIMARY KEY,
    reporter_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reason TEXT NOT NULL,
    details TEXT NOT NULL DEFAULT '',
    idempotency_key TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT user_reports_no_self CHECK (reporter_id <> target_user_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_user_reports_idempotency
    ON user_reports(reporter_id, idempotency_key);

CREATE INDEX IF NOT EXISTS idx_user_reports_target_created
    ON user_reports(target_user_id, created_at DESC);

ALTER TABLE user_nicknames ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_nicknames FORCE ROW LEVEL SECURITY;

ALTER TABLE user_blocks ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_blocks FORCE ROW LEVEL SECURITY;

ALTER TABLE user_reports ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_reports FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS user_nicknames_viewer_only ON user_nicknames;
CREATE POLICY user_nicknames_viewer_only ON user_nicknames
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR viewer_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR viewer_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS user_blocks_select_involved ON user_blocks;
CREATE POLICY user_blocks_select_involved ON user_blocks
    FOR SELECT
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR blocker_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
        OR blocked_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS user_blocks_insert_own ON user_blocks;
CREATE POLICY user_blocks_insert_own ON user_blocks
    FOR INSERT
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR blocker_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS user_blocks_delete_own ON user_blocks;
CREATE POLICY user_blocks_delete_own ON user_blocks
    FOR DELETE
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR blocker_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS user_reports_reporter_only ON user_reports;
CREATE POLICY user_reports_reporter_only ON user_reports
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR reporter_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR reporter_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

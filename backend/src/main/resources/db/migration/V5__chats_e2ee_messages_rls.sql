-- Telefam V5: Signal Protocol PreKey Bundles, Encrypted PIN Backups, E2EE Direct Conversations,
-- Disappearing Messages, View-Once Voice Blobs & Strict PostgreSQL Row-Level Security (RLS)

CREATE TABLE IF NOT EXISTS e2ee_device_bundles (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id TEXT NOT NULL,
    registration_id INTEGER NOT NULL,
    identity_key_b64 TEXT NOT NULL,
    signed_prekey_id INTEGER NOT NULL,
    signed_prekey_b64 TEXT NOT NULL,
    signed_prekey_sig_b64 TEXT NOT NULL,
    kyber_prekey_id INTEGER NOT NULL DEFAULT 0,
    kyber_prekey_b64 TEXT,
    kyber_prekey_sig_b64 TEXT,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_e2ee_device_bundles_user
    ON e2ee_device_bundles(user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS e2ee_one_time_prekeys (
    id BIGSERIAL PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id TEXT NOT NULL,
    key_id INTEGER NOT NULL,
    public_key_b64 TEXT NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, device_id, key_id)
);

CREATE INDEX IF NOT EXISTS idx_e2ee_opk_available
    ON e2ee_one_time_prekeys(user_id, device_id, id)
    WHERE consumed_at IS NULL;

CREATE TABLE IF NOT EXISTS e2ee_key_backups (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    encrypted_blob_b64 TEXT NOT NULL,
    salt_b64 TEXT NOT NULL,
    kdf_iterations INTEGER NOT NULL,
    backup_version INTEGER NOT NULL DEFAULT 1,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS conversations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kind TEXT NOT NULL DEFAULT 'DIRECT' CHECK (kind IN ('DIRECT')),
    direct_pair_key TEXT NOT NULL UNIQUE,
    last_message_seq BIGINT NOT NULL DEFAULT 0,
    last_message_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    disappearing_ttl_sec BIGINT NOT NULL DEFAULT 0 CHECK (disappearing_ttl_sec IN (0, 86400, 604800, 2592000)),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_conversations_last_msg
    ON conversations(last_message_at DESC);

CREATE TABLE IF NOT EXISTS conversation_participants (
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    is_muted BOOLEAN NOT NULL DEFAULT FALSE,
    last_read_seq BIGINT NOT NULL DEFAULT 0,
    unread_count INTEGER NOT NULL DEFAULT 0,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (conversation_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_conversation_participants_user
    ON conversation_participants(user_id, conversation_id);

CREATE TABLE IF NOT EXISTS encrypted_messages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    sender_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    sender_device_id TEXT NOT NULL,
    recipient_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_msg_id TEXT NOT NULL,
    seq BIGINT NOT NULL,
    envelope_type TEXT NOT NULL CHECK (envelope_type IN ('TEXT', 'STICKER', 'GIF', 'CLIP', 'VOICE')),
    ciphertext_b64 TEXT NOT NULL,
    signal_message_type INTEGER NOT NULL DEFAULT 3,
    media_url TEXT,
    media_mime TEXT,
    sticker_id TEXT,
    sticker_title TEXT,
    duration_ms INTEGER NOT NULL DEFAULT 0,
    waveform_csv TEXT,
    view_once BOOLEAN NOT NULL DEFAULT FALSE,
    view_once_consumed_at TIMESTAMPTZ,
    is_delivered BOOLEAN NOT NULL DEFAULT TRUE,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_encrypted_messages_idempotency
    ON encrypted_messages(sender_id, client_msg_id);

CREATE INDEX IF NOT EXISTS idx_encrypted_messages_conv_seq
    ON encrypted_messages(conversation_id, seq DESC);

CREATE INDEX IF NOT EXISTS idx_encrypted_messages_expires
    ON encrypted_messages(expires_at)
    WHERE expires_at IS NOT NULL;

CREATE TABLE IF NOT EXISTS encrypted_voice_blobs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    uploader_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    storage_key TEXT NOT NULL,
    mime_type TEXT NOT NULL,
    byte_size BIGINT NOT NULL,
    view_once BOOLEAN NOT NULL DEFAULT FALSE,
    consumed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_encrypted_voice_blobs_conv
    ON encrypted_voice_blobs(conversation_id, created_at DESC);

-- Enable and force Row-Level Security on ALL V5 tables
ALTER TABLE e2ee_device_bundles ENABLE ROW LEVEL SECURITY;
ALTER TABLE e2ee_device_bundles FORCE ROW LEVEL SECURITY;

ALTER TABLE e2ee_one_time_prekeys ENABLE ROW LEVEL SECURITY;
ALTER TABLE e2ee_one_time_prekeys FORCE ROW LEVEL SECURITY;

ALTER TABLE e2ee_key_backups ENABLE ROW LEVEL SECURITY;
ALTER TABLE e2ee_key_backups FORCE ROW LEVEL SECURITY;

ALTER TABLE conversations ENABLE ROW LEVEL SECURITY;
ALTER TABLE conversations FORCE ROW LEVEL SECURITY;

ALTER TABLE conversation_participants ENABLE ROW LEVEL SECURITY;
ALTER TABLE conversation_participants FORCE ROW LEVEL SECURITY;

ALTER TABLE encrypted_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE encrypted_messages FORCE ROW LEVEL SECURITY;

ALTER TABLE encrypted_voice_blobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE encrypted_voice_blobs FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS e2ee_bundles_select ON e2ee_device_bundles;
CREATE POLICY e2ee_bundles_select ON e2ee_device_bundles
    FOR SELECT
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR NULLIF(current_setting('app.current_user_id', true), '')::uuid IS NOT NULL
    );

DROP POLICY IF EXISTS e2ee_bundles_owner_write ON e2ee_device_bundles;
CREATE POLICY e2ee_bundles_owner_write ON e2ee_device_bundles
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS e2ee_opk_policy ON e2ee_one_time_prekeys;
CREATE POLICY e2ee_opk_policy ON e2ee_one_time_prekeys
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS e2ee_backups_owner_only ON e2ee_key_backups;
CREATE POLICY e2ee_backups_owner_only ON e2ee_key_backups
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS conversations_participant_only ON conversations;
CREATE POLICY conversations_participant_only ON conversations
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR EXISTS (
            SELECT 1 FROM conversation_participants cp
            WHERE cp.conversation_id = id
              AND cp.user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
        )
    )
    WITH CHECK (current_setting('app.service_role', true) = 'telefam_auth_engine');

DROP POLICY IF EXISTS participants_member_only ON conversation_participants;
CREATE POLICY participants_member_only ON conversation_participants
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR EXISTS (
            SELECT 1 FROM conversation_participants cp2
            WHERE cp2.conversation_id = conversation_id
              AND cp2.user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
        )
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS encrypted_messages_participant_only ON encrypted_messages;
CREATE POLICY encrypted_messages_participant_only ON encrypted_messages
    FOR SELECT
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR sender_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
        OR recipient_user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS encrypted_messages_insert_sender_only ON encrypted_messages;
CREATE POLICY encrypted_messages_insert_sender_only ON encrypted_messages
    FOR INSERT
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR (
            sender_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
            AND EXISTS (
                SELECT 1 FROM conversation_participants cp
                WHERE cp.conversation_id = conversation_id
                  AND cp.user_id = sender_id
            )
            AND NOT EXISTS (
                SELECT 1 FROM user_blocks b
                WHERE (b.blocker_id = sender_id AND b.blocked_id = recipient_user_id)
                   OR (b.blocker_id = recipient_user_id AND b.blocked_id = sender_id)
            )
        )
    );

DROP POLICY IF EXISTS encrypted_voice_blobs_participant_only ON encrypted_voice_blobs;
CREATE POLICY encrypted_voice_blobs_participant_only ON encrypted_voice_blobs
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR EXISTS (
            SELECT 1 FROM conversation_participants cp
            WHERE cp.conversation_id = conversation_id
              AND cp.user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
        )
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR uploader_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

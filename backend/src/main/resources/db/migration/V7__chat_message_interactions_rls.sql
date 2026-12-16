-- Telefam V7: E2EE Chat Message Interactions (Reactions, Replies, Forwarding, Pinning, Editing, Per-User Delete, Unsend)
-- Strict PostgreSQL Row-Level Security (RLS) enforced on all new tables and update/delete policies.

ALTER TABLE encrypted_messages
    ADD COLUMN IF NOT EXISTS reply_to_message_id UUID REFERENCES encrypted_messages(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS forwarded_from_name TEXT,
    ADD COLUMN IF NOT EXISTS edited_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_encrypted_messages_reply_to
    ON encrypted_messages(conversation_id, reply_to_message_id)
    WHERE reply_to_message_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS message_reactions (
    message_id UUID NOT NULL REFERENCES encrypted_messages(id) ON DELETE CASCADE,
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    emoji TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (message_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_message_reactions_conv_msg
    ON message_reactions(conversation_id, message_id);

CREATE TABLE IF NOT EXISTS pinned_messages (
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    message_id UUID NOT NULL REFERENCES encrypted_messages(id) ON DELETE CASCADE,
    pinned_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    pinned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (conversation_id, message_id)
);

CREATE INDEX IF NOT EXISTS idx_pinned_messages_conv_order
    ON pinned_messages(conversation_id, pinned_at ASC);

CREATE TABLE IF NOT EXISTS message_deletions (
    message_id UUID NOT NULL REFERENCES encrypted_messages(id) ON DELETE CASCADE,
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    deleted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (message_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_message_deletions_user_conv
    ON message_deletions(user_id, conversation_id, message_id);

-- Update/Delete RLS policies on encrypted_messages for sender-only edit & zero-trace unsend
DROP POLICY IF EXISTS encrypted_messages_update_sender_only ON encrypted_messages;
CREATE POLICY encrypted_messages_update_sender_only ON encrypted_messages
    FOR UPDATE
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR sender_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR sender_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

DROP POLICY IF EXISTS encrypted_messages_delete_sender_only ON encrypted_messages;
CREATE POLICY encrypted_messages_delete_sender_only ON encrypted_messages
    FOR DELETE
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR sender_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

-- Enable & Force RLS on new interaction tables
ALTER TABLE message_reactions ENABLE ROW LEVEL SECURITY;
ALTER TABLE message_reactions FORCE ROW LEVEL SECURITY;

ALTER TABLE pinned_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE pinned_messages FORCE ROW LEVEL SECURITY;

ALTER TABLE message_deletions ENABLE ROW LEVEL SECURITY;
ALTER TABLE message_deletions FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS message_reactions_select_participant ON message_reactions;
CREATE POLICY message_reactions_select_participant ON message_reactions
    FOR SELECT
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR EXISTS (
            SELECT 1 FROM conversation_participants cp
            WHERE cp.conversation_id = conversation_id
              AND cp.user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
        )
    );

DROP POLICY IF EXISTS message_reactions_write_owner ON message_reactions;
CREATE POLICY message_reactions_write_owner ON message_reactions
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR (
            user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
            AND EXISTS (
                SELECT 1 FROM conversation_participants cp
                WHERE cp.conversation_id = conversation_id
                  AND cp.user_id = user_id
            )
        )
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR (
            user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
            AND EXISTS (
                SELECT 1 FROM conversation_participants cp
                WHERE cp.conversation_id = conversation_id
                  AND cp.user_id = user_id
            )
        )
    );

DROP POLICY IF EXISTS pinned_messages_participant_only ON pinned_messages;
CREATE POLICY pinned_messages_participant_only ON pinned_messages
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
        OR (
            pinned_by = NULLIF(current_setting('app.current_user_id', true), '')::uuid
            AND EXISTS (
                SELECT 1 FROM conversation_participants cp
                WHERE cp.conversation_id = conversation_id
                  AND cp.user_id = pinned_by
            )
        )
    );

DROP POLICY IF EXISTS message_deletions_owner_only ON message_deletions;
CREATE POLICY message_deletions_owner_only ON message_deletions
    FOR ALL
    USING (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    )
    WITH CHECK (
        current_setting('app.service_role', true) = 'telefam_auth_engine'
        OR user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid
    );

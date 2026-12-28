package com.archieapps.chatapp.core.database

const val SCHEMA_VERSION = 1

val schema: List<String> = listOf(
    """
    CREATE TABLE sessions (
        auth_user_id TEXT PRIMARY KEY NOT NULL,
        member_id TEXT NOT NULL,
        tenant_id TEXT NOT NULL,
        name TEXT NOT NULL,
        role TEXT NOT NULL,
        device_approved INTEGER,
        photo_url TEXT,
        photo_path TEXT,
        updated_at INTEGER NOT NULL
    )
    """,
    """
    CREATE TABLE chats (
        id TEXT PRIMARY KEY NOT NULL,
        tenant_id TEXT NOT NULL,
        participants TEXT NOT NULL,
        is_group INTEGER NOT NULL,
        name TEXT NOT NULL,
        photo_url TEXT,
        photo_path TEXT,
        unread_count INTEGER NOT NULL DEFAULT 0,
        read_up_to TEXT NOT NULL DEFAULT '{}',
        last_message_text TEXT,
        last_message_type TEXT,
        last_message_at INTEGER,
        last_message_ciphertext TEXT,
        last_message_iv TEXT,
        updated_at INTEGER
    )
    """,
    "CREATE INDEX chats_tenant ON chats (tenant_id)",
    """
    CREATE TABLE messages (
        id TEXT PRIMARY KEY NOT NULL,
        chat_id TEXT NOT NULL,
        sender_id TEXT NOT NULL,
        type TEXT NOT NULL,
        status TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        body TEXT,
        search_text TEXT,
        original_body TEXT,
        ciphertext TEXT,
        iv TEXT,
        enc_version INTEGER,
        audio_url TEXT,
        audio_path TEXT,
        audio_duration REAL,
        image_url TEXT,
        image_path TEXT,
        image_source TEXT,
        image_width INTEGER,
        image_height INTEGER,
        image_size INTEGER,
        reply_id TEXT,
        reply_sender_id TEXT,
        reply_sender_name TEXT,
        reply_type TEXT,
        reply_preview TEXT,
        is_edited INTEGER NOT NULL DEFAULT 0,
        edited_at INTEGER,
        is_deleted INTEGER NOT NULL DEFAULT 0,
        deleted_at INTEGER,
        pending_op TEXT,
        op_attempts INTEGER NOT NULL DEFAULT 0,
        updated_at INTEGER
    )
    """,
    "CREATE INDEX messages_timeline ON messages (chat_id, created_at, id)",
    "CREATE INDEX messages_images ON messages (chat_id, created_at) WHERE type = 'image' AND is_deleted = 0",
    "CREATE INDEX messages_unsent ON messages (type, created_at) WHERE status <> 'sent'",
    "CREATE INDEX messages_pending_op ON messages (updated_at) WHERE pending_op IS NOT NULL",
    "CREATE INDEX messages_replies ON messages (reply_id) WHERE reply_id IS NOT NULL",
    """
    CREATE INDEX messages_undecrypted ON messages (chat_id)
    WHERE type = 'text' AND body IS NULL AND ciphertext IS NOT NULL AND iv IS NOT NULL AND is_deleted = 0
    """,
    """
    CREATE TABLE message_reactions (
        message_id TEXT NOT NULL,
        user_id TEXT NOT NULL,
        chat_id TEXT NOT NULL,
        emoji TEXT NOT NULL,
        status TEXT NOT NULL,
        PRIMARY KEY (message_id, user_id)
    ) WITHOUT ROWID
    """,
    "CREATE INDEX message_reactions_chat ON message_reactions (chat_id)",
    "CREATE INDEX message_reactions_pending ON message_reactions (status) WHERE status <> 'sent'",
    """
    CREATE TABLE chat_sync (
        chat_id TEXT PRIMARY KEY NOT NULL,
        cleared_at INTEGER,
        history_synced_at INTEGER,
        newest_message_at INTEGER,
        changed_at TEXT,
        changed_message_id TEXT,
        pending_read_at INTEGER
    )
    """,
    """
    CREATE TABLE sync_state (
        name TEXT PRIMARY KEY NOT NULL,
        value TEXT NOT NULL
    )
    """,
    """
    CREATE TABLE members (
        id TEXT PRIMARY KEY NOT NULL,
        tenant_id TEXT NOT NULL,
        name TEXT NOT NULL,
        role TEXT NOT NULL,
        login_code TEXT,
        photo_url TEXT,
        photo_path TEXT
    )
    """,
    """
    CREATE TABLE pending_devices (
        id TEXT PRIMARY KEY NOT NULL,
        tenant_id TEXT NOT NULL,
        member_id TEXT NOT NULL,
        owner_name TEXT NOT NULL,
        created_at INTEGER NOT NULL
    )
    """,
    """
    CREATE TABLE key_share_recipients (
        chat_id TEXT PRIMARY KEY NOT NULL,
        key_fingerprint TEXT NOT NULL,
        device_ids TEXT NOT NULL
    )
    """,
).map(String::trimIndent)

val userTables: List<String> = listOf(
    "sessions",
    "chats",
    "messages",
    "message_reactions",
    "chat_sync",
    "sync_state",
    "members",
    "pending_devices",
    "key_share_recipients",
)

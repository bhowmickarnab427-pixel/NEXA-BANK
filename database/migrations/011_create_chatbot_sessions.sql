-- =====================================================
-- NEXA BANK
-- Migration 011: Create Chatbot Sessions
-- =====================================================

USE nexa_bank;

CREATE TABLE chatbot_sessions (

    id BIGINT NOT NULL AUTO_INCREMENT,

    session_uuid CHAR(36) NOT NULL,

    user_id BIGINT NOT NULL,

    current_node_id BIGINT NOT NULL,

    support_ticket_id BIGINT DEFAULT NULL,

    status VARCHAR(30) NOT NULL
        DEFAULT 'ACTIVE',

    category VARCHAR(30) NOT NULL
        DEFAULT 'GENERAL',

    started_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    last_activity_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    ended_at DATETIME(6) DEFAULT NULL,

    session_version BIGINT NOT NULL DEFAULT 0,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    active_user_key BIGINT
        GENERATED ALWAYS AS (
            CASE
                WHEN status = 'ACTIVE'
                THEN user_id
                ELSE NULL
            END
        ) STORED,

    PRIMARY KEY (id),

    CONSTRAINT uk_chatbot_session_uuid
        UNIQUE (session_uuid),

    CONSTRAINT uk_chatbot_active_user
        UNIQUE (active_user_key),

    CONSTRAINT uk_chatbot_session_ticket
        UNIQUE (support_ticket_id),

    CONSTRAINT fk_chatbot_session_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_session_node
        FOREIGN KEY (current_node_id)
        REFERENCES chatbot_nodes(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_session_ticket
        FOREIGN KEY (support_ticket_id)
        REFERENCES support_tickets(id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_chatbot_session_uuid
        CHECK (
            CHAR_LENGTH(TRIM(session_uuid)) = 36
        ),

    CONSTRAINT chk_chatbot_session_status
        CHECK (
            status IN (
                'ACTIVE',
                'RESOLVED',
                'ESCALATED',
                'CANCELLED',
                'EXPIRED'
            )
        ),

    CONSTRAINT chk_chatbot_session_category
        CHECK (
            category IN (
                'GENERAL',
                'ACCOUNT',
                'MONEY_TRANSFER',
                'DEPOSIT',
                'WITHDRAWAL',
                'TRANSACTION',
                'LOGIN',
                'OTP',
                'PROFILE',
                'SECURITY',
                'FRAUD',
                'ACCOUNT_BLOCKED',
                'TECHNICAL',
                'OTHER'
            )
        ),

    CONSTRAINT chk_chatbot_session_end
        CHECK (
            (
                status = 'ACTIVE'
                AND ended_at IS NULL
            )
            OR
            (
                status <> 'ACTIVE'
                AND ended_at IS NOT NULL
            )
        ),

    CONSTRAINT chk_chatbot_session_ticket
        CHECK (
            (
                status = 'ESCALATED'
                AND support_ticket_id IS NOT NULL
            )
            OR
            (
                status <> 'ESCALATED'
                AND support_ticket_id IS NULL
            )
        ),

    CONSTRAINT chk_chatbot_session_activity
        CHECK (
            last_activity_at >= started_at
        ),

    CONSTRAINT chk_chatbot_session_end_time
        CHECK (
            ended_at IS NULL
            OR ended_at >= last_activity_at
        ),

    CONSTRAINT chk_chatbot_session_version
        CHECK (
            session_version >= 0
        ),

    INDEX idx_chatbot_session_user_date (
        user_id,
        created_at
    ),

    INDEX idx_chatbot_session_user_status (
        user_id,
        status
    ),

    INDEX idx_chatbot_session_activity (
        status,
        last_activity_at
    ),

    INDEX idx_chatbot_session_node (
        current_node_id
    ),

    INDEX idx_chatbot_session_category (
        category,
        status
    )

) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

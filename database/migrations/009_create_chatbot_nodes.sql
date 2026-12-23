-- =====================================================
-- NEXA BANK
-- Migration 009: Create Chatbot Nodes
-- =====================================================

USE nexa_bank;

CREATE TABLE chatbot_nodes (

    id BIGINT NOT NULL AUTO_INCREMENT,

    node_code VARCHAR(80) NOT NULL,

    node_type VARCHAR(30) NOT NULL,

    category VARCHAR(30) NOT NULL DEFAULT 'GENERAL',

    title VARCHAR(150) NOT NULL,

    message_text VARCHAR(4000) NOT NULL,

    is_root BOOLEAN NOT NULL DEFAULT FALSE,

    is_active BOOLEAN NOT NULL DEFAULT TRUE,

    created_by BIGINT DEFAULT NULL,

    updated_by BIGINT DEFAULT NULL,

    node_version BIGINT NOT NULL DEFAULT 0,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    active_root_key TINYINT
        GENERATED ALWAYS AS (
            CASE
                WHEN is_root = TRUE
                 AND is_active = TRUE
                THEN 1
                ELSE NULL
            END
        ) STORED,

    PRIMARY KEY (id),

    CONSTRAINT uk_chatbot_node_code
        UNIQUE (node_code),

    CONSTRAINT uk_chatbot_active_root
        UNIQUE (active_root_key),

    CONSTRAINT fk_chatbot_node_created_by
        FOREIGN KEY (created_by)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_node_updated_by
        FOREIGN KEY (updated_by)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_chatbot_node_type
        CHECK (
            node_type IN (
                'WELCOME',
                'QUESTION',
                'SOLUTION',
                'CONFIRMATION',
                'ESCALATION',
                'END'
            )
        ),

    CONSTRAINT chk_chatbot_node_category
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

    CONSTRAINT chk_chatbot_node_code
        CHECK (
            CHAR_LENGTH(TRIM(node_code))
                BETWEEN 3 AND 80
        ),

    CONSTRAINT chk_chatbot_node_title
        CHECK (
            CHAR_LENGTH(TRIM(title))
                BETWEEN 1 AND 150
        ),

    CONSTRAINT chk_chatbot_node_message
        CHECK (
            CHAR_LENGTH(TRIM(message_text))
                BETWEEN 1 AND 4000
        ),

    CONSTRAINT chk_chatbot_node_root
        CHECK (
            is_root = FALSE
            OR node_type = 'WELCOME'
        ),

    CONSTRAINT chk_chatbot_node_flags
        CHECK (
            is_root IN (0, 1)
            AND is_active IN (0, 1)
        ),

    CONSTRAINT chk_chatbot_node_version
        CHECK (node_version >= 0),

    INDEX idx_chatbot_node_category (
        category,
        is_active
    ),

    INDEX idx_chatbot_node_type (
        node_type,
        is_active
    ),

    INDEX idx_chatbot_node_root (
        is_root,
        is_active
    )

) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

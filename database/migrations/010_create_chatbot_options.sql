-- =====================================================
-- NEXA BANK
-- Migration 010: Create Chatbot Options
-- =====================================================

USE nexa_bank;

CREATE TABLE chatbot_options (

    id BIGINT NOT NULL AUTO_INCREMENT,

    node_id BIGINT NOT NULL,

    next_node_id BIGINT DEFAULT NULL,

    option_code VARCHAR(80) NOT NULL,

    option_text VARCHAR(250) NOT NULL,

    action_type VARCHAR(30) NOT NULL
        DEFAULT 'NAVIGATE',

    display_order INT NOT NULL DEFAULT 0,

    is_active BOOLEAN NOT NULL DEFAULT TRUE,

    created_by BIGINT DEFAULT NULL,

    updated_by BIGINT DEFAULT NULL,

    option_version BIGINT NOT NULL DEFAULT 0,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),

    CONSTRAINT uk_chatbot_option_code
        UNIQUE (node_id, option_code),

    CONSTRAINT fk_chatbot_option_node
        FOREIGN KEY (node_id)
        REFERENCES chatbot_nodes(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_option_next_node
        FOREIGN KEY (next_node_id)
        REFERENCES chatbot_nodes(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_option_created_by
        FOREIGN KEY (created_by)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_option_updated_by
        FOREIGN KEY (updated_by)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_chatbot_option_action
        CHECK (
            action_type IN (
                'NAVIGATE',
                'RESTART',
                'MARK_SOLVED',
                'REQUEST_SUPPORT',
                'CONFIRM_TICKET',
                'CANCEL',
                'END'
            )
        ),

    CONSTRAINT chk_chatbot_option_code
        CHECK (
            CHAR_LENGTH(TRIM(option_code))
                BETWEEN 3 AND 80
        ),

    CONSTRAINT chk_chatbot_option_text
        CHECK (
            CHAR_LENGTH(TRIM(option_text))
                BETWEEN 1 AND 250
        ),

    CONSTRAINT chk_chatbot_option_order
        CHECK (
            display_order BETWEEN 0 AND 1000
        ),

    CONSTRAINT chk_chatbot_option_active
        CHECK (
            is_active IN (0, 1)
        ),

    CONSTRAINT chk_chatbot_option_version
        CHECK (
            option_version >= 0
        ),

    CONSTRAINT chk_chatbot_option_target
        CHECK (
            (
                action_type IN (
                    'NAVIGATE',
                    'REQUEST_SUPPORT'
                )
                AND next_node_id IS NOT NULL
            )
            OR
            (
                action_type IN (
                    'RESTART',
                    'MARK_SOLVED',
                    'CONFIRM_TICKET',
                    'CANCEL',
                    'END'
                )
                AND next_node_id IS NULL
            )
        ),

    CONSTRAINT chk_chatbot_option_self_reference
        CHECK (
            next_node_id IS NULL
            OR next_node_id <> node_id
        ),

    INDEX idx_chatbot_option_display (
        node_id,
        is_active,
        display_order,
        id
    ),

    INDEX idx_chatbot_option_next_node (
        next_node_id
    ),

    INDEX idx_chatbot_option_action (
        action_type,
        is_active
    )

) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

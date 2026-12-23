USE nexa_bank;

-- ============================================
-- NEXA BANK
-- Migration 012: Create Chatbot Messages
-- ============================================

CREATE TABLE chatbot_messages (

    id BIGINT NOT NULL AUTO_INCREMENT,

    message_uuid CHAR(36) NOT NULL,

    session_id BIGINT NOT NULL,

    node_id BIGINT DEFAULT NULL,

    selected_option_id BIGINT DEFAULT NULL,

    sender_type VARCHAR(20) NOT NULL,

    message_type VARCHAR(30) NOT NULL DEFAULT 'TEXT',

    message_text VARCHAR(4000) NOT NULL,

    sequence_number BIGINT NOT NULL,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    -- Primary Key

    PRIMARY KEY (id),

    -- Unique Constraints

    CONSTRAINT uk_chatbot_message_uuid
        UNIQUE (message_uuid),

    CONSTRAINT uk_chatbot_message_sequence
        UNIQUE (session_id, sequence_number),

    -- Foreign Keys

    CONSTRAINT fk_chatbot_message_session
        FOREIGN KEY (session_id)
        REFERENCES chatbot_sessions(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_message_node
        FOREIGN KEY (node_id)
        REFERENCES chatbot_nodes(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chatbot_message_option
        FOREIGN KEY (selected_option_id)
        REFERENCES chatbot_options(id)
        ON DELETE RESTRICT,

    -- Validation Constraints

    CONSTRAINT chk_chatbot_message_uuid
        CHECK (
            REGEXP_LIKE(
                message_uuid,
                '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
            )
        ),

    CONSTRAINT chk_chatbot_message_sender
        CHECK (
            sender_type IN (
                'CUSTOMER',
                'CHATBOT',
                'SYSTEM'
            )
        ),

    CONSTRAINT chk_chatbot_message_type
        CHECK (
            message_type IN (
                'TEXT',
                'OPTION',
                'SYSTEM',
                'ESCALATION',
                'CONFIRMATION'
            )
        ),

    CONSTRAINT chk_chatbot_message_text
        CHECK (
            CHAR_LENGTH(TRIM(message_text))
            BETWEEN 1 AND 4000
        ),

    CONSTRAINT chk_chatbot_message_sequence
        CHECK (sequence_number > 0),

    CONSTRAINT chk_chatbot_message_option
        CHECK (
            (
                message_type = 'OPTION'
                AND selected_option_id IS NOT NULL
                AND node_id IS NOT NULL
                AND sender_type = 'CUSTOMER'
            )
            OR
            (
                message_type <> 'OPTION'
                AND selected_option_id IS NULL
            )
        ),

    -- Performance Indexes

    INDEX idx_chatbot_message_session_date
        (session_id, created_at),

    INDEX idx_chatbot_message_sender
        (session_id, sender_type),

    INDEX idx_chatbot_message_node
        (node_id),

    INDEX idx_chatbot_message_option
        (selected_option_id),

    INDEX idx_chatbot_message_created
        (created_at)

) ENGINE=InnoDB
DEFAULT CHARSET=utf8mb4
COLLATE=utf8mb4_unicode_ci;


-- ============================================
-- MESSAGE IMMUTABILITY PROTECTION
-- ============================================

DELIMITER $$

CREATE TRIGGER trg_chatbot_message_no_update
BEFORE UPDATE ON chatbot_messages
FOR EACH ROW
BEGIN

    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
        'Chatbot messages cannot be modified';

END$$


CREATE TRIGGER trg_chatbot_message_no_delete
BEFORE DELETE ON chatbot_messages
FOR EACH ROW
BEGIN

    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
        'Chatbot messages cannot be deleted';

END$$

DELIMITER ;


-- =========================================================
-- NEXA BANK
-- Migration 008: Support Ticket Messaging System
-- Educational Banking Simulation
-- =========================================================

USE nexa_bank;

CREATE TABLE support_ticket_messages (

    id BIGINT NOT NULL AUTO_INCREMENT,

    ticket_id BIGINT NOT NULL,

    sender_user_id BIGINT DEFAULT NULL,

    sender_type VARCHAR(20) NOT NULL,

    message_type VARCHAR(30) NOT NULL DEFAULT 'TEXT',

    message_text VARCHAR(4000) NOT NULL,

    visibility VARCHAR(20) NOT NULL DEFAULT 'PUBLIC',

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    -- Primary Key

    PRIMARY KEY (id),

    -- Support Ticket Foreign Key

    CONSTRAINT fk_support_message_ticket
        FOREIGN KEY (ticket_id)
        REFERENCES support_tickets(id)
        ON DELETE RESTRICT,

    -- Sender Foreign Key

    CONSTRAINT fk_support_message_sender
        FOREIGN KEY (sender_user_id)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    -- Sender Type Validation

    CONSTRAINT chk_support_message_sender_type
        CHECK (
            sender_type IN (
                'CUSTOMER',
                'ADMIN',
                'SYSTEM'
            )
        ),

    -- Sender Identity Validation

    CONSTRAINT chk_support_message_sender_identity
        CHECK (
            (
                sender_type = 'SYSTEM'
                AND sender_user_id IS NULL
            )
            OR
            (
                sender_type IN ('CUSTOMER', 'ADMIN')
                AND sender_user_id IS NOT NULL
            )
        ),

    -- Message Type Validation

    CONSTRAINT chk_support_message_type
        CHECK (
            message_type IN (
                'TEXT',
                'STATUS_UPDATE',
                'PRIORITY_UPDATE',
                'ASSIGNMENT_UPDATE',
                'RESOLUTION',
                'SYSTEM_NOTIFICATION'
            )
        ),

    -- Message Length Validation

    CONSTRAINT chk_support_message_text
        CHECK (
            CHAR_LENGTH(TRIM(message_text))
                BETWEEN 1 AND 4000
        ),

    -- Message Visibility Validation

    CONSTRAINT chk_support_message_visibility
        CHECK (
            visibility IN (
                'PUBLIC',
                'INTERNAL'
            )
        ),

    -- Customer Message Security

    CONSTRAINT chk_support_message_customer
        CHECK (
            sender_type <> 'CUSTOMER'
            OR (
                message_type = 'TEXT'
                AND visibility = 'PUBLIC'
            )
        ),

    -- Performance Indexes

    INDEX idx_support_message_ticket_date (
        ticket_id,
        created_at,
        id
    ),

    INDEX idx_support_message_sender (
        sender_user_id
    ),

    INDEX idx_support_message_visibility (
        ticket_id,
        visibility,
        created_at,
        id
    ),

    INDEX idx_support_message_type (
        message_type
    )

) ENGINE = InnoDB
  DEFAULT CHARACTER SET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;


-- =========================================================
-- Append-Only Message Protection
-- =========================================================

DELIMITER $$

CREATE TRIGGER trg_support_message_prevent_update
BEFORE UPDATE ON support_ticket_messages
FOR EACH ROW
BEGIN

    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Support ticket messages cannot be modified';

END$$


CREATE TRIGGER trg_support_message_prevent_delete
BEFORE DELETE ON support_ticket_messages
FOR EACH ROW
BEGIN

    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Support ticket messages cannot be deleted';

END$$

DELIMITER ;

-- =========================================================
-- End of Migration 008
-- =========================================================

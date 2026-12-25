USE nexa_bank;

-- ============================================
-- NEXA BANK
-- Migration 013: Chatbot Session Hardening
-- ============================================


-- 1. Strict UUID Format Validation

ALTER TABLE chatbot_sessions
ADD CONSTRAINT chk_chatbot_session_uuid_format
CHECK (
    REGEXP_LIKE(
        session_uuid,
        '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
    )
);


-- ============================================
-- 2. Session Insert Protection
-- ============================================

DELIMITER $$

CREATE TRIGGER trg_chatbot_session_before_insert
BEFORE INSERT ON chatbot_sessions
FOR EACH ROW
BEGIN

    -- New sessions must start as ACTIVE

    IF NEW.status <> 'ACTIVE' THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'New chatbot sessions must be ACTIVE';

    END IF;


    -- Initial session version must be zero

    IF NEW.session_version <> 0 THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Initial session version must be zero';

    END IF;


    -- Validate customer account status

    IF NOT EXISTS (
        SELECT 1
        FROM users
        WHERE id = NEW.user_id
          AND role = 'USER'
          AND account_status IN (
              'ACTIVE',
              'BLOCKED',
              'SUSPENDED'
          )
    ) THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'User is not eligible for chatbot support';

    END IF;


    -- Validate active chatbot node

    IF NOT EXISTS (
        SELECT 1
        FROM chatbot_nodes
        WHERE id = NEW.current_node_id
          AND is_active = 1
    ) THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Chatbot node must be active';

    END IF;


    -- Prevent future session timestamps

    IF NEW.started_at > CURRENT_TIMESTAMP(6)
       OR NEW.last_activity_at > CURRENT_TIMESTAMP(6)
       OR NEW.created_at > CURRENT_TIMESTAMP(6)
       OR NEW.updated_at > CURRENT_TIMESTAMP(6) THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Future session timestamps are not allowed';

    END IF;

END$$


-- ============================================
-- 3. Session Update Protection
-- ============================================

CREATE TRIGGER trg_chatbot_session_before_update
BEFORE UPDATE ON chatbot_sessions
FOR EACH ROW
BEGIN

    -- Protect session identity

    IF NEW.id <> OLD.id
       OR BINARY NEW.session_uuid
          <> BINARY OLD.session_uuid
       OR NEW.user_id <> OLD.user_id
       OR NEW.started_at <> OLD.started_at
       OR NEW.created_at <> OLD.created_at THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Chatbot session identity cannot be modified';

    END IF;


    -- Prevent modification of closed sessions

    IF OLD.status <> 'ACTIVE' THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Closed chatbot sessions cannot be modified';

    END IF;


    -- Validate session status transition

    IF NEW.status NOT IN (
        'ACTIVE',
        'RESOLVED',
        'ESCALATED',
        'CANCELLED',
        'EXPIRED'
    ) THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Invalid chatbot session status transition';

    END IF;


    -- Enforce session version increment

    IF NEW.session_version <> OLD.session_version + 1 THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Session version must increase by exactly one';

    END IF;


    -- Prevent activity timestamp reversal

    IF NEW.last_activity_at < OLD.last_activity_at THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Session activity timestamp cannot move backward';

    END IF;


    -- Prevent future timestamps and expiry bypass

    IF NEW.last_activity_at > CURRENT_TIMESTAMP(6)
       OR NEW.ended_at > CURRENT_TIMESTAMP(6)
       OR NEW.updated_at > CURRENT_TIMESTAMP(6) THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Future session timestamps are not allowed';

    END IF;


    -- Prevent continued activity after expiry

    IF OLD.last_activity_at <=
        CURRENT_TIMESTAMP(6) - INTERVAL 30 MINUTE
        AND NEW.status NOT IN ('EXPIRED', 'CANCELLED') THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Chatbot session has expired';

    END IF;


    -- Prevent premature expiry

    IF NEW.status = 'EXPIRED'
       AND OLD.last_activity_at >
           CURRENT_TIMESTAMP(6) - INTERVAL 30 MINUTE THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Chatbot session is not eligible for expiry';

    END IF;


    -- Validate chatbot node when changed

    IF NEW.current_node_id <> OLD.current_node_id THEN

        IF NOT EXISTS (
            SELECT 1
            FROM chatbot_nodes
            WHERE id = NEW.current_node_id
              AND is_active = 1
        ) THEN

            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Chatbot node must be active';

        END IF;

    END IF;


    -- Validate support ticket ownership

    IF NEW.support_ticket_id IS NOT NULL THEN

        IF NOT EXISTS (
            SELECT 1
            FROM support_tickets
            WHERE id = NEW.support_ticket_id
              AND user_id = NEW.user_id
              AND source = 'CHATBOT'
        ) THEN

            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Invalid chatbot support ticket ownership or source';

        END IF;

    END IF;

END$$


-- ============================================
-- 4. Session Deletion Protection
-- ============================================

CREATE TRIGGER trg_chatbot_session_no_delete
BEFORE DELETE ON chatbot_sessions
FOR EACH ROW
BEGIN

    SIGNAL SQLSTATE '45000'
    SET MESSAGE_TEXT =
        'Chatbot sessions cannot be deleted';

END$$

DELIMITER ;

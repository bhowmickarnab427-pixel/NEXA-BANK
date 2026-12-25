-- =====================================================
-- NEXA-BANK
-- Migration 014: Chatbot Message Security Hardening
-- =====================================================

USE nexa_bank;

DELIMITER $$

CREATE TRIGGER trg_chatbot_message_before_insert
BEFORE INSERT ON chatbot_messages
FOR EACH ROW
BEGIN

    DECLARE v_session_status VARCHAR(30) DEFAULT NULL;
    DECLARE v_current_node_id BIGINT DEFAULT NULL;
    DECLARE v_started_at DATETIME(6);
    DECLARE v_last_activity_at DATETIME(6);
    DECLARE v_last_sequence BIGINT DEFAULT 0;
    DECLARE v_last_message_at DATETIME(6) DEFAULT NULL;
    DECLARE v_option_node_id BIGINT DEFAULT NULL;
    DECLARE v_option_active TINYINT DEFAULT NULL;
    DECLARE v_node_active TINYINT DEFAULT NULL;

    -- 01. Lock and validate chatbot session

    SELECT
        status,
        current_node_id,
        started_at,
        last_activity_at
    INTO
        v_session_status,
        v_current_node_id,
        v_started_at,
        v_last_activity_at
    FROM chatbot_sessions
    WHERE id = NEW.session_id
    FOR UPDATE;

    IF v_session_status IS NULL THEN
        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Chatbot session does not exist';
    END IF;

    -- 02. Closed session protection

    IF v_session_status <> 'ACTIVE' THEN
        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Messages cannot be added to closed sessions';
    END IF;

    -- 03. Inactivity expiry protection

    IF v_last_activity_at <=
        CURRENT_TIMESTAMP(6) - INTERVAL 30 MINUTE THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Chatbot session has expired';
    END IF;

    -- 04. Future timestamp protection

    IF NEW.created_at > CURRENT_TIMESTAMP(6) THEN
        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Future message timestamps are not allowed';
    END IF;

    -- 05. Session start timestamp validation

    IF NEW.created_at < v_started_at THEN
        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Message cannot precede session start';
    END IF;

    -- 06. Chatbot node validation

    IF NEW.node_id IS NOT NULL THEN

        SELECT is_active
        INTO v_node_active
        FROM chatbot_nodes
        WHERE id = NEW.node_id
        FOR SHARE;

        IF v_node_active IS NULL THEN
            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Chatbot node does not exist';
        END IF;

        IF v_node_active <> 1 THEN
            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Chatbot node must be active';
        END IF;

        IF NEW.node_id <> v_current_node_id THEN
            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Message node must match current session node';
        END IF;

    END IF;

    -- 07. Selected option validation

    IF NEW.selected_option_id IS NOT NULL THEN

        SELECT
            node_id,
            is_active
        INTO
            v_option_node_id,
            v_option_active
        FROM chatbot_options
        WHERE id = NEW.selected_option_id
        FOR SHARE;

        IF v_option_node_id IS NULL THEN
            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Chatbot option does not exist';
        END IF;

        IF v_option_active <> 1 THEN
            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Chatbot option must be active';
        END IF;

        IF NEW.node_id IS NULL
            OR v_option_node_id <> NEW.node_id THEN

            SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT =
                'Selected option does not belong to message node';
        END IF;

    END IF;

    -- 08. Retrieve latest message sequence

    SELECT
        sequence_number,
        created_at
    INTO
        v_last_sequence,
        v_last_message_at
    FROM chatbot_messages
    WHERE session_id = NEW.session_id
    ORDER BY sequence_number DESC
    LIMIT 1
    FOR SHARE;

    -- 09. Sequential message protection

    IF NEW.sequence_number <> v_last_sequence + 1 THEN
        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Invalid chatbot message sequence';
    END IF;

    -- 10. Message timestamp ordering

    IF v_last_message_at IS NOT NULL
        AND NEW.created_at < v_last_message_at THEN

        SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT =
            'Message timestamp cannot move backward';
    END IF;

END$$

DELIMITER ;

-- =====================================================
-- END OF MIGRATION 014
-- =====================================================

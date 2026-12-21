-- ==========================================
-- NEXA BANK
-- MIGRATION 005
-- PERMANENT EMAIL RESERVATION
-- DATABASE: MYSQL 8.0.16+
-- ==========================================

USE nexa_bank;

SET time_zone = '+00:00';

-- ==========================================
-- 1. CREATE EMAIL RESERVATIONS TABLE
-- ==========================================

CREATE TABLE IF NOT EXISTS email_reservations (

    id BIGINT NOT NULL AUTO_INCREMENT,

    email VARCHAR(254) NOT NULL,

    user_id BIGINT NOT NULL,

    reservation_status ENUM(
        'ACTIVE',
        'RETIRED'
    ) NOT NULL DEFAULT 'ACTIVE',

    reserved_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    retired_at DATETIME(6) DEFAULT NULL,

    active_user_id BIGINT
        GENERATED ALWAYS AS (

            CASE

                WHEN reservation_status = 'ACTIVE'

                THEN user_id

                ELSE NULL

            END

        ) STORED,

    PRIMARY KEY (id),

    CONSTRAINT uk_reserved_email
        UNIQUE (email),

    CONSTRAINT uk_active_reserved_user
        UNIQUE (active_user_id),

    INDEX idx_reservation_user (user_id),

    CONSTRAINT fk_email_reservation_user

        FOREIGN KEY (user_id)

        REFERENCES users(id)

        ON DELETE RESTRICT

        ON UPDATE RESTRICT,

    CONSTRAINT chk_reservation_status

        CHECK (

            (
                reservation_status = 'ACTIVE'
                AND retired_at IS NULL
            )

            OR

            (
                reservation_status = 'RETIRED'
                AND retired_at IS NOT NULL
            )

        )

)

ENGINE = InnoDB

DEFAULT CHARSET = utf8mb4

COLLATE = utf8mb4_unicode_ci;

-- ==========================================
-- 2. PERMANENT EMAIL DELETION PROTECTION
-- ==========================================

DELIMITER $$

CREATE TRIGGER IF NOT EXISTS
trg_email_reservation_no_delete

BEFORE DELETE ON email_reservations

FOR EACH ROW

BEGIN

    SIGNAL SQLSTATE '45000'

    SET MESSAGE_TEXT =
        'Permanent email reservations cannot be deleted';

END$$

-- ==========================================
-- 3. PERMANENT EMAIL MODIFICATION PROTECTION
-- ==========================================

CREATE TRIGGER IF NOT EXISTS
trg_email_reservation_secure_update

BEFORE UPDATE ON email_reservations

FOR EACH ROW

BEGIN

    IF NOT (OLD.id <=> NEW.id)

       OR NOT (BINARY OLD.email <=> BINARY NEW.email)

       OR NOT (OLD.user_id <=> NEW.user_id)

       OR NOT (OLD.reserved_at <=> NEW.reserved_at)

    THEN

        SIGNAL SQLSTATE '45000'

        SET MESSAGE_TEXT =
            'Permanent email identity cannot be modified';

    END IF;

    IF OLD.reservation_status = 'RETIRED'

    THEN

        SIGNAL SQLSTATE '45000'

        SET MESSAGE_TEXT =
            'Retired email reservations cannot be modified';

    END IF;

    IF NEW.reservation_status = 'RETIRED'

       AND (

           NEW.retired_at IS NULL

           OR NEW.retired_at < OLD.reserved_at

       )

    THEN

        SIGNAL SQLSTATE '45000'

        SET MESSAGE_TEXT =
            'Invalid email retirement timestamp';

    END IF;

    IF NEW.reservation_status = 'ACTIVE'

       AND NEW.retired_at IS NOT NULL

    THEN

        SIGNAL SQLSTATE '45000'

        SET MESSAGE_TEXT =
            'Active email cannot have retirement timestamp';

    END IF;

END$$

DELIMITER ;

-- ==========================================
-- 4. BACKFILL EXISTING CUSTOMER EMAILS
-- ==========================================

START TRANSACTION;

INSERT INTO email_reservations (

    email,

    user_id,

    reservation_status,

    reserved_at,

    retired_at

)

SELECT

    LOWER(TRIM(u.email)),

    u.id,

    'ACTIVE',

    CURRENT_TIMESTAMP(6),

    NULL

FROM users u

WHERE NOT EXISTS (

    SELECT 1

    FROM email_reservations r

    WHERE r.user_id = u.id

      AND r.reservation_status = 'ACTIVE'

      AND r.email = LOWER(TRIM(u.email))

);

COMMIT;

-- ==========================================
-- 5. VERIFY RESERVATION TABLE
-- ==========================================

SHOW CREATE TABLE email_reservations;

-- ==========================================
-- 6. VERIFY EMAIL RESERVATION STATISTICS
-- ==========================================

SELECT

    COUNT(*) AS total_reservations,

    COUNT(

        CASE

            WHEN reservation_status = 'ACTIVE'

            THEN 1

        END

    ) AS active_reservations,

    COUNT(

        CASE

            WHEN reservation_status = 'RETIRED'

            THEN 1

        END

    ) AS retired_reservations

FROM email_reservations;

-- ==========================================
-- 7. VERIFY CUSTOMER EMAIL OWNERSHIP
-- ==========================================

SELECT

    COUNT(*) AS customers_without_matching_email

FROM users u

LEFT JOIN email_reservations r

    ON r.user_id = u.id

    AND r.reservation_status = 'ACTIVE'

    AND r.email = LOWER(TRIM(u.email))

WHERE r.id IS NULL;

-- ==========================================
-- 8. VERIFY SECURITY TRIGGERS
-- ==========================================

SHOW CREATE TRIGGER
trg_email_reservation_no_delete;

SHOW CREATE TRIGGER
trg_email_reservation_secure_update;

-- ==========================================
-- END OF MIGRATION 005
-- ==========================================

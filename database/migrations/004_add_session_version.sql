-- ==========================================
-- NEXA BANK
-- MIGRATION 004
-- ADD SESSION SECURITY VERSION
-- DATABASE: MYSQL 8.0.16+
-- ==========================================

USE nexa_bank;

SET time_zone = '+00:00';

-- ==========================================
-- 1. CHECK EXISTING SESSION VERSION COLUMN
-- ==========================================

SET @session_version_exists = (

    SELECT COUNT(*)

    FROM information_schema.COLUMNS

    WHERE TABLE_SCHEMA = DATABASE()

      AND TABLE_NAME = 'users'

      AND COLUMN_NAME = 'session_version'

);

-- ==========================================
-- 2. ADD SESSION VERSION IF MISSING
-- ==========================================

SET @migration_sql = IF(

    @session_version_exists = 0,

    'ALTER TABLE users
     ADD COLUMN session_version BIGINT
     NOT NULL DEFAULT 0',

    'SELECT ''Session version column already exists''
     AS migration_status'

);

PREPARE migration_statement FROM @migration_sql;

EXECUTE migration_statement;

DEALLOCATE PREPARE migration_statement;

-- ==========================================
-- 3. VERIFY SESSION VERSION STRUCTURE
-- ==========================================

SELECT

    COLUMN_NAME,

    COLUMN_TYPE,

    IS_NULLABLE,

    COLUMN_DEFAULT

FROM information_schema.COLUMNS

WHERE TABLE_SCHEMA = DATABASE()

  AND TABLE_NAME = 'users'

  AND COLUMN_NAME = 'session_version';

-- ==========================================
-- 4. VERIFY SESSION VERSION INTEGRITY
-- ==========================================

SELECT

    COUNT(*) AS total_users,

    COUNT(
        CASE
            WHEN session_version >= 0
            THEN 1
        END
    ) AS valid_session_versions,

    COUNT(
        CASE
            WHEN session_version < 0
            THEN 1
        END
    ) AS invalid_session_versions

FROM users;

-- ==========================================
-- END OF MIGRATION 004
-- ==========================================

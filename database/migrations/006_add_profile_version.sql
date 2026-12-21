-- ==========================================
-- NEXA BANK
-- MIGRATION 006
-- PROFILE VERSION AND OPTIMISTIC LOCKING
-- DATABASE: MYSQL 8.0.16+
-- ==========================================

USE nexa_bank;

SET time_zone = '+00:00';

-- ==========================================
-- 1. CHECK EXISTING PROFILE VERSION COLUMN
-- ==========================================

SET @profile_version_exists = (

    SELECT COUNT(*)

    FROM information_schema.COLUMNS

    WHERE TABLE_SCHEMA = DATABASE()

      AND TABLE_NAME = 'user_profiles'

      AND COLUMN_NAME = 'profile_version'

);

-- ==========================================
-- 2. ADD PROFILE VERSION COLUMN
-- ==========================================

SET @migration_sql = IF(

    @profile_version_exists = 0,

    'ALTER TABLE user_profiles
     ADD COLUMN profile_version BIGINT
     NOT NULL DEFAULT 0',

    'SELECT ''Profile version column already exists''
     AS migration_status'

);

PREPARE migration_statement FROM @migration_sql;

EXECUTE migration_statement;

DEALLOCATE PREPARE migration_statement;

-- ==========================================
-- 3. CHECK EXISTING VERSION CONSTRAINT
-- ==========================================

SET @profile_version_check_exists = (

    SELECT COUNT(*)

    FROM information_schema.TABLE_CONSTRAINTS

    WHERE CONSTRAINT_SCHEMA = DATABASE()

      AND TABLE_NAME = 'user_profiles'

      AND CONSTRAINT_NAME = 'chk_profile_version'

      AND CONSTRAINT_TYPE = 'CHECK'

);

-- ==========================================
-- 4. ADD PROFILE VERSION CHECK CONSTRAINT
-- ==========================================

SET @migration_sql = IF(

    @profile_version_check_exists = 0,

    'ALTER TABLE user_profiles
     ADD CONSTRAINT chk_profile_version
     CHECK (profile_version >= 0)',

    'SELECT ''Profile version constraint already exists''
     AS migration_status'

);

PREPARE migration_statement FROM @migration_sql;

EXECUTE migration_statement;

DEALLOCATE PREPARE migration_statement;

-- ==========================================
-- 5. VERIFY PROFILE VERSION COLUMN
-- ==========================================

SELECT

    COLUMN_NAME,

    COLUMN_TYPE,

    IS_NULLABLE,

    COLUMN_DEFAULT

FROM information_schema.COLUMNS

WHERE TABLE_SCHEMA = DATABASE()

  AND TABLE_NAME = 'user_profiles'

  AND COLUMN_NAME = 'profile_version';

-- ==========================================
-- 6. VERIFY PROFILE VERSION INTEGRITY
-- ==========================================

SELECT

    COUNT(*) AS total_profiles,

    COUNT(

        CASE

            WHEN profile_version >= 0

            THEN 1

        END

    ) AS valid_profile_versions,

    COUNT(

        CASE

            WHEN profile_version < 0

            THEN 1

        END

    ) AS invalid_profile_versions

FROM user_profiles;

-- ==========================================
-- 7. VERIFY FINAL TABLE STRUCTURE
-- ==========================================

SHOW CREATE TABLE user_profiles;

-- ==========================================
-- END OF MIGRATION 006
-- ==========================================

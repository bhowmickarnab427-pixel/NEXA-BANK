-- ==========================================
-- NEXA BANK - DATABASE SCHEMA
-- VERSION: 2.0
-- AUTHENTICATION: EMAIL OTP
-- DATABASE: MYSQL 8.0.16+
-- ==========================================


-- ==========================================
-- 1. CREATE DATABASE
-- ==========================================

CREATE DATABASE IF NOT EXISTS nexa_bank
CHARACTER SET utf8mb4
COLLATE utf8mb4_unicode_ci;


-- ==========================================
-- 2. SELECT DATABASE
-- ==========================================

USE nexa_bank;


-- ==========================================
-- 3. SET DATABASE TIMEZONE
-- ==========================================

SET time_zone = '+00:00';


-- ==========================================
-- 4. CREATE USERS TABLE
-- ==========================================

CREATE TABLE IF NOT EXISTS users (

    id BIGINT NOT NULL AUTO_INCREMENT,

    full_name VARCHAR(100) NOT NULL,

    email VARCHAR(254) NOT NULL,

    mobile VARCHAR(13) NOT NULL,

    email_verified BOOLEAN NOT NULL
        DEFAULT FALSE,

    mobile_verified BOOLEAN NOT NULL
        DEFAULT FALSE,

    role VARCHAR(20) NOT NULL
        DEFAULT 'USER',

    account_status VARCHAR(20) NOT NULL
        DEFAULT 'ACTIVE',

    terms_accepted BOOLEAN NOT NULL
        DEFAULT FALSE,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    last_login DATETIME(6) DEFAULT NULL,


    -- PRIMARY KEY

    CONSTRAINT pk_users
        PRIMARY KEY (id),


    -- UNIQUE EMAIL ADDRESS

    CONSTRAINT uk_users_email
        UNIQUE (email),


    -- UNIQUE MOBILE NUMBER

    CONSTRAINT uk_users_mobile
        UNIQUE (mobile),


    -- FULL NAME VALIDATION

    CONSTRAINT chk_users_full_name
        CHECK (
            CHAR_LENGTH(TRIM(full_name))
            BETWEEN 2 AND 100
        ),


    -- EMAIL FORMAT VALIDATION

    CONSTRAINT chk_users_email
        CHECK (
            email LIKE '%_@_%._%'
        ),


    -- INDIAN MOBILE NUMBER VALIDATION

    CONSTRAINT chk_users_mobile
        CHECK (
            mobile REGEXP '^[+]91[6-9][0-9]{9}$'
        ),


    -- USER ROLE VALIDATION

    CONSTRAINT chk_users_role
        CHECK (
            role IN (
                'USER',
                'ADMIN'
            )
        ),


    -- ACCOUNT STATUS VALIDATION

    CONSTRAINT chk_users_account_status
        CHECK (
            account_status IN (
                'ACTIVE',
                'INACTIVE',
                'SUSPENDED',
                'BLOCKED'
            )
        ),


    -- BOOLEAN FIELD VALIDATION

    CONSTRAINT chk_users_email_verified
        CHECK (
            email_verified IN (0, 1)
        ),

    CONSTRAINT chk_users_mobile_verified
        CHECK (
            mobile_verified IN (0, 1)
        ),

    CONSTRAINT chk_users_terms_accepted
        CHECK (
            terms_accepted IN (0, 1)
        ),


    -- USER TABLE INDEXES

    INDEX idx_users_full_name (
        full_name
    ),

    INDEX idx_users_role (
        role
    ),

    INDEX idx_users_account_status (
        account_status
    ),

    INDEX idx_users_created_at (
        created_at
    ),

    INDEX idx_users_last_login (
        last_login
    ),

    INDEX idx_users_verification (
        mobile_verified,
        email_verified
    ),

    INDEX idx_users_role_status (
        role,
        account_status
    ),

    INDEX idx_users_email_login (
        email_verified,
        terms_accepted,
        account_status
    )

)

ENGINE = InnoDB
DEFAULT CHARSET = utf8mb4
COLLATE = utf8mb4_unicode_ci;


-- ==========================================
-- 5. EXISTING DATABASE MIGRATION
-- ==========================================

-- Preserve existing users and account data.
-- Do not automatically mark any user verified.


-- ==========================================
-- 5.1 CHECK EMAIL VERIFIED COLUMN
-- ==========================================

SET @email_verified_exists = (

    SELECT COUNT(*)

    FROM information_schema.COLUMNS

    WHERE TABLE_SCHEMA = DATABASE()

      AND TABLE_NAME = 'users'

      AND COLUMN_NAME = 'email_verified'

);

SET @migration_sql = IF(

    @email_verified_exists = 0,

    'ALTER TABLE users
     ADD COLUMN email_verified BOOLEAN
     NOT NULL DEFAULT FALSE AFTER mobile',

    'SELECT ''Email verification column already exists''
     AS migration_status'

);

PREPARE migration_statement FROM @migration_sql;

EXECUTE migration_statement;

DEALLOCATE PREPARE migration_statement;


-- ==========================================
-- 5.2 REMOVE OLD VERIFICATION ORDER CHECK
-- ==========================================

SET @old_verification_check_exists = (

    SELECT COUNT(*)

    FROM information_schema.TABLE_CONSTRAINTS

    WHERE CONSTRAINT_SCHEMA = DATABASE()

      AND TABLE_NAME = 'users'

      AND CONSTRAINT_NAME = 'chk_users_verification'

      AND CONSTRAINT_TYPE = 'CHECK'

);

SET @migration_sql = IF(

    @old_verification_check_exists > 0,

    'ALTER TABLE users
     DROP CHECK chk_users_verification',

    'SELECT ''Old verification constraint already removed''
     AS migration_status'

);

PREPARE migration_statement FROM @migration_sql;

EXECUTE migration_statement;

DEALLOCATE PREPARE migration_statement;


-- ==========================================
-- 5.3 CHECK DUPLICATE EMAIL ADDRESSES
-- ==========================================

SELECT

    COUNT(*) AS duplicate_email_groups

FROM (

    SELECT email

    FROM users

    GROUP BY email

    HAVING COUNT(*) > 1

) AS duplicate_emails;


-- ==========================================
-- 5.4 ADD UNIQUE EMAIL CONSTRAINT
-- ==========================================

-- If duplicate emails exist, ALTER TABLE fails.
-- Existing accounts are never deleted or merged.


SET @unique_email_exists = (

    SELECT COUNT(*)

    FROM (

        SELECT INDEX_NAME

        FROM information_schema.STATISTICS

        WHERE TABLE_SCHEMA = DATABASE()

          AND TABLE_NAME = 'users'

          AND NON_UNIQUE = 0

        GROUP BY INDEX_NAME

        HAVING COUNT(*) = 1

           AND MAX(COLUMN_NAME) = 'email'

           AND MAX(
               CASE
                   WHEN SUB_PART IS NULL THEN 0
                   ELSE 1
               END
           ) = 0

    ) AS unique_email_indexes

);

SET @migration_sql = IF(

    @unique_email_exists = 0,

    'ALTER TABLE users
     ADD CONSTRAINT uk_users_email UNIQUE (email)',

    'SELECT ''Unique email constraint already exists''
     AS migration_status'

);

PREPARE migration_statement FROM @migration_sql;

EXECUTE migration_statement;

DEALLOCATE PREPARE migration_statement;


-- ==========================================
-- 5.5 ADD EMAIL LOGIN INDEX
-- ==========================================

SET @email_login_index_exists = (

    SELECT COUNT(*)

    FROM information_schema.STATISTICS

    WHERE TABLE_SCHEMA = DATABASE()

      AND TABLE_NAME = 'users'

      AND INDEX_NAME = 'idx_users_email_login'

);

SET @migration_sql = IF(

    @email_login_index_exists = 0,

    'ALTER TABLE users
     ADD INDEX idx_users_email_login
     (email_verified, terms_accepted, account_status)',

    'SELECT ''Email login index already exists''
     AS migration_status'

);

PREPARE migration_statement FROM @migration_sql;

EXECUTE migration_statement;

DEALLOCATE PREPARE migration_statement;


-- ==========================================
-- 6. LEGACY EMAIL VERIFICATION TOKEN TABLE
-- ==========================================

-- Retained for existing Java entity compatibility.
-- New email OTP authentication uses server sessions.
-- Raw OTP values are not stored in this table.


CREATE TABLE IF NOT EXISTS email_verification_tokens (

    id BIGINT NOT NULL AUTO_INCREMENT,

    user_id BIGINT NOT NULL,

    email VARCHAR(254) NOT NULL,

    token_hash CHAR(64)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    expires_at DATETIME(6) NOT NULL,

    used BOOLEAN NOT NULL
        DEFAULT FALSE,

    used_at DATETIME(6) DEFAULT NULL,

    revoked BOOLEAN NOT NULL
        DEFAULT FALSE,

    revoked_at DATETIME(6) DEFAULT NULL,


    -- PRIMARY KEY

    CONSTRAINT pk_email_verification_tokens
        PRIMARY KEY (id),


    -- UNIQUE TOKEN HASH

    CONSTRAINT uk_email_token_hash
        UNIQUE (token_hash),


    -- FOREIGN KEY RELATIONSHIP

    CONSTRAINT fk_email_token_user

        FOREIGN KEY (user_id)

        REFERENCES users(id)

        ON DELETE CASCADE

        ON UPDATE RESTRICT,


    -- EMAIL FORMAT VALIDATION

    CONSTRAINT chk_email_token_email
        CHECK (
            email LIKE '%_@_%._%'
        ),


    -- SHA-256 HASH FORMAT VALIDATION

    CONSTRAINT chk_email_token_hash
        CHECK (
            token_hash REGEXP '^[0-9a-f]{64}$'
        ),


    -- TOKEN EXPIRATION VALIDATION

    CONSTRAINT chk_email_token_expiry
        CHECK (
            expires_at > created_at
        ),


    -- BOOLEAN STATUS VALIDATION

    CONSTRAINT chk_email_token_used
        CHECK (
            used IN (0, 1)
        ),

    CONSTRAINT chk_email_token_revoked
        CHECK (
            revoked IN (0, 1)
        ),


    -- TOKEN USED TIMESTAMP VALIDATION

    CONSTRAINT chk_email_token_used_time

        CHECK (

            (
                used = FALSE
                AND used_at IS NULL
            )

            OR

            (
                used = TRUE
                AND used_at IS NOT NULL
                AND used_at >= created_at
                AND used_at < expires_at
            )

        ),


    -- TOKEN REVOCATION TIMESTAMP VALIDATION

    CONSTRAINT chk_email_token_revoked_time

        CHECK (

            (
                revoked = FALSE
                AND revoked_at IS NULL
            )

            OR

            (
                revoked = TRUE
                AND revoked_at IS NOT NULL
                AND revoked_at >= created_at
            )

        ),


    -- PREVENT CONFLICTING TOKEN STATES

    CONSTRAINT chk_email_token_state

        CHECK (

            NOT (
                used = TRUE
                AND revoked = TRUE
            )

        ),


    -- TOKEN TABLE INDEXES

    INDEX idx_email_token_user (
        user_id
    ),

    INDEX idx_email_token_expiry (
        expires_at
    ),

    INDEX idx_email_token_created (
        created_at
    ),

    INDEX idx_email_token_user_created (
        user_id,
        created_at
    ),

    INDEX idx_email_token_active (
        user_id,
        used,
        revoked,
        expires_at
    )

)

ENGINE = InnoDB
DEFAULT CHARSET = utf8mb4
COLLATE = utf8mb4_unicode_ci;


-- ==========================================
-- 7. VERIFY DATABASE STRUCTURE
-- ==========================================

SELECT DATABASE() AS active_database;

SHOW TABLES;


-- ==========================================
-- 8. VERIFY USERS TABLE
-- ==========================================

DESCRIBE users;

SHOW INDEX FROM users;


-- ==========================================
-- 9. VERIFY EMAIL UNIQUENESS
-- ==========================================

SHOW INDEX FROM users

WHERE Column_name = 'email';


-- ==========================================
-- 10. VERIFY USER CHECK CONSTRAINTS
-- ==========================================

SELECT

    CONSTRAINT_NAME,

    CONSTRAINT_TYPE

FROM information_schema.TABLE_CONSTRAINTS

WHERE CONSTRAINT_SCHEMA = DATABASE()

  AND TABLE_NAME = 'users'

ORDER BY CONSTRAINT_NAME;


-- ==========================================
-- 11. VERIFY LEGACY TOKEN TABLE
-- ==========================================

DESCRIBE email_verification_tokens;

SHOW INDEX FROM email_verification_tokens;


-- ==========================================
-- 12. VERIFY FOREIGN KEY RELATIONSHIP
-- ==========================================

SELECT

    CONSTRAINT_NAME,

    TABLE_NAME,

    COLUMN_NAME,

    REFERENCED_TABLE_NAME,

    REFERENCED_COLUMN_NAME

FROM information_schema.KEY_COLUMN_USAGE

WHERE TABLE_SCHEMA = DATABASE()

  AND TABLE_NAME = 'email_verification_tokens'

  AND REFERENCED_TABLE_NAME IS NOT NULL;


-- ==========================================
-- 13. USER STATISTICS
-- ==========================================

SELECT

    COUNT(*) AS total_users,

    COUNT(

        CASE

            WHEN email_verified = TRUE

            THEN 1

        END

    ) AS email_verified_users,

    COUNT(

        CASE

            WHEN mobile_verified = TRUE

            THEN 1

        END

    ) AS mobile_verified_users,

    COUNT(

        CASE

            WHEN email_verified = TRUE

             AND mobile_verified = FALSE

            THEN 1

        END

    ) AS email_only_verified_users,

    COUNT(

        CASE

            WHEN email_verified = TRUE

             AND mobile_verified = TRUE

            THEN 1

        END

    ) AS fully_verified_users,

    COUNT(

        CASE

            WHEN email_verified = TRUE

             AND terms_accepted = TRUE

             AND account_status = 'ACTIVE'

            THEN 1

        END

    ) AS eligible_login_users,

    COUNT(

        CASE

            WHEN account_status = 'BLOCKED'

            THEN 1

        END

    ) AS blocked_users

FROM users;


-- ==========================================
-- 14. LEGACY TOKEN STATISTICS
-- ==========================================

SELECT

    COUNT(*) AS total_tokens,

    COUNT(

        CASE

            WHEN used = FALSE

             AND revoked = FALSE

             AND expires_at > UTC_TIMESTAMP(6)

            THEN 1

        END

    ) AS unexpired_legacy_tokens,

    COUNT(

        CASE

            WHEN used = TRUE

            THEN 1

        END

    ) AS used_tokens,

    COUNT(

        CASE

            WHEN revoked = TRUE

            THEN 1

        END

    ) AS revoked_tokens,

    COUNT(

        CASE

            WHEN used = FALSE

             AND revoked = FALSE

             AND expires_at <= UTC_TIMESTAMP(6)

            THEN 1

        END

    ) AS expired_tokens

FROM email_verification_tokens;


-- ==========================================
-- 15. FINAL MIGRATION VERIFICATION
-- ==========================================

SELECT

    CASE

        WHEN EXISTS (

            SELECT 1

            FROM (

                SELECT INDEX_NAME

                FROM information_schema.STATISTICS

                WHERE TABLE_SCHEMA = DATABASE()

                  AND TABLE_NAME = 'users'

                  AND NON_UNIQUE = 0

                GROUP BY INDEX_NAME

                HAVING COUNT(*) = 1

                   AND MAX(COLUMN_NAME) = 'email'

                   AND MAX(
                       CASE
                           WHEN SUB_PART IS NULL THEN 0
                           ELSE 1
                       END
                   ) = 0

            ) AS verified_email_indexes

        )

        AND NOT EXISTS (

            SELECT 1

            FROM information_schema.TABLE_CONSTRAINTS

            WHERE CONSTRAINT_SCHEMA = DATABASE()

              AND TABLE_NAME = 'users'

              AND CONSTRAINT_NAME = 'chk_users_verification'

              AND CONSTRAINT_TYPE = 'CHECK'

        )

        THEN 'EMAIL OTP DATABASE CONSTRAINTS READY'

        ELSE 'DATABASE MIGRATION INCOMPLETE'

    END AS migration_status;


-- ==========================================
-- END OF NEXA BANK DATABASE SCHEMA
-- ==========================================

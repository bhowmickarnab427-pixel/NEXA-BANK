
-- ==========================================
-- NEXA BANK - DATABASE SCHEMA
-- ==========================================

-- CREATE DATABASE

CREATE DATABASE IF NOT EXISTS nexa_bank
CHARACTER SET utf8mb4
COLLATE utf8mb4_unicode_ci;

USE nexa_bank;

-- ==========================================
-- USERS TABLE
-- ==========================================

CREATE TABLE IF NOT EXISTS users (

    -- PRIMARY KEY

    id BIGINT NOT NULL AUTO_INCREMENT,

    -- PERSONAL INFORMATION

    full_name VARCHAR(100) NOT NULL,

    email VARCHAR(254) NOT NULL,

    mobile VARCHAR(13) NOT NULL,

    -- VERIFICATION STATUS

    email_verified BOOLEAN NOT NULL DEFAULT FALSE,

    mobile_verified BOOLEAN NOT NULL DEFAULT FALSE,

    -- USER ROLE

    role VARCHAR(20) NOT NULL DEFAULT 'USER',

    -- ACCOUNT STATUS

    account_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',

    -- TERMS AND CONDITIONS

    terms_accepted BOOLEAN NOT NULL DEFAULT FALSE,

    -- ACCOUNT TIMESTAMPS

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    last_login DATETIME(6) DEFAULT NULL,

    -- ======================================
    -- PRIMARY KEY CONSTRAINT
    -- ======================================

    CONSTRAINT pk_users
        PRIMARY KEY (id),

    -- ======================================
    -- UNIQUE MOBILE NUMBER
    -- ======================================

    CONSTRAINT uk_users_mobile
        UNIQUE (mobile),

    -- ======================================
    -- FULL NAME VALIDATION
    -- ======================================

    CONSTRAINT chk_users_full_name
        CHECK (
            CHAR_LENGTH(TRIM(full_name))
            BETWEEN 2 AND 100
        ),

    -- ======================================
    -- EMAIL BASIC VALIDATION
    -- ======================================

    CONSTRAINT chk_users_email
        CHECK (
            email LIKE '%_@_%._%'
        ),

    -- ======================================
    -- INDIAN MOBILE NUMBER VALIDATION
    -- ======================================

    CONSTRAINT chk_users_mobile
        CHECK (
            mobile REGEXP '^[+]91[6-9][0-9]{9}$'
        ),

    -- ======================================
    -- VALID USER ROLES
    -- ======================================

    CONSTRAINT chk_users_role
        CHECK (
            role IN (
                'USER',
                'ADMIN'
            )
        ),

    -- ======================================
    -- VALID ACCOUNT STATUS
    -- ======================================

    CONSTRAINT chk_users_account_status
        CHECK (
            account_status IN (
                'ACTIVE',
                'INACTIVE',
                'SUSPENDED',
                'BLOCKED'
            )
        ),

    -- ======================================
    -- BOOLEAN VALIDATION
    -- ======================================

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

    -- ======================================
    -- VERIFICATION CONSISTENCY
    -- ======================================

    CONSTRAINT chk_users_verification
        CHECK (
            email_verified = FALSE
            OR mobile_verified = TRUE
        ),

    -- ======================================
    -- DATABASE INDEXES
    -- ======================================

    INDEX idx_users_email (email),

    INDEX idx_users_full_name (full_name),

    INDEX idx_users_role (role),

    INDEX idx_users_account_status (account_status),

    INDEX idx_users_created_at (created_at),

    INDEX idx_users_last_login (last_login),

    INDEX idx_users_verification (
        mobile_verified,
        email_verified
    ),

    INDEX idx_users_role_status (
        role,
        account_status
    )

) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ==========================================
-- DATABASE VERIFICATION
-- ==========================================

SHOW TABLES;

DESCRIBE users;

SHOW INDEX FROM users;

-- ==========================================
-- END OF NEXA BANK DATABASE SCHEMA
-- ==========================================

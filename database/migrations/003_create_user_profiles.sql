-- ==========================================
-- NEXA BANK
-- MIGRATION 003
-- CREATE USER PROFILES TABLE
-- DATABASE: MYSQL 8.0.16+
-- ==========================================

USE nexa_bank;

SET time_zone = '+00:00';

-- ==========================================
-- 1. CREATE USER PROFILES TABLE
-- ==========================================

CREATE TABLE IF NOT EXISTS user_profiles (

    user_id BIGINT NOT NULL,

    date_of_birth DATE DEFAULT NULL,

    gender VARCHAR(20) DEFAULT NULL,

    address VARCHAR(500) DEFAULT NULL,

    city VARCHAR(100) DEFAULT NULL,

    state VARCHAR(100) DEFAULT NULL,

    pin_code VARCHAR(10) DEFAULT NULL,

    country VARCHAR(100) DEFAULT 'India',

    occupation VARCHAR(100) DEFAULT NULL,

    profile_photo VARCHAR(255) DEFAULT NULL,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    -- PRIMARY KEY

    PRIMARY KEY (user_id),

    -- FOREIGN KEY PROTECTION

    CONSTRAINT fk_user_profile_user

        FOREIGN KEY (user_id)

        REFERENCES users(id)

        ON DELETE RESTRICT

        ON UPDATE RESTRICT

)

ENGINE = InnoDB

DEFAULT CHARSET = utf8mb4

COLLATE = utf8mb4_0900_ai_ci;

-- ==========================================
-- 2. VERIFY TABLE STRUCTURE
-- ==========================================

SHOW CREATE TABLE user_profiles;

-- ==========================================
-- 3. VERIFY FOREIGN KEY
-- ==========================================

SELECT

    CONSTRAINT_NAME,

    TABLE_NAME,

    COLUMN_NAME,

    REFERENCED_TABLE_NAME,

    REFERENCED_COLUMN_NAME

FROM information_schema.KEY_COLUMN_USAGE

WHERE TABLE_SCHEMA = DATABASE()

  AND TABLE_NAME = 'user_profiles'

  AND REFERENCED_TABLE_NAME IS NOT NULL;

-- ==========================================
-- END OF MIGRATION 003
-- ==========================================

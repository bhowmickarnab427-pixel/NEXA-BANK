-- ==========================================
-- NEXA BANK - TRANSACTION DATABASE
-- Migration: 002
-- Educational Banking Simulation
-- ==========================================

USE nexa_bank;

CREATE TABLE IF NOT EXISTS transactions (

    id BIGINT NOT NULL AUTO_INCREMENT,

    account_id BIGINT NOT NULL,

    transaction_reference VARCHAR(50) NOT NULL,

    idempotency_key VARCHAR(64) NOT NULL,

    transaction_type ENUM(
        'DEPOSIT',
        'WITHDRAWAL'
    ) NOT NULL,

    amount DECIMAL(19,2) NOT NULL,

    previous_balance DECIMAL(19,2) NOT NULL,

    updated_balance DECIMAL(19,2) NOT NULL,

    currency CHAR(3) NOT NULL DEFAULT 'INR',

    description VARCHAR(255),

    transaction_status ENUM(
        'COMPLETED'
    ) NOT NULL DEFAULT 'COMPLETED',

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),

    CONSTRAINT uk_transaction_reference
        UNIQUE (transaction_reference),

    CONSTRAINT uk_transaction_idempotency
        UNIQUE (account_id, idempotency_key),

    CONSTRAINT fk_transaction_account
        FOREIGN KEY (account_id)
        REFERENCES bank_accounts(id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_transaction_amount
        CHECK (amount > 0),

    CONSTRAINT chk_previous_balance
        CHECK (previous_balance >= 0),

    CONSTRAINT chk_updated_balance
        CHECK (updated_balance >= 0),

    CONSTRAINT chk_transaction_currency
        CHECK (currency = 'INR'),

    CONSTRAINT chk_transaction_balance
        CHECK (
            (
                transaction_type = 'DEPOSIT'
                AND updated_balance =
                    previous_balance + amount
            )
            OR
            (
                transaction_type = 'WITHDRAWAL'
                AND updated_balance =
                    previous_balance - amount
            )
        ),

    INDEX idx_transaction_account_date
        (account_id, created_at),

    INDEX idx_transaction_type
        (transaction_type),

    INDEX idx_transaction_created_at
        (created_at)

) ENGINE = InnoDB

DEFAULT CHARSET = utf8mb4

COLLATE = utf8mb4_unicode_ci;


-- Verify transaction table

SHOW TABLES;

DESCRIBE transactions;


-- ==========================================
-- END OF MIGRATION 002
-- ==========================================

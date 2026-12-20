-- ==========================================
-- NEXA BANK
-- PHASE 26: MONEY TRANSFER DATABASE
-- EDUCATIONAL BANKING SIMULATION
-- ==========================================

USE nexa_bank;

SET time_zone = '+00:00';

-- ==========================================
-- CREATE MONEY TRANSFERS TABLE
-- ==========================================

CREATE TABLE IF NOT EXISTS money_transfers (

    id BIGINT NOT NULL AUTO_INCREMENT,

    sender_account_id BIGINT NOT NULL,

    receiver_account_id BIGINT NOT NULL,

    initiated_by BIGINT NOT NULL,

    transfer_reference VARCHAR(50) NOT NULL,

    idempotency_key VARCHAR(64) NOT NULL,

    amount DECIMAL(19,2) NOT NULL,

    currency CHAR(3) NOT NULL DEFAULT 'INR',

    transfer_type ENUM(
        'OWN_ACCOUNT',
        'OTHER_CUSTOMER'
    ) NOT NULL,

    transfer_status ENUM(
        'COMPLETED'
    ) NOT NULL DEFAULT 'COMPLETED',

    sender_transaction_id BIGINT NOT NULL,

    receiver_transaction_id BIGINT NOT NULL,

    description VARCHAR(255) DEFAULT NULL,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    -- PRIMARY KEY

    PRIMARY KEY (id),

    -- UNIQUE TRANSFER REFERENCE

    CONSTRAINT uk_transfer_reference
        UNIQUE (transfer_reference),

    -- DUPLICATE TRANSFER PROTECTION

    CONSTRAINT uk_transfer_idempotency
        UNIQUE (
            initiated_by,
            idempotency_key
        ),

    -- UNIQUE TRANSACTION LINKS

    CONSTRAINT uk_transfer_sender_transaction
        UNIQUE (sender_transaction_id),

    CONSTRAINT uk_transfer_receiver_transaction
        UNIQUE (receiver_transaction_id),

    -- FOREIGN KEYS

    CONSTRAINT fk_transfer_sender
        FOREIGN KEY (sender_account_id)
        REFERENCES bank_accounts(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_transfer_receiver
        FOREIGN KEY (receiver_account_id)
        REFERENCES bank_accounts(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_transfer_initiator
        FOREIGN KEY (initiated_by)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_transfer_sender_transaction
        FOREIGN KEY (sender_transaction_id)
        REFERENCES transactions(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_transfer_receiver_transaction
        FOREIGN KEY (receiver_transaction_id)
        REFERENCES transactions(id)
        ON DELETE RESTRICT,

    -- AMOUNT VALIDATION

    CONSTRAINT chk_transfer_amount
        CHECK (
            amount > 0
            AND amount <= 1000000.00
        ),

    -- SAME ACCOUNT PROTECTION

    CONSTRAINT chk_transfer_different_accounts
        CHECK (
            sender_account_id
            <> receiver_account_id
        ),

    -- DIFFERENT TRANSACTION VALIDATION

    CONSTRAINT chk_transfer_distinct_transactions
        CHECK (
            sender_transaction_id
            <> receiver_transaction_id
        ),

    -- CURRENCY VALIDATION

    CONSTRAINT chk_transfer_currency
        CHECK (currency = 'INR'),

    -- DATABASE INDEXES

    INDEX idx_transfer_sender_date (
        sender_account_id,
        created_at
    ),

    INDEX idx_transfer_receiver_date (
        receiver_account_id,
        created_at
    ),

    INDEX idx_transfer_initiator_date (
        initiated_by,
        created_at
    ),

    INDEX idx_transfer_created_at (
        created_at
    )

) ENGINE = InnoDB

DEFAULT CHARSET = utf8mb4

COLLATE = utf8mb4_unicode_ci;

-- ==========================================
-- VERIFY DATABASE STRUCTURE
-- ==========================================

SHOW TABLES;

DESCRIBE money_transfers;

SHOW INDEX FROM money_transfers;

SELECT
    'NEXA BANK MONEY TRANSFER TABLE CREATED'
    AS migration_status;

-- ==========================================
-- END OF MONEY TRANSFER DATABASE
-- ==========================================

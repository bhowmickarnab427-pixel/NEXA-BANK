
-- =========================================================
-- NEXA BANK
-- Migration 007: Support Ticket Management System
-- Educational Banking Simulation
-- =========================================================

USE nexa_bank;

CREATE TABLE support_tickets (

    id BIGINT NOT NULL AUTO_INCREMENT,

    ticket_number VARCHAR(50) NOT NULL,

    user_id BIGINT NOT NULL,

    account_id BIGINT DEFAULT NULL,

    transaction_id BIGINT DEFAULT NULL,

    assigned_admin_id BIGINT DEFAULT NULL,

    category VARCHAR(30) NOT NULL,

    subject VARCHAR(150) NOT NULL,

    description VARCHAR(3000) NOT NULL,

    priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',

    status VARCHAR(30) NOT NULL DEFAULT 'OPEN',

    source VARCHAR(20) NOT NULL DEFAULT 'CUSTOMER',

    resolution_summary VARCHAR(2000) DEFAULT NULL,

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    resolved_at DATETIME(6) DEFAULT NULL,

    closed_at DATETIME(6) DEFAULT NULL,

    ticket_version BIGINT NOT NULL DEFAULT 0,

    -- Primary Key

    PRIMARY KEY (id),

    -- Unique Ticket Number

    CONSTRAINT uk_support_ticket_number
        UNIQUE (ticket_number),

    -- Foreign Keys

    CONSTRAINT fk_support_ticket_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_support_ticket_account
        FOREIGN KEY (account_id)
        REFERENCES bank_accounts(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_support_ticket_transaction
        FOREIGN KEY (transaction_id)
        REFERENCES transactions(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_support_ticket_admin
        FOREIGN KEY (assigned_admin_id)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    -- Complaint Category Validation

    CONSTRAINT chk_support_ticket_category
        CHECK (
            category IN (
                'ACCOUNT',
                'MONEY_TRANSFER',
                'DEPOSIT',
                'WITHDRAWAL',
                'TRANSACTION',
                'LOGIN',
                'OTP',
                'PROFILE',
                'SECURITY',
                'FRAUD',
                'ACCOUNT_BLOCKED',
                'TECHNICAL',
                'OTHER'
            )
        ),

    -- Priority Validation

    CONSTRAINT chk_support_ticket_priority
        CHECK (
            priority IN (
                'LOW',
                'MEDIUM',
                'HIGH',
                'URGENT'
            )
        ),

    -- Ticket Status Validation

    CONSTRAINT chk_support_ticket_status
        CHECK (
            status IN (
                'OPEN',
                'IN_PROGRESS',
                'WAITING_FOR_CUSTOMER',
                'RESOLVED',
                'CLOSED',
                'REOPENED'
            )
        ),

    -- Ticket Source Validation

    CONSTRAINT chk_support_ticket_source
        CHECK (
            source IN (
                'CUSTOMER',
                'CHATBOT',
                'ADMIN'
            )
        ),

    -- Subject Validation

    CONSTRAINT chk_support_ticket_subject
        CHECK (
            CHAR_LENGTH(TRIM(subject))
                BETWEEN 5 AND 150
        ),

    -- Description Validation

    CONSTRAINT chk_support_ticket_description
        CHECK (
            CHAR_LENGTH(TRIM(description))
                BETWEEN 10 AND 3000
        ),

    -- Optimistic Locking Validation

    CONSTRAINT chk_support_ticket_version
        CHECK (ticket_version >= 0),

    -- Transaction Link Validation

    CONSTRAINT chk_support_ticket_transaction_link
        CHECK (
            transaction_id IS NULL
            OR account_id IS NOT NULL
        ),

    -- Resolution Validation

    CONSTRAINT chk_support_ticket_resolution
        CHECK (
            status NOT IN ('RESOLVED', 'CLOSED')
            OR (
                resolved_at IS NOT NULL
                AND resolution_summary IS NOT NULL
                AND CHAR_LENGTH(
                    TRIM(resolution_summary)
                ) > 0
            )
        ),

    -- Closed Ticket Validation

    CONSTRAINT chk_support_ticket_closed
        CHECK (
            (status = 'CLOSED' AND closed_at IS NOT NULL)
            OR
            (status <> 'CLOSED' AND closed_at IS NULL)
        ),

    -- Timestamp Validation

    CONSTRAINT chk_support_ticket_resolved_time
        CHECK (
            resolved_at IS NULL
            OR resolved_at >= created_at
        ),

    CONSTRAINT chk_support_ticket_closed_time
        CHECK (
            closed_at IS NULL
            OR (
                resolved_at IS NOT NULL
                AND closed_at >= resolved_at
            )
        ),

    -- Performance Indexes

    INDEX idx_support_ticket_user_date (
        user_id,
        created_at
    ),

    INDEX idx_support_ticket_user_status (
        user_id,
        status
    ),

    INDEX idx_support_ticket_status_priority (
        status,
        priority,
        created_at
    ),

    INDEX idx_support_ticket_admin_status (
        assigned_admin_id,
        status
    ),

    INDEX idx_support_ticket_category (
        category
    ),

    INDEX idx_support_ticket_account (
        account_id
    ),

    INDEX idx_support_ticket_transaction (
        transaction_id
    )

) ENGINE = InnoDB
  DEFAULT CHARACTER SET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- =========================================================
-- End of Migration 007
-- =========================================================

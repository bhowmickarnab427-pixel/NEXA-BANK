USE nexa_bank;

CREATE TABLE IF NOT EXISTS bank_accounts (

    id BIGINT NOT NULL AUTO_INCREMENT,

    user_id BIGINT NOT NULL,

    account_number VARCHAR(20) NOT NULL,

    account_type ENUM(
        'SAVINGS',
        'CURRENT'
    ) NOT NULL DEFAULT 'SAVINGS',

    ifsc_code VARCHAR(11) NOT NULL
        DEFAULT 'NEXA0000001',

    balance DECIMAL(19,2) NOT NULL DEFAULT 0.00,

    currency CHAR(3) NOT NULL DEFAULT 'INR',

    account_status ENUM(
        'ACTIVE',
        'FROZEN',
        'CLOSED'
    ) NOT NULL DEFAULT 'ACTIVE',

    created_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6),

    updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),

    CONSTRAINT uk_bank_account_number
        UNIQUE (account_number),

    CONSTRAINT fk_bank_account_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_bank_account_balance
        CHECK (balance >= 0),

    INDEX idx_bank_account_user (user_id),

    INDEX idx_bank_account_status (account_status)

) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci;

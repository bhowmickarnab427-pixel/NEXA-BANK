-- =============================================
-- NEXA BANK
-- PHASE 26.3.2
-- TRANSACTION TYPE DATABASE UPGRADE
-- =============================================

USE nexa_bank;

SET time_zone = '+00:00';

-- =============================================
-- 1. EXISTING TRANSACTION STRUCTURE
-- =============================================

SHOW CREATE TABLE transactions;

-- =============================================
-- 2. UPGRADE TRANSACTION TYPES AND VALIDATION
-- =============================================

ALTER TABLE transactions

    DROP CHECK chk_transaction_balance,

    MODIFY COLUMN transaction_type ENUM(
        'DEPOSIT',
        'WITHDRAWAL',
        'TRANSFER_IN',
        'TRANSFER_OUT'
    ) NOT NULL,

    ADD CONSTRAINT chk_transaction_balance
    CHECK (

        (
            transaction_type IN (
                'DEPOSIT',
                'TRANSFER_IN'
            )

            AND updated_balance =
                previous_balance + amount
        )

        OR

        (
            transaction_type IN (
                'WITHDRAWAL',
                'TRANSFER_OUT'
            )

            AND updated_balance =
                previous_balance - amount
        )
    );

-- =============================================
-- 3. VERIFY UPDATED TABLE STRUCTURE
-- =============================================

DESCRIBE transactions;

SHOW CREATE TABLE transactions;

-- =============================================
-- 4. VERIFY EXISTING TRANSACTION RECORDS
-- =============================================

SELECT
    transaction_type,
    COUNT(*) AS total_transactions,
    SUM(amount) AS total_amount
FROM transactions
GROUP BY transaction_type;

-- =============================================
-- 5. VERIFY BALANCE CONSISTENCY
-- =============================================

SELECT COUNT(*) AS invalid_transactions

FROM transactions

WHERE NOT (

    (
        transaction_type IN (
            'DEPOSIT',
            'TRANSFER_IN'
        )

        AND updated_balance =
            previous_balance + amount
    )

    OR

    (
        transaction_type IN (
            'WITHDRAWAL',
            'TRANSFER_OUT'
        )

        AND updated_balance =
            previous_balance - amount
    )
);

-- =============================================
-- END OF MIGRATION
-- =============================================

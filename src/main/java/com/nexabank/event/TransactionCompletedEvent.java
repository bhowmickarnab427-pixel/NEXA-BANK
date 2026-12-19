package com.nexabank.event;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;


/* ==========================================
   NEXA BANK - TRANSACTION COMPLETED EVENT
========================================== */

public final class TransactionCompletedEvent {

    private static final BigDecimal MAX_AMOUNT =
            new BigDecimal("1000000.00");


    /* ==========================================
       EVENT FIELDS
    ========================================== */

    private final Long transactionId;

    private final Long accountId;

    private final String customerEmail;

    private final String customerName;

    private final String maskedAccountNumber;

    private final String accountType;

    private final String transactionReference;

    private final String transactionType;

    private final BigDecimal amount;

    private final BigDecimal previousBalance;

    private final BigDecimal updatedBalance;

    private final String currency;

    private final String transactionStatus;

    private final LocalDateTime transactionDate;


    /* ==========================================
       CONSTRUCTOR
    ========================================== */

    public TransactionCompletedEvent(

            Long transactionId,

            Long accountId,

            String customerEmail,

            String customerName,

            String maskedAccountNumber,

            String accountType,

            String transactionReference,

            String transactionType,

            BigDecimal amount,

            BigDecimal previousBalance,

            BigDecimal updatedBalance,

            String currency,

            String transactionStatus,

            LocalDateTime transactionDate

    ) {

        this.transactionId = transactionId;

        this.accountId = accountId;

        this.customerEmail = customerEmail;

        this.customerName = customerName;

        this.maskedAccountNumber = maskedAccountNumber;

        this.accountType = accountType;

        this.transactionReference = transactionReference;

        this.transactionType = transactionType;

        this.amount = normalizeMoney(amount);

        this.previousBalance =
                normalizeMoney(previousBalance);

        this.updatedBalance =
                normalizeMoney(updatedBalance);

        this.currency = currency;

        this.transactionStatus = transactionStatus;

        this.transactionDate = transactionDate;

        validateEvent();

    }


    /* ==========================================
       MONEY NORMALIZATION
    ========================================== */

    private static BigDecimal normalizeMoney(
            BigDecimal value
    ) {

        Objects.requireNonNull(
                value,
                "Money value is required."
        );

        if (value.scale() > 2) {

            throw new IllegalArgumentException(
                    "Money cannot contain more than two decimal places."
            );

        }

        BigDecimal normalized = value.setScale(
                2,
                RoundingMode.UNNECESSARY
        );

        if (normalized.precision() > 19) {

            throw new IllegalArgumentException(
                    "Money value exceeds supported limit."
            );

        }

        return normalized;

    }


    /* ==========================================
       EVENT VALIDATION
    ========================================== */

    private void validateEvent() {

        if (

                transactionId == null ||

                transactionId <= 0

        ) {

            throw new IllegalArgumentException(
                    "Invalid transaction ID."
            );

        }


        if (

                accountId == null ||

                accountId <= 0

        ) {

            throw new IllegalArgumentException(
                    "Invalid account ID."
            );

        }


        if (

                customerEmail == null ||

                customerEmail.isBlank() ||

                customerEmail.length() > 254 ||

                !customerEmail.matches(
                        "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                )

        ) {

            throw new IllegalArgumentException(
                    "Invalid customer email."
            );

        }


        if (

                customerName == null ||

                customerName.isBlank() ||

                customerName.length() > 100

        ) {

            throw new IllegalArgumentException(
                    "Invalid customer name."
            );

        }


        if (

                maskedAccountNumber == null ||

                !maskedAccountNumber.matches(
                        "^XXXX XXXX [0-9]{4}$"
                )

        ) {

            throw new IllegalArgumentException(
                    "Invalid masked account number."
            );

        }


        if (

                !"SAVINGS".equals(accountType) &&

                !"CURRENT".equals(accountType)

        ) {

            throw new IllegalArgumentException(
                    "Invalid account type."
            );

        }


        if (

                transactionReference == null ||

                !transactionReference.matches(
                        "^NEXA-[A-F0-9]{32}$"
                )

        ) {

            throw new IllegalArgumentException(
                    "Invalid transaction reference."
            );

        }


        if (

                !"DEPOSIT".equals(transactionType) &&

                !"WITHDRAWAL".equals(transactionType)

        ) {

            throw new IllegalArgumentException(
                    "Invalid transaction type."
            );

        }


        if (

                amount.compareTo(BigDecimal.ZERO) <= 0 ||

                amount.compareTo(MAX_AMOUNT) > 0

        ) {

            throw new IllegalArgumentException(
                    "Invalid transaction amount."
            );

        }


        if (

                previousBalance.compareTo(
                        BigDecimal.ZERO
                ) < 0 ||

                updatedBalance.compareTo(
                        BigDecimal.ZERO
                ) < 0

        ) {

            throw new IllegalArgumentException(
                    "Account balance cannot be negative."
            );

        }


        if (!"INR".equals(currency)) {

            throw new IllegalArgumentException(
                    "Unsupported currency."
            );

        }


        if (!"COMPLETED".equals(transactionStatus)) {

            throw new IllegalArgumentException(
                    "Only completed transactions are supported."
            );

        }


        if (transactionDate == null) {

            throw new IllegalArgumentException(
                    "Transaction date is required."
            );

        }

        validateBalanceConsistency();

    }


    /* ==========================================
       BALANCE CONSISTENCY VALIDATION
    ========================================== */

    private void validateBalanceConsistency() {

        BigDecimal expectedBalance;

        if (isDeposit()) {

            expectedBalance =
                    previousBalance.add(amount);

        } else {

            if (previousBalance.compareTo(amount) < 0) {

                throw new IllegalArgumentException(
                        "Insufficient account balance."
                );

            }

            expectedBalance =
                    previousBalance.subtract(amount);

        }


        if (

                expectedBalance.compareTo(
                        updatedBalance
                ) != 0

        ) {

            throw new IllegalArgumentException(
                    "Transaction balance is inconsistent."
            );

        }

    }


    /* ==========================================
       TRANSACTION TYPE HELPERS
    ========================================== */

    public boolean isDeposit() {

        return "DEPOSIT".equals(transactionType);

    }


    public boolean isWithdrawal() {

        return "WITHDRAWAL".equals(transactionType);

    }


    public boolean isCompleted() {

        return "COMPLETED".equals(transactionStatus);

    }


    /* ==========================================
       GETTER METHODS
    ========================================== */

    public Long getTransactionId() {

        return transactionId;

    }


    public Long getAccountId() {

        return accountId;

    }


    public String getCustomerEmail() {

        return customerEmail;

    }


    public String getCustomerName() {

        return customerName;

    }


    public String getMaskedAccountNumber() {

        return maskedAccountNumber;

    }


    public String getAccountType() {

        return accountType;

    }


    public String getTransactionReference() {

        return transactionReference;

    }


    public String getTransactionType() {

        return transactionType;

    }


    public BigDecimal getAmount() {

        return amount;

    }


    public BigDecimal getPreviousBalance() {

        return previousBalance;

    }


    public BigDecimal getUpdatedBalance() {

        return updatedBalance;

    }


    public String getCurrency() {

        return currency;

    }


    public String getTransactionStatus() {

        return transactionStatus;

    }


    public LocalDateTime getTransactionDate() {

        return transactionDate;

    }


    /* ==========================================
       PRIVACY SAFE STRING REPRESENTATION
    ========================================== */

    @Override
    public String toString() {

        return "TransactionCompletedEvent{" +

                "transactionType='" +
                transactionType + '\'' +

                ", transactionStatus='" +
                transactionStatus + '\'' +

                '}';

    }

}

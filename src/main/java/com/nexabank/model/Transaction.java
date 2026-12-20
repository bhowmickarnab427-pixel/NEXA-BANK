package com.nexabank.model;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;

/* ==========================================
   NEXA BANK - TRANSACTION ENTITY
   DEPOSIT, WITHDRAWAL AND MONEY TRANSFER
========================================== */

@Entity
@Table(
    name = "transactions",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_transaction_reference",
            columnNames = "transaction_reference"
        ),
        @UniqueConstraint(
            name = "uk_transaction_idempotency",
            columnNames = {
                "account_id",
                "idempotency_key"
            }
        )
    },
    indexes = {
        @Index(
            name = "idx_transaction_account_date",
            columnList = "account_id, created_at"
        ),
        @Index(
            name = "idx_transaction_type",
            columnList = "transaction_type"
        ),
        @Index(
            name = "idx_transaction_created_at",
            columnList = "created_at"
        )
    }
)
public class Transaction {

    // ==========================================
    // 1. TRANSACTION TYPES
    // ==========================================

    public enum TransactionType {

        DEPOSIT,

        WITHDRAWAL,

        TRANSFER_IN,

        TRANSFER_OUT;

        public boolean isCredit() {

            return this == DEPOSIT
                    || this == TRANSFER_IN;
        }

        public boolean isDebit() {

            return this == WITHDRAWAL
                    || this == TRANSFER_OUT;
        }

        public boolean isTransfer() {

            return this == TRANSFER_IN
                    || this == TRANSFER_OUT;
        }
    }

    // ==========================================
    // 2. TRANSACTION STATUS
    // ==========================================

    public enum TransactionStatus {

        COMPLETED
    }

    // ==========================================
    // 3. PRIMARY KEY
    // ==========================================

    @Id
    @GeneratedValue(
        strategy = GenerationType.IDENTITY
    )
    private Long id;

    // ==========================================
    // 4. BANK ACCOUNT RELATIONSHIP
    // ==========================================

    @ManyToOne(
        fetch = FetchType.LAZY,
        optional = false
    )
    @JoinColumn(
        name = "account_id",
        nullable = false,
        updatable = false
    )
    private BankAccount account;

    // ==========================================
    // 5. UNIQUE TRANSACTION REFERENCE
    // ==========================================

    @Column(
        name = "transaction_reference",
        nullable = false,
        unique = true,
        length = 50,
        updatable = false
    )
    private String transactionReference;

    // ==========================================
    // 6. IDEMPOTENCY KEY
    // ==========================================

    @Column(
        name = "idempotency_key",
        nullable = false,
        length = 64,
        updatable = false
    )
    private String idempotencyKey;

    // ==========================================
    // 7. TRANSACTION TYPE
    // ==========================================

    @Enumerated(EnumType.STRING)
    @Column(
        name = "transaction_type",
        nullable = false,
        updatable = false
    )
    private TransactionType transactionType;

    // ==========================================
    // 8. TRANSACTION AMOUNT
    // ==========================================

    @Column(
        name = "amount",
        nullable = false,
        precision = 19,
        scale = 2,
        updatable = false
    )
    private BigDecimal amount;

    // ==========================================
    // 9. PREVIOUS ACCOUNT BALANCE
    // ==========================================

    @Column(
        name = "previous_balance",
        nullable = false,
        precision = 19,
        scale = 2,
        updatable = false
    )
    private BigDecimal previousBalance;

    // ==========================================
    // 10. UPDATED ACCOUNT BALANCE
    // ==========================================

    @Column(
        name = "updated_balance",
        nullable = false,
        precision = 19,
        scale = 2,
        updatable = false
    )
    private BigDecimal updatedBalance;

    // ==========================================
    // 11. CURRENCY
    // ==========================================

    @Column(
        name = "currency",
        nullable = false,
        columnDefinition = "CHAR(3)",
        updatable = false
    )
    private String currency = "INR";

    // ==========================================
    // 12. TRANSACTION DESCRIPTION
    // ==========================================

    @Column(
        name = "description",
        length = 255,
        updatable = false
    )
    private String description;

    // ==========================================
    // 13. TRANSACTION STATUS
    // ==========================================

    @Enumerated(EnumType.STRING)
    @Column(
        name = "transaction_status",
        nullable = false,
        updatable = false
    )
    private TransactionStatus transactionStatus =
            TransactionStatus.COMPLETED;

    // ==========================================
    // 14. TRANSACTION DATE AND TIME
    // ==========================================

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime createdAt;

    // ==========================================
    // 15. JPA CONSTRUCTOR
    // ==========================================

    protected Transaction() {
    }

    // ==========================================
    // 16. TRANSACTION CONSTRUCTOR
    // ==========================================

    public Transaction(

            BankAccount account,

            String transactionReference,

            String idempotencyKey,

            TransactionType transactionType,

            BigDecimal amount,

            BigDecimal previousBalance,

            BigDecimal updatedBalance,

            String description

    ) {

        // Validate bank account

        if (account == null
                || account.getId() == null
                || account.getId() <= 0) {

            throw new IllegalArgumentException(
                    "Valid bank account is required."
            );
        }

        // Validate currency

        if (!"INR".equals(account.getCurrency())) {

            throw new IllegalArgumentException(
                    "Unsupported account currency."
            );
        }

        this.account = account;

        // Validate transaction reference

        this.transactionReference = validateText(

                transactionReference,

                50,

                "Transaction reference"
        );

        // Validate idempotency key

        this.idempotencyKey = validateText(

                idempotencyKey,

                64,

                "Idempotency key"
        );

        // Validate transaction type

        this.transactionType = Objects.requireNonNull(

                transactionType,

                "Transaction type is required."
        );

        // Validate financial values

        this.amount = validateMoney(
                amount,
                false
        );

        this.previousBalance = validateMoney(
                previousBalance,
                true
        );

        this.updatedBalance = validateMoney(
                updatedBalance,
                true
        );

        // Validate description

        if (description != null) {

            description = description.trim();

            if (description.length() > 255) {

                throw new IllegalArgumentException(
                        "Description is too long."
                );
            }
        }

        this.description = description;

        this.currency = "INR";

        this.transactionStatus =
                TransactionStatus.COMPLETED;

        // Verify transaction calculation

        validateBalanceConsistency();

        // Verify actual account balance

        if (account.getBalance() == null
                || account.getBalance().compareTo(
                    this.updatedBalance
                ) != 0) {

            throw new IllegalArgumentException(
                    "Transaction balance does not "
                    + "match account balance."
            );
        }
    }

    // ==========================================
    // 17. TEXT VALIDATION
    // ==========================================

    private static String validateText(

            String value,

            int maxLength,

            String fieldName

    ) {

        if (value == null || value.isBlank()) {

            throw new IllegalArgumentException(
                    fieldName + " is required."
            );
        }

        value = value.trim();

        if (value.length() > maxLength) {

            throw new IllegalArgumentException(
                    fieldName + " is too long."
            );
        }

        return value;
    }

    // ==========================================
    // 18. MONEY VALIDATION
    // ==========================================

    private static BigDecimal validateMoney(

            BigDecimal value,

            boolean allowZero

    ) {

        if (value == null) {

            throw new IllegalArgumentException(
                    "Money value is required."
            );
        }

        if (value.signum() < 0) {

            throw new IllegalArgumentException(
                    "Negative money value "
                    + "is not allowed."
            );
        }

        if (!allowZero && value.signum() == 0) {

            throw new IllegalArgumentException(
                    "Transaction amount must "
                    + "be greater than zero."
            );
        }

        if (value.scale() > 2) {

            throw new IllegalArgumentException(
                    "Maximum two decimal places "
                    + "are allowed."
            );
        }

        BigDecimal normalized = value.setScale(

                2,

                RoundingMode.UNNECESSARY
        );

        if (normalized.precision() > 19) {

            throw new IllegalArgumentException(
                    "Money value exceeds "
                    + "the supported limit."
            );
        }

        return normalized;
    }

    // ==========================================
    // 19. BALANCE CONSISTENCY VALIDATION
    // ==========================================

    private void validateBalanceConsistency() {

        BigDecimal expectedBalance;

        switch (transactionType) {

            // CREDIT TRANSACTIONS

            case DEPOSIT, TRANSFER_IN ->

                    expectedBalance =
                            previousBalance.add(
                                    amount
                            );

            // DEBIT TRANSACTIONS

            case WITHDRAWAL, TRANSFER_OUT ->

                    expectedBalance =
                            previousBalance.subtract(
                                    amount
                            );

            default ->

                    throw new IllegalArgumentException(
                            "Unsupported transaction type."
                    );
        }

        // Prevent negative account balance

        if (expectedBalance.signum() < 0) {

            throw new IllegalArgumentException(
                    "Insufficient account balance."
            );
        }

        // Verify calculated balance

        if (expectedBalance.compareTo(
                updatedBalance) != 0) {

            throw new IllegalArgumentException(
                    "Transaction balance "
                    + "calculation is invalid."
            );
        }
    }

    // ==========================================
    // 20. ENTITY LIFECYCLE
    // ==========================================

    @PrePersist
    private void onCreate() {

        validateBalanceConsistency();

        if (createdAt == null) {

            createdAt = LocalDateTime.now();
        }
    }

    // ==========================================
    // 21. PREVENT TRANSACTION MODIFICATION
    // ==========================================

    @PreUpdate
    private void preventUpdate() {

        throw new IllegalStateException(
                "Completed transactions "
                + "cannot be modified."
        );
    }

    // ==========================================
    // 22. PREVENT TRANSACTION DELETION
    // ==========================================

    @PreRemove
    private void preventDelete() {

        throw new IllegalStateException(
                "Completed transactions "
                + "cannot be deleted."
        );
    }

    // ==========================================
    // 23. GETTER METHODS
    // ==========================================

    public Long getId() {

        return id;
    }

    public BankAccount getAccount() {

        return account;
    }

    public String getTransactionReference() {

        return transactionReference;
    }

    public String getIdempotencyKey() {

        return idempotencyKey;
    }

    public TransactionType getTransactionType() {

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

    public String getDescription() {

        return description;
    }

    public TransactionStatus getTransactionStatus() {

        return transactionStatus;
    }

    public LocalDateTime getCreatedAt() {

        return createdAt;
    }

    // ==========================================
    // 24. DEPOSIT HELPER
    // ==========================================

    public boolean isDeposit() {

        return transactionType ==
                TransactionType.DEPOSIT;
    }

    // ==========================================
    // 25. WITHDRAWAL HELPER
    // ==========================================

    public boolean isWithdrawal() {

        return transactionType ==
                TransactionType.WITHDRAWAL;
    }

    // ==========================================
    // 26. INCOMING TRANSFER HELPER
    // ==========================================

    public boolean isTransferIn() {

        return transactionType ==
                TransactionType.TRANSFER_IN;
    }

    // ==========================================
    // 27. OUTGOING TRANSFER HELPER
    // ==========================================

    public boolean isTransferOut() {

        return transactionType ==
                TransactionType.TRANSFER_OUT;
    }

    // ==========================================
    // 28. CREDIT TRANSACTION HELPER
    // ==========================================

    public boolean isCredit() {

        return transactionType != null
                && transactionType.isCredit();
    }

    // ==========================================
    // 29. DEBIT TRANSACTION HELPER
    // ==========================================

    public boolean isDebit() {

        return transactionType != null
                && transactionType.isDebit();
    }

    // ==========================================
    // 30. MONEY TRANSFER HELPER
    // ==========================================

    public boolean isTransfer() {

        return transactionType != null
                && transactionType.isTransfer();
    }

    // ==========================================
    // 31. COMPLETED TRANSACTION HELPER
    // ==========================================

    public boolean isCompleted() {

        return transactionStatus ==
                TransactionStatus.COMPLETED;
    }
}

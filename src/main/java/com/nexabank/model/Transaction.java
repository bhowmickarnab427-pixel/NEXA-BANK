package com.nexabank.model;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;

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
            columnNames = {"account_id", "idempotency_key"}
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

    // ==============================
    // ENUMS
    // ==============================

    public enum TransactionType {
        DEPOSIT,
        WITHDRAWAL
    }

    public enum TransactionStatus {
        COMPLETED
    }

    // ==============================
    // DATABASE FIELDS
    // ==============================

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "account_id",
        nullable = false,
        updatable = false
    )
    private BankAccount account;

    @Column(
        name = "transaction_reference",
        nullable = false,
        unique = true,
        length = 50,
        updatable = false
    )
    private String transactionReference;

    @Column(
        name = "idempotency_key",
        nullable = false,
        length = 64,
        updatable = false
    )
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(
        name = "transaction_type",
        nullable = false,
        updatable = false
    )
    private TransactionType transactionType;

    @Column(
        name = "amount",
        nullable = false,
        precision = 19,
        scale = 2,
        updatable = false
    )
    private BigDecimal amount;

    @Column(
        name = "previous_balance",
        nullable = false,
        precision = 19,
        scale = 2,
        updatable = false
    )
    private BigDecimal previousBalance;

    @Column(
        name = "updated_balance",
        nullable = false,
        precision = 19,
        scale = 2,
        updatable = false
    )
    private BigDecimal updatedBalance;

    @Column(
        name = "currency",
        nullable = false,
        columnDefinition = "CHAR(3)",
        updatable = false
    )
    private String currency = "INR";

    @Column(
        name = "description",
        length = 255,
        updatable = false
    )
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(
        name = "transaction_status",
        nullable = false,
        updatable = false
    )
    private TransactionStatus transactionStatus =
            TransactionStatus.COMPLETED;

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime createdAt;

    // ==============================
    // CONSTRUCTORS
    // ==============================

    protected Transaction() {
    }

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

        if (account == null || account.getId() == null) {
            throw new IllegalArgumentException(
                    "Valid bank account is required."
            );
        }

        if (!"INR".equals(account.getCurrency())) {
            throw new IllegalArgumentException(
                    "Unsupported account currency."
            );
        }

        this.account = account;

        this.transactionReference = validateText(
                transactionReference,
                50,
                "Transaction reference"
        );

        this.idempotencyKey = validateText(
                idempotencyKey,
                64,
                "Idempotency key"
        );

        this.transactionType = Objects.requireNonNull(
                transactionType,
                "Transaction type is required."
        );

        this.amount = validateMoney(amount, false);

        this.previousBalance = validateMoney(
                previousBalance,
                true
        );

        this.updatedBalance = validateMoney(
                updatedBalance,
                true
        );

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

        validateBalanceConsistency();

        if (account.getBalance().compareTo(
                this.updatedBalance) != 0) {

            throw new IllegalArgumentException(
                    "Transaction balance does not match account balance."
            );
        }
    }

    // ==============================
    // VALIDATION
    // ==============================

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
                    "Negative money value is not allowed."
            );
        }

        if (!allowZero && value.signum() == 0) {
            throw new IllegalArgumentException(
                    "Transaction amount must be greater than zero."
            );
        }

        if (value.scale() > 2) {
            throw new IllegalArgumentException(
                    "Maximum two decimal places are allowed."
            );
        }

        BigDecimal normalized = value.setScale(
                2,
                RoundingMode.UNNECESSARY
        );

        if (normalized.precision() > 19) {
            throw new IllegalArgumentException(
                    "Money value exceeds the supported limit."
            );
        }

        return normalized;
    }

    private void validateBalanceConsistency() {

        BigDecimal expectedBalance;

        switch (transactionType) {

            case DEPOSIT -> expectedBalance =
                    previousBalance.add(amount);

            case WITHDRAWAL -> expectedBalance =
                    previousBalance.subtract(amount);

            default -> throw new IllegalArgumentException(
                    "Unsupported transaction type."
            );
        }

        if (expectedBalance.signum() < 0) {
            throw new IllegalArgumentException(
                    "Insufficient account balance."
            );
        }

        if (expectedBalance.compareTo(updatedBalance) != 0) {
            throw new IllegalArgumentException(
                    "Transaction balance calculation is invalid."
            );
        }
    }

    // ==============================
    // ENTITY LIFECYCLE
    // ==============================

    @PrePersist
    private void onCreate() {

        validateBalanceConsistency();

        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    @PreUpdate
    private void preventUpdate() {

        throw new IllegalStateException(
                "Completed transactions cannot be modified."
        );
    }

    @PreRemove
    private void preventDelete() {

        throw new IllegalStateException(
                "Completed transactions cannot be deleted."
        );
    }

    // ==============================
    // GETTERS
    // ==============================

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

    // ==============================
    // HELPER METHODS
    // ==============================

    public boolean isDeposit() {

        return transactionType ==
                TransactionType.DEPOSIT;
    }

    public boolean isWithdrawal() {

        return transactionType ==
                TransactionType.WITHDRAWAL;
    }

    public boolean isCompleted() {

        return transactionStatus ==
                TransactionStatus.COMPLETED;
    }
}

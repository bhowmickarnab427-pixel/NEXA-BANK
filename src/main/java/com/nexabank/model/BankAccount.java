package com.nexabank.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

@Entity
@Table(name = "bank_accounts")
public class BankAccount {

    public enum AccountType {
        SAVINGS,
        CURRENT
    }

    public enum AccountStatus {
        ACTIVE,
        FROZEN,
        CLOSED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(
        name = "account_number",
        nullable = false,
        unique = true,
        length = 20
    )
    private String accountNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false)
    private AccountType accountType = AccountType.SAVINGS;

    @Column(
        name = "ifsc_code",
        nullable = false,
        length = 11
    )
    private String ifscCode = "NEXA0000001";

    @Column(
        name = "balance",
        nullable = false,
        precision = 19,
        scale = 2
    )
    private BigDecimal balance = new BigDecimal("0.00");

    @Column(
        name = "currency",
        nullable = false,
        length = 3,
        columnDefinition = "CHAR(3)"
    )
    private String currency = "INR";

    @Enumerated(EnumType.STRING)
    @Column(name = "account_status", nullable = false)
    private AccountStatus accountStatus = AccountStatus.ACTIVE;

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;


    // Default Constructor

    protected BankAccount() {
    }


    // Account Constructor

    public BankAccount(
            User user,
            String accountNumber,
            AccountType accountType
    ) {

        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException(
                "Valid account holder is required."
            );
        }

        if (accountNumber == null ||
            !accountNumber.matches("[0-9]{12}")) {

            throw new IllegalArgumentException(
                "Account number must contain 12 digits."
            );
        }

        if (accountType == null) {
            throw new IllegalArgumentException(
                "Account type is required."
            );
        }

        this.user = user;
        this.accountNumber = accountNumber;
        this.accountType = accountType;
    }


    // Automatic Timestamps

    @PrePersist
    protected void onCreate() {

        LocalDateTime now = LocalDateTime.now();

        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {

        this.updatedAt = LocalDateTime.now();
    }


    // Getters

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public String getIfscCode() {
        return ifscCode;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public String getCurrency() {
        return currency;
    }

    public AccountStatus getAccountStatus() {
        return accountStatus;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }


    // Account Status Methods

    public boolean isActive() {

        return accountStatus == AccountStatus.ACTIVE;
    }

    public boolean isFrozen() {

        return accountStatus == AccountStatus.FROZEN;
    }

    public boolean isClosed() {

        return accountStatus == AccountStatus.CLOSED;
    }


    // Transaction Permission

    public boolean canPerformTransaction() {

        return isActive();
    }


    // Freeze Account

    public void freezeAccount() {

        if (!isActive()) {
            throw new IllegalStateException(
                "Only active accounts can be frozen."
            );
        }

        this.accountStatus = AccountStatus.FROZEN;
    }


    // Unfreeze Account

    public void unfreezeAccount() {

        if (!isFrozen()) {
            throw new IllegalStateException(
                "Account is not frozen."
            );
        }

        this.accountStatus = AccountStatus.ACTIVE;
    }


    // Close Account

    public void closeAccount() {

        if (!isActive()) {
            throw new IllegalStateException(
                "Only active accounts can be closed."
            );
        }

        if (balance.compareTo(BigDecimal.ZERO) != 0) {
            throw new IllegalStateException(
                "Account balance must be zero."
            );
        }

        this.accountStatus = AccountStatus.CLOSED;
    }


    // Deposit Money

    public void deposit(BigDecimal amount) {

        validateTransaction(amount);

        BigDecimal newBalance = balance.add(amount);

        if (newBalance.precision() > 19) {
            throw new IllegalArgumentException(
                "Maximum account balance exceeded."
            );
        }

        this.balance = newBalance;
    }


    // Withdraw Money

    public void withdraw(BigDecimal amount) {

        validateTransaction(amount);

        if (balance.compareTo(amount) < 0) {

            throw new IllegalStateException(
                "Insufficient account balance."
            );
        }

        this.balance = balance.subtract(amount);
    }


    // Transaction Validation

    private void validateTransaction(BigDecimal amount) {

        if (!canPerformTransaction()) {

            throw new IllegalStateException(
                "Transactions are not allowed."
            );
        }

        if (amount == null ||
            amount.compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalArgumentException(
                "Amount must be greater than zero."
            );
        }

        if (amount.scale() > 2) {

            throw new IllegalArgumentException(
                "Maximum two decimal places allowed."
            );
        }

        if (amount.setScale(
                2, RoundingMode.UNNECESSARY
            ).precision() > 19) {

            throw new IllegalArgumentException(
                "Transaction amount is too large."
            );
        }
    }


    // Mask Account Number

    public String getMaskedAccountNumber() {

        if (accountNumber == null ||
            accountNumber.length() < 4) {

            return "Unavailable";
        }

        return "XXXX XXXX " +
            accountNumber.substring(
                accountNumber.length() - 4
            );
    }
}

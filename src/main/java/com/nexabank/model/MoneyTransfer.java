package com.nexabank.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "money_transfers",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_transfer_reference",
            columnNames = "transfer_reference"
        ),
        @UniqueConstraint(
            name = "uk_transfer_idempotency",
            columnNames = {
                "initiated_by",
                "idempotency_key"
            }
        )
    }
)
public class MoneyTransfer {

    // ==========================================
    // TRANSFER TYPE
    // ==========================================

    public enum TransferType {
        OWN_ACCOUNT,
        OTHER_CUSTOMER
    }

    // ==========================================
    // TRANSFER STATUS
    // ==========================================

    public enum TransferStatus {
        COMPLETED
    }

    // ==========================================
    // PRIMARY KEY
    // ==========================================

    @Id
    @GeneratedValue(
        strategy = GenerationType.IDENTITY
    )
    private Long id;

    // ==========================================
    // SENDER ACCOUNT
    // ==========================================

    @Column(
        name = "sender_account_id",
        nullable = false,
        updatable = false
    )
    private Long senderAccountId;

    // ==========================================
    // RECEIVER ACCOUNT
    // ==========================================

    @Column(
        name = "receiver_account_id",
        nullable = false,
        updatable = false
    )
    private Long receiverAccountId;

    // ==========================================
    // INITIATED BY CUSTOMER
    // ==========================================

    @Column(
        name = "initiated_by",
        nullable = false,
        updatable = false
    )
    private Long initiatedBy;

    // ==========================================
    // UNIQUE TRANSFER REFERENCE
    // ==========================================

    @Column(
        name = "transfer_reference",
        nullable = false,
        unique = true,
        length = 50,
        updatable = false
    )
    private String transferReference;

    // ==========================================
    // DUPLICATE TRANSFER PROTECTION
    // ==========================================

    @Column(
        name = "idempotency_key",
        nullable = false,
        length = 64,
        updatable = false
    )
    private String idempotencyKey;

    // ==========================================
    // TRANSFER AMOUNT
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
    // CURRENCY
    // ==========================================

    @Column(
        name = "currency",
        nullable = false,
        length = 3,
        columnDefinition = "CHAR(3)",
        updatable = false
    )
    private String currency = "INR";

    // ==========================================
    // TRANSFER TYPE
    // ==========================================

    @Enumerated(EnumType.STRING)
    @Column(
        name = "transfer_type",
        nullable = false,
        updatable = false
    )
    private TransferType transferType;

    // ==========================================
    // TRANSFER STATUS
    // ==========================================

    @Enumerated(EnumType.STRING)
    @Column(
        name = "transfer_status",
        nullable = false,
        updatable = false
    )
    private TransferStatus transferStatus =
        TransferStatus.COMPLETED;

    // ==========================================
    // SENDER TRANSACTION
    // ==========================================

    @Column(
        name = "sender_transaction_id",
        nullable = false,
        unique = true,
        updatable = false
    )
    private Long senderTransactionId;

    // ==========================================
    // RECEIVER TRANSACTION
    // ==========================================

    @Column(
        name = "receiver_transaction_id",
        nullable = false,
        unique = true,
        updatable = false
    )
    private Long receiverTransactionId;

    // ==========================================
    // TRANSFER DESCRIPTION
    // ==========================================

    @Column(
        name = "description",
        length = 255,
        updatable = false
    )
    private String description;

    // ==========================================
    // TRANSFER DATE AND TIME
    // ==========================================

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime createdAt;

    // ==========================================
    // JPA CONSTRUCTOR
    // ==========================================

    protected MoneyTransfer() {
    }

    // ==========================================
    // TRANSFER CONSTRUCTOR
    // ==========================================

    public MoneyTransfer(
        Long senderAccountId,
        Long receiverAccountId,
        Long initiatedBy,
        String transferReference,
        String idempotencyKey,
        BigDecimal amount,
        TransferType transferType,
        Long senderTransactionId,
        Long receiverTransactionId,
        String description
    ) {

        this.senderAccountId = senderAccountId;

        this.receiverAccountId = receiverAccountId;

        this.initiatedBy = initiatedBy;

        this.transferReference = transferReference;

        this.idempotencyKey = idempotencyKey;

        this.amount = amount;

        this.transferType = transferType;

        this.senderTransactionId =
            senderTransactionId;

        this.receiverTransactionId =
            receiverTransactionId;

        this.description = description;

        this.currency = "INR";

        this.transferStatus =
            TransferStatus.COMPLETED;

        validateTransfer();
    }

    // ==========================================
    // BEFORE DATABASE INSERT
    // ==========================================

    @PrePersist
    protected void onCreate() {

        validateTransfer();

        if (createdAt == null) {

            createdAt = LocalDateTime.now(
                java.time.Clock.systemUTC()
            );
        }
    }

    // ==========================================
    // TRANSFER VALIDATION
    // ==========================================

    private void validateTransfer() {

        if (senderAccountId == null
                || senderAccountId <= 0) {

            throw new IllegalArgumentException(
                "Invalid sender account."
            );
        }

        if (receiverAccountId == null
                || receiverAccountId <= 0) {

            throw new IllegalArgumentException(
                "Invalid receiver account."
            );
        }

        if (senderAccountId.equals(
                receiverAccountId)) {

            throw new IllegalArgumentException(
                "Sender and receiver accounts "
                + "cannot be the same."
            );
        }

        if (initiatedBy == null
                || initiatedBy <= 0) {

            throw new IllegalArgumentException(
                "Invalid customer."
            );
        }

        if (amount == null
                || amount.signum() <= 0) {

            throw new IllegalArgumentException(
                "Transfer amount must be positive."
            );
        }

        if (amount.stripTrailingZeros().scale() > 2) {

            throw new IllegalArgumentException(
                "Only two decimal places are allowed."
            );
        }

        if (amount.compareTo(
                new BigDecimal("1000000.00")) > 0) {

            throw new IllegalArgumentException(
                "Transfer limit exceeded."
            );
        }

        amount = amount.setScale(
            2,
            java.math.RoundingMode.UNNECESSARY
        );

        if (transferReference == null
                || !transferReference.matches(
                    "NEXA-TRF-[A-F0-9]{32}"
                )) {

            throw new IllegalArgumentException(
                "Invalid transfer reference."
            );
        }

        if (idempotencyKey == null
                || !idempotencyKey.matches(
                    "[0-9a-fA-F]{8}-"
                    + "[0-9a-fA-F]{4}-"
                    + "[0-9a-fA-F]{4}-"
                    + "[0-9a-fA-F]{4}-"
                    + "[0-9a-fA-F]{12}"
                )) {

            throw new IllegalArgumentException(
                "Invalid idempotency key."
            );
        }

        idempotencyKey = idempotencyKey.toLowerCase(
            java.util.Locale.ROOT
        );

        if (transferType == null) {

            throw new IllegalArgumentException(
                "Transfer type is required."
            );
        }

        if (senderTransactionId == null
                || senderTransactionId <= 0
                || receiverTransactionId == null
                || receiverTransactionId <= 0) {

            throw new IllegalArgumentException(
                "Invalid transaction references."
            );
        }

        if (senderTransactionId.equals(
                receiverTransactionId)) {

            throw new IllegalArgumentException(
                "Transaction references must differ."
            );
        }

        if (!"INR".equals(currency)) {

            throw new IllegalArgumentException(
                "Unsupported currency."
            );
        }

        if (transferStatus
                != TransferStatus.COMPLETED) {

            throw new IllegalArgumentException(
                "Invalid transfer status."
            );
        }

        if (description != null) {

            description = description.trim();

            if (description.length() > 255) {

                throw new IllegalArgumentException(
                    "Description is too long."
                );
            }

            if (description.codePoints().anyMatch(
                    Character::isISOControl)) {

                throw new IllegalArgumentException(
                    "Invalid description."
                );
            }

            if (description.isEmpty()) {
                description = null;
            }
        }
    }

    // ==========================================
    // GETTERS
    // ==========================================

    public Long getId() {
        return id;
    }

    public Long getSenderAccountId() {
        return senderAccountId;
    }

    public Long getReceiverAccountId() {
        return receiverAccountId;
    }

    public Long getInitiatedBy() {
        return initiatedBy;
    }

    public String getTransferReference() {
        return transferReference;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public TransferType getTransferType() {
        return transferType;
    }

    public TransferStatus getTransferStatus() {
        return transferStatus;
    }

    public Long getSenderTransactionId() {
        return senderTransactionId;
    }

    public Long getReceiverTransactionId() {
        return receiverTransactionId;
    }

    public String getDescription() {
        return description;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}

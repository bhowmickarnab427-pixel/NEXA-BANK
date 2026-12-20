package com.nexabank.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

public record TransferCompletedEvent(

        Long transferId,
        String transferReference,
        String transferType,
        BigDecimal amount,
        String currency,
        LocalDateTime createdAt,
        Party sender,
        Party receiver

) {

    public TransferCompletedEvent {

        Objects.requireNonNull(transferId);
        Objects.requireNonNull(transferReference);
        Objects.requireNonNull(transferType);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(currency);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(sender);
        Objects.requireNonNull(receiver);

        if (transferId <= 0) {
            throw new IllegalArgumentException(
                    "Invalid transfer ID."
            );
        }

        if (!transferReference.matches(
                "NEXA-TRF-[A-F0-9]{32}"
        )) {
            throw new IllegalArgumentException(
                    "Invalid transfer reference."
            );
        }

        if (!"OWN_ACCOUNT".equals(transferType)
                && !"OTHER_CUSTOMER".equals(transferType)) {

            throw new IllegalArgumentException(
                    "Invalid transfer type."
            );
        }

        if (amount.signum() <= 0
                || amount.scale() > 2
                || amount.compareTo(
                        new BigDecimal("1000000.00")
                ) > 0) {

            throw new IllegalArgumentException(
                    "Invalid transfer amount."
            );
        }

        if (!"INR".equals(currency)) {
            throw new IllegalArgumentException(
                    "Invalid transfer currency."
            );
        }
    }

    // ==========================================
    // CUSTOMER NOTIFICATION SNAPSHOT
    // ==========================================

    public record Party(

            Long customerId,
            String email,
            String fullName,
            String maskedAccountNumber,
            String accountType,
            BigDecimal previousBalance,
            BigDecimal updatedBalance,
            String transactionReference

    ) {

        public Party {

            Objects.requireNonNull(customerId);
            Objects.requireNonNull(email);
            Objects.requireNonNull(fullName);
            Objects.requireNonNull(maskedAccountNumber);
            Objects.requireNonNull(accountType);
            Objects.requireNonNull(previousBalance);
            Objects.requireNonNull(updatedBalance);
            Objects.requireNonNull(transactionReference);

            if (customerId <= 0) {
                throw new IllegalArgumentException(
                        "Invalid customer ID."
                );
            }

            if (email.isBlank()
                    || email.length() > 254
                    || email.codePoints()
                            .anyMatch(Character::isISOControl)) {

                throw new IllegalArgumentException(
                        "Invalid notification email."
                );
            }

            if (fullName.isBlank()) {
                throw new IllegalArgumentException(
                        "Invalid customer name."
                );
            }

            if (!maskedAccountNumber.matches(
                    "XXXX XXXX [0-9]{4}"
            )) {
                throw new IllegalArgumentException(
                        "Invalid masked account number."
                );
            }

            if (!"SAVINGS".equals(accountType)
                    && !"CURRENT".equals(accountType)) {

                throw new IllegalArgumentException(
                        "Invalid account type."
                );
            }

            if (previousBalance.signum() < 0
                    || updatedBalance.signum() < 0
                    || previousBalance.scale() > 2
                    || updatedBalance.scale() > 2) {

                throw new IllegalArgumentException(
                        "Invalid account balance."
                );
            }

            if (!transactionReference.matches(
                    "NEXA-[A-F0-9]{32}"
            )) {
                throw new IllegalArgumentException(
                        "Invalid transaction reference."
                );
            }
        }

        @Override
        public String toString() {

            return "Party[REDACTED]";
        }
    }

    // ==========================================
    // PROTECT SENSITIVE INFORMATION IN LOGS
    // ==========================================

    @Override
    public String toString() {

        return "TransferCompletedEvent[REDACTED]";
    }
}

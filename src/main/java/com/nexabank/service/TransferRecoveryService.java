package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.MoneyTransfer;
import com.nexabank.model.BankAccount;

import com.nexabank.repository.UserRepository;
import com.nexabank.repository.MoneyTransferRepository;
import com.nexabank.repository.BankAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Service
public class TransferRecoveryService {

    // ==========================================
    // 1. CONFIGURATION
    // ==========================================

    private static final String UUID_PATTERN =
            "[0-9a-f]{8}-"
            + "[0-9a-f]{4}-"
            + "[0-9a-f]{4}-"
            + "[0-9a-f]{4}-"
            + "[0-9a-f]{12}";

    // ==========================================
    // 2. DEPENDENCIES
    // ==========================================

    private final UserRepository userRepository;

    private final MoneyTransferRepository
            moneyTransferRepository;

    private final BankAccountRepository
            bankAccountRepository;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public TransferRecoveryService(
            UserRepository userRepository,
            MoneyTransferRepository moneyTransferRepository,
            BankAccountRepository bankAccountRepository
    ) {

        this.userRepository = userRepository;

        this.moneyTransferRepository =
                moneyTransferRepository;

        this.bankAccountRepository =
                bankAccountRepository;
    }

    // ==========================================
    // 4. RECOVER EXISTING TRANSFER
    // ==========================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.READ_COMMITTED
    )
    public RecoveryResponse recoverTransfer(
            String idempotencyKey
    ) {

        User customer =
                getAuthenticatedCustomer();

        String normalizedKey =
                validateIdempotencyKey(idempotencyKey);

        Optional<MoneyTransfer> existing =
                moneyTransferRepository
                        .findByInitiatedByAndIdempotencyKey(
                                customer.getId(),
                                normalizedKey
                        );

        // No record does not prove that a
        // concurrent transfer has failed.

        if (existing.isEmpty()) {

            return new RecoveryResponse(
                    true,
                    false,
                    "NOT_FOUND",
                    "No completed transfer found yet. "
                    + "Check again before retrying.",
                    null
            );
        }

        MoneyTransfer transfer =
                existing.get();

        validateRecoveredTransfer(
                transfer,
                customer.getId()
        );

        // ======================================
        // VERIFY SENDER ACCOUNT OWNERSHIP
        // ======================================

        BankAccount sender =
                bankAccountRepository
                        .findByIdAndUser_Id(
                                transfer.getSenderAccountId(),
                                customer.getId()
                        )
                        .orElseThrow(() ->
                                new SecurityException(
                                        "Access denied."
                                )
                        );

        // ======================================
        // LOAD RECEIVER ACCOUNT
        // ======================================

        BankAccount receiver =
                bankAccountRepository
                        .findById(
                                transfer.getReceiverAccountId()
                        )
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Transfer receipt unavailable."
                                )
                        );

        // ======================================
        // BUILD SAFE TRANSFER RECEIPT
        // ======================================

        RecoveredTransfer receipt =
                new RecoveredTransfer(

                        transfer.getId(),

                        transfer.getTransferReference(),

                        sender.getId(),

                        sender.getMaskedAccountNumber(),

                        sender.getAccountType().name(),

                        receiver.getMaskedAccountNumber(),

                        receiver.getAccountType().name(),

                        transfer.getAmount(),

                        transfer.getCurrency(),

                        transfer.getTransferType().name(),

                        transfer.getTransferStatus().name(),

                        transfer.getSenderTransactionId(),

                        transfer.getDescription(),

                        transfer.getCreatedAt(),

                        true
                );

        return new RecoveryResponse(

                true,

                true,

                "COMPLETED",

                "Original transfer recovered successfully.",

                receipt
        );
    }

    // ==========================================
    // 5. AUTHENTICATED CUSTOMER VALIDATION
    // ==========================================

    private User getAuthenticatedCustomer() {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof
                        AnonymousAuthenticationToken
                || authentication.getName() == null
                || authentication.getName().isBlank()) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        String email =
                authentication.getName()
                        .trim()
                        .toLowerCase(Locale.ROOT);

        List<User> customers =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        if (customers.size() != 1) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        User customer = customers.get(0);

        if (customer.getId() == null
                || customer.getId() <= 0
                || !customer.canLogin()
                || customer.getRole() == null
                || customer.getEmail() == null
                || !email.equals(
                        customer.getEmail()
                                .trim()
                                .toLowerCase(Locale.ROOT)
                )) {

            throw new SecurityException(
                    "Customer account unavailable."
            );
        }

        String role =
                customer.getRole().name();

        if (!"USER".equals(role)
                && !"ADMIN".equals(role)) {

            throw new SecurityException(
                    "Access denied."
            );
        }

        String expectedRole =
                "ROLE_" + role;

        boolean authorized =
                authentication.getAuthorities().size() == 1

                && authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                expectedRole.equals(
                                        authority.getAuthority()
                                )
                        );

        if (!authorized) {

            throw new SecurityException(
                    "Access denied."
            );
        }

        return customer;
    }

    // ==========================================
    // 6. IDEMPOTENCY KEY VALIDATION
    // ==========================================

    private String validateIdempotencyKey(
            String idempotencyKey
    ) {

        if (idempotencyKey == null) {

            throw new IllegalArgumentException(
                    "Idempotency key is required."
            );
        }

        String normalized =
                idempotencyKey.trim()
                        .toLowerCase(Locale.ROOT);

        if (!normalized.matches(UUID_PATTERN)) {

            throw new IllegalArgumentException(
                    "Invalid idempotency key."
            );
        }

        return normalized;
    }

    // ==========================================
    // 7. RECOVERED TRANSFER VALIDATION
    // ==========================================

    private void validateRecoveredTransfer(
            MoneyTransfer transfer,
            Long customerId
    ) {

        if (transfer == null
                || !Objects.equals(
                        transfer.getInitiatedBy(),
                        customerId
                )) {

            throw new SecurityException(
                    "Access denied."
            );
        }

        if (transfer.getId() == null
                || transfer.getId() <= 0
                || transfer.getSenderAccountId() == null
                || transfer.getReceiverAccountId() == null
                || transfer.getSenderAccountId() <= 0
                || transfer.getReceiverAccountId() <= 0
                || Objects.equals(
                        transfer.getSenderAccountId(),
                        transfer.getReceiverAccountId()
                )
                || transfer.getAmount() == null
                || transfer.getAmount().signum() <= 0
                || transfer.getAmount().scale() > 2
                || transfer.getAmount().compareTo(
                        new BigDecimal("1000000.00")
                ) > 0
                || !"INR".equals(transfer.getCurrency())
                || transfer.getTransferType() == null
                || transfer.getTransferStatus() == null
                || !"COMPLETED".equals(
                        transfer.getTransferStatus().name()
                )
                || transfer.getTransferReference() == null
                || !transfer.getTransferReference()
                        .matches("NEXA-TRF-[A-F0-9]{32}")
                || transfer.getSenderTransactionId() == null
                || transfer.getSenderTransactionId() <= 0
                || transfer.getReceiverTransactionId() == null
                || transfer.getReceiverTransactionId() <= 0
                || Objects.equals(
                        transfer.getSenderTransactionId(),
                        transfer.getReceiverTransactionId()
                )
                || transfer.getCreatedAt() == null) {

            throw new IllegalStateException(
                    "Transfer receipt validation failed."
            );
        }
    }

    // ==========================================
    // 8. RECOVERED TRANSFER RECEIPT DTO
    // ==========================================

    public record RecoveredTransfer(

            Long transferId,

            String transferReference,

            Long senderAccountId,

            String senderMaskedAccountNumber,

            String senderAccountType,

            String receiverMaskedAccountNumber,

            String receiverAccountType,

            BigDecimal amount,

            String currency,

            String transferType,

            String transferStatus,

            Long senderTransactionId,

            String description,

            LocalDateTime createdAt,

            boolean duplicateRequest

    ) {

        @Override
        public String toString() {

            return "RecoveredTransfer[REDACTED]";
        }
    }

    // ==========================================
    // 9. RECOVERY RESPONSE DTO
    // ==========================================

    public record RecoveryResponse(

            boolean success,

            boolean found,

            String recoveryStatus,

            String message,

            RecoveredTransfer transfer

    ) {

        @Override
        public String toString() {

            return "RecoveryResponse[REDACTED]";
        }
    }

    // ==========================================
    // END OF TRANSFER RECOVERY SERVICE
    // NEXA BANK
    // ==========================================

}

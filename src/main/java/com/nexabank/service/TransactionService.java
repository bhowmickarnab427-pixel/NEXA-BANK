package com.nexabank.service;

import com.nexabank.event.TransactionCompletedEvent;

import com.nexabank.model.BankAccount;
import com.nexabank.model.Transaction;
import com.nexabank.model.Transaction.TransactionType;
import com.nexabank.model.User;

import com.nexabank.repository.BankAccountRepository;
import com.nexabank.repository.TransactionRepository;
import com.nexabank.repository.UserRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.ApplicationEventPublisher;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;


/* ==========================================
   NEXA BANK - TRANSACTION SERVICE
========================================== */

@Service
public class TransactionService {

    private static final Logger logger =
            LoggerFactory.getLogger(
                    TransactionService.class
            );

    private final TransactionRepository
            transactionRepository;

    private final BankAccountRepository
            bankAccountRepository;

    private final UserRepository
            userRepository;

    private final ApplicationEventPublisher
            eventPublisher;

    private static final BigDecimal MAX_TRANSACTION_AMOUNT =
            new BigDecimal("1000000.00");

    private static final int MAX_PAGE_SIZE = 100;


    /* ==========================================
       CONSTRUCTOR
    ========================================== */

    public TransactionService(

            TransactionRepository transactionRepository,

            BankAccountRepository bankAccountRepository,

            UserRepository userRepository,

            ApplicationEventPublisher eventPublisher

    ) {

        this.transactionRepository =
                transactionRepository;

        this.bankAccountRepository =
                bankAccountRepository;

        this.userRepository =
                userRepository;

        this.eventPublisher =
                eventPublisher;

    }


    /* ==========================================
       DEPOSIT MONEY
    ========================================== */

    @Transactional
    public TransactionResponse deposit(

            Long accountId,

            BigDecimal amount,

            String idempotencyKey,

            String description

    ) {

        return processTransaction(

                accountId,

                amount,

                idempotencyKey,

                description,

                TransactionType.DEPOSIT

        );

    }


    /* ==========================================
       WITHDRAW MONEY
    ========================================== */

    @Transactional
    public TransactionResponse withdraw(

            Long accountId,

            BigDecimal amount,

            String idempotencyKey,

            String description

    ) {

        return processTransaction(

                accountId,

                amount,

                idempotencyKey,

                description,

                TransactionType.WITHDRAWAL

        );

    }


    /* ==========================================
       CORE TRANSACTION PROCESSING
    ========================================== */

    private TransactionResponse processTransaction(

            Long accountId,

            BigDecimal amount,

            String idempotencyKey,

            String description,

            TransactionType transactionType

    ) {

        validateAccountId(accountId);

        amount = validateAmount(amount);

        idempotencyKey = validateIdempotencyKey(
                idempotencyKey
        );

        description = normalizeDescription(
                description
        );

        User user = getAuthenticatedUser(true);


        /* ======================================
           ACCOUNT OWNERSHIP AND LOCKING
        ====================================== */

        BankAccount account = bankAccountRepository

                .findOwnedAccountForUpdate(

                        accountId,

                        user.getId()

                )

                .orElseThrow(() ->

                        new IllegalArgumentException(
                                "Account not found."
                        )

                );


        /* ======================================
           DUPLICATE TRANSACTION PREVENTION
        ====================================== */

        Optional<Transaction> existingTransaction =

                transactionRepository

                        .findByAccount_IdAndIdempotencyKey(

                                accountId,

                                idempotencyKey

                        );

        if (existingTransaction.isPresent()) {

            Transaction existing =
                    existingTransaction.get();

            boolean sameType =

                    existing.getTransactionType()
                            == transactionType;

            boolean sameAmount =

                    existing.getAmount()
                            .compareTo(amount) == 0;

            boolean sameDescription =

                    Objects.equals(

                            existing.getDescription(),

                            description

                    );

            if (

                    !sameType ||

                    !sameAmount ||

                    !sameDescription

            ) {

                throw new IllegalStateException(

                        "Idempotency key already used for a different transaction."

                );

            }

            /*
             * Return the original transaction.
             *
             * Do not update account balance again.
             * Do not create another transaction record.
             * Do not publish another email event.
             */

            return toResponse(existing, true);

        }


        /* ======================================
           ACCOUNT STATUS VALIDATION
        ====================================== */

        if (!account.canPerformTransaction()) {

            throw new IllegalStateException(

                    "Transactions are not allowed for this account."

            );

        }

        if (!"INR".equals(account.getCurrency())) {

            throw new IllegalStateException(

                    "Unsupported account currency."

            );

        }

        BigDecimal previousBalance =
                account.getBalance();

        if (

                previousBalance == null ||

                previousBalance.signum() < 0

        ) {

            throw new IllegalStateException(

                    "Invalid account balance."

            );

        }


        /* ======================================
           DEPOSIT PROCESSING
        ====================================== */

        if (transactionType == TransactionType.DEPOSIT) {

            account.deposit(amount);

        }


        /* ======================================
           WITHDRAWAL PROCESSING
        ====================================== */

        else if (

                transactionType == TransactionType.WITHDRAWAL

        ) {

            if (previousBalance.compareTo(amount) < 0) {

                throw new IllegalStateException(

                        "Insufficient account balance."

                );

            }

            account.withdraw(amount);

        } else {

            throw new IllegalArgumentException(

                    "Unsupported transaction type."

            );

        }


        /* ======================================
           UPDATED ACCOUNT BALANCE
        ====================================== */

        BigDecimal updatedBalance =
                account.getBalance();

        String reference =
                generateTransactionReference();


        /* ======================================
           CREATE TRANSACTION RECORD
        ====================================== */

        Transaction transaction = new Transaction(

                account,

                reference,

                idempotencyKey,

                transactionType,

                amount,

                previousBalance,

                updatedBalance,

                description

        );


        /* ======================================
           SAVE TRANSACTION
        ====================================== */

        Transaction savedTransaction =

                transactionRepository.saveAndFlush(

                        transaction

                );


        /* ======================================
           CREATE TRANSACTION RESPONSE
        ====================================== */

        TransactionResponse response =

                toResponse(

                        savedTransaction,

                        false

                );


        /* ======================================
           PUBLISH AUTOMATIC EMAIL EVENT
        ====================================== */

        /*
         * Publish the event inside the active
         * database transaction.
         *
         * TransactionEmailListener executes
         * only after a successful commit.
         *
         * If the transaction rolls back,
         * the success email is not sent.
         */

        publishTransactionCompletedEvent(

                user,

                response

        );

        return response;

    }


    /* ==========================================
       AUTOMATIC TRANSACTION EMAIL EVENT
    ========================================== */

    private void publishTransactionCompletedEvent(

            User user,

            TransactionResponse transaction

    ) {

        try {

            if (transaction.duplicateRequest()) {

                return;

            }

            if (!"COMPLETED".equals(

                    transaction.transactionStatus()

            )) {

                return;

            }

            if (!user.isEmailVerified()) {

                logger.warn(

                        "Transaction notification skipped because email is not verified."

                );

                return;

            }


            TransactionCompletedEvent event =

                    new TransactionCompletedEvent(

                            transaction.id(),

                            transaction.accountId(),

                            user.getEmail(),

                            user.getFullName(),

                            transaction.maskedAccountNumber(),

                            transaction.accountType(),

                            transaction.transactionReference(),

                            transaction.transactionType(),

                            transaction.amount(),

                            transaction.previousBalance(),

                            transaction.updatedBalance(),

                            transaction.currency(),

                            transaction.transactionStatus(),

                            transaction.createdAt()

                    );


            eventPublisher.publishEvent(event);


            logger.debug(

                    "Transaction notification event published. Type: {}",

                    transaction.transactionType()

            );

        } catch (RuntimeException exception) {

            /*
             * Notification preparation failure
             * must not intentionally reverse
             * a valid financial transaction.
             *
             * Do not expose customer email,
             * credentials or financial details.
             */

            logger.error(

                    "Unable to publish transaction notification. Type: {}, Error: {}",

                    transaction.transactionType(),

                    exception.getClass().getSimpleName()

            );

        }

    }


    /* ==========================================
       GET USER TRANSACTION HISTORY
    ========================================== */

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getMyTransactions(

            int page,

            int size

    ) {

        User user = getAuthenticatedUser(false);

        PageRequest pageable = createPageRequest(

                page,

                size

        );

        return transactionRepository

                .findByAccount_User_IdOrderByCreatedAtDescIdDesc(

                        user.getId(),

                        pageable

                )

                .map(transaction ->

                        toResponse(transaction, false)

                );

    }


    /* ==========================================
       GET ACCOUNT TRANSACTION HISTORY
    ========================================== */

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getAccountTransactions(

            Long accountId,

            int page,

            int size

    ) {

        validateAccountId(accountId);

        User user = getAuthenticatedUser(false);

        bankAccountRepository

                .findByIdAndUser_Id(

                        accountId,

                        user.getId()

                )

                .orElseThrow(() ->

                        new IllegalArgumentException(

                                "Account not found."

                        )

                );

        return transactionRepository

                .findByAccount_IdAndAccount_User_IdOrderByCreatedAtDescIdDesc(

                        accountId,

                        user.getId(),

                        createPageRequest(page, size)

                )

                .map(transaction ->

                        toResponse(transaction, false)

                );

    }


    /* ==========================================
       GET TRANSACTION DETAILS
    ========================================== */

    @Transactional(readOnly = true)
    public TransactionResponse getTransactionDetails(

            Long transactionId

    ) {

        if (

                transactionId == null ||

                transactionId <= 0

        ) {

            throw new IllegalArgumentException(

                    "Invalid transaction ID."

            );

        }

        User user = getAuthenticatedUser(false);

        Transaction transaction = transactionRepository

                .findByIdAndAccount_User_Id(

                        transactionId,

                        user.getId()

                )

                .orElseThrow(() ->

                        new IllegalArgumentException(

                                "Transaction not found."

                        )

                );

        return toResponse(transaction, false);

    }


    /* ==========================================
       SEARCH BY TRANSACTION REFERENCE
    ========================================== */

    @Transactional(readOnly = true)
    public TransactionResponse getTransactionByReference(

            String reference

    ) {

        if (

                reference == null ||

                reference.isBlank() ||

                reference.length() > 50

        ) {

            throw new IllegalArgumentException(

                    "Invalid transaction reference."

            );

        }

        User user = getAuthenticatedUser(false);

        Transaction transaction = transactionRepository

                .findByTransactionReferenceAndAccount_User_Id(

                        reference.trim(),

                        user.getId()

                )

                .orElseThrow(() ->

                        new IllegalArgumentException(

                                "Transaction not found."

                        )

                );

        return toResponse(transaction, false);

    }


    /* ==========================================
       FILTER TRANSACTIONS BY TYPE
    ========================================== */

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactionsByType(

            TransactionType transactionType,

            int page,

            int size

    ) {

        if (transactionType == null) {

            throw new IllegalArgumentException(

                    "Transaction type is required."

            );

        }

        User user = getAuthenticatedUser(false);

        return transactionRepository

                .findByAccount_User_IdAndTransactionTypeOrderByCreatedAtDescIdDesc(

                        user.getId(),

                        transactionType,

                        createPageRequest(page, size)

                )

                .map(transaction ->

                        toResponse(transaction, false)

                );

    }


    /* ==========================================
       FILTER TRANSACTIONS BY DATE
    ========================================== */

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactionsByDate(

            LocalDateTime startDate,

            LocalDateTime endDate,

            int page,

            int size

    ) {

        validateDateRange(

                startDate,

                endDate

        );

        User user = getAuthenticatedUser(false);

        return transactionRepository

                .findTransactionsByDateRange(

                        user.getId(),

                        startDate,

                        endDate,

                        createPageRequest(page, size)

                )

                .map(transaction ->

                        toResponse(transaction, false)

                );

    }


    /* ==========================================
       TRANSACTION SUMMARY
    ========================================== */

    @Transactional(readOnly = true)
    public TransactionSummary getTransactionSummary() {

        User user = getAuthenticatedUser(false);

        Long userId = user.getId();

        BigDecimal totalDeposits =

                transactionRepository.calculateTotalAmount(

                        userId,

                        TransactionType.DEPOSIT

                );

        BigDecimal totalWithdrawals =

                transactionRepository.calculateTotalAmount(

                        userId,

                        TransactionType.WITHDRAWAL

                );

        long totalTransactions =

                transactionRepository.countByAccount_User_Id(

                        userId

                );

        long depositCount =

                transactionRepository

                        .countByAccount_User_IdAndTransactionType(

                                userId,

                                TransactionType.DEPOSIT

                        );

        long withdrawalCount =

                transactionRepository

                        .countByAccount_User_IdAndTransactionType(

                                userId,

                                TransactionType.WITHDRAWAL

                        );

        return new TransactionSummary(

                totalDeposits,

                totalWithdrawals,

                totalDeposits.subtract(totalWithdrawals),

                totalTransactions,

                depositCount,

                withdrawalCount,

                "INR"

        );

    }


    /* ==========================================
       PERIOD BASED ANALYTICS
    ========================================== */

    @Transactional(readOnly = true)
    public PeriodSummary getPeriodSummary(

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        validateDateRange(

                startDate,

                endDate

        );

        User user = getAuthenticatedUser(false);

        BigDecimal deposits =

                transactionRepository

                        .calculateTotalAmountByPeriod(

                                user.getId(),

                                TransactionType.DEPOSIT,

                                startDate,

                                endDate

                        );

        BigDecimal withdrawals =

                transactionRepository

                        .calculateTotalAmountByPeriod(

                                user.getId(),

                                TransactionType.WITHDRAWAL,

                                startDate,

                                endDate

                        );

        return new PeriodSummary(

                startDate,

                endDate,

                deposits,

                withdrawals,

                deposits.subtract(withdrawals),

                "INR"

        );

    }


    /* ==========================================
       AUTHENTICATED USER VALIDATION
    ========================================== */

    private User getAuthenticatedUser(boolean lockUser) {

        Authentication authentication =

                SecurityContextHolder

                        .getContext()

                        .getAuthentication();

        if (

                authentication == null ||

                !authentication.isAuthenticated()

        ) {

            throw new AccessDeniedException(

                    "Authentication required."

            );

        }

        String email = authentication.getName();

        if (

                email == null ||

                !email.contains("@") ||

                email.length() > 254

        ) {

            throw new AccessDeniedException(

                    "Invalid authentication."

            );

        }

        email = email.trim()

                .toLowerCase(Locale.ROOT);

        List<User> users;

        if (lockUser) {

            users = userRepository

                    .findByEmailForUpdate(email);

        } else {

            users = userRepository

                    .findByEmailIgnoreCase(email);

        }

        if (users.size() != 1) {

            throw new AccessDeniedException(

                    "Account unavailable."

            );

        }

        User user = users.get(0);

        if (

                !user.canLogin() ||

                user.getRole() == null

        ) {

            throw new AccessDeniedException(

                    "Account unavailable."

            );

        }

        String expectedRole =

                "ROLE_" + user.getRole().name();

        long roleCount = authentication

                .getAuthorities()

                .stream()

                .filter(authority ->

                        authority.getAuthority()

                                .startsWith("ROLE_")

                )

                .count();

        boolean validRole = authentication

                .getAuthorities()

                .stream()

                .anyMatch(authority ->

                        expectedRole.equals(

                                authority.getAuthority()

                        )

                );

        if (roleCount != 1 || !validRole) {

            throw new AccessDeniedException(

                    "Invalid account permissions."

            );

        }

        return user;

    }


    /* ==========================================
       ACCOUNT ID VALIDATION
    ========================================== */

    private void validateAccountId(Long accountId) {

        if (

                accountId == null ||

                accountId <= 0

        ) {

            throw new IllegalArgumentException(

                    "Invalid account ID."

            );

        }

    }


    /* ==========================================
       TRANSACTION AMOUNT VALIDATION
    ========================================== */

    private BigDecimal validateAmount(BigDecimal amount) {

        if (

                amount == null ||

                amount.signum() <= 0

        ) {

            throw new IllegalArgumentException(

                    "Amount must be greater than zero."

            );

        }

        if (amount.scale() > 2) {

            throw new IllegalArgumentException(

                    "Maximum two decimal places are allowed."

            );

        }

        if (

                amount.compareTo(MAX_TRANSACTION_AMOUNT) > 0

        ) {

            throw new IllegalArgumentException(

                    "Maximum transaction amount is INR 1000000."

            );

        }

        return amount.setScale(

                2,

                RoundingMode.UNNECESSARY

        );

    }


    /* ==========================================
       IDEMPOTENCY KEY VALIDATION
    ========================================== */

    private String validateIdempotencyKey(String key) {

        if (

                key == null ||

                !key.matches(

                        "^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-" +

                        "[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-" +

                        "[a-fA-F0-9]{12}$"

                )

        ) {

            throw new IllegalArgumentException(

                    "Valid transaction request ID is required."

            );

        }

        return key.toLowerCase(Locale.ROOT);

    }


    /* ==========================================
       DESCRIPTION VALIDATION
    ========================================== */

    private String normalizeDescription(

            String description

    ) {

        if (

                description == null ||

                description.isBlank()

        ) {

            return null;

        }

        description = description.trim();

        if (description.length() > 255) {

            throw new IllegalArgumentException(

                    "Description cannot exceed 255 characters."

            );

        }

        return description;

    }


    /* ==========================================
       PAGINATION VALIDATION
    ========================================== */

    private PageRequest createPageRequest(

            int page,

            int size

    ) {

        if (page < 0 || page > 10000) {

            throw new IllegalArgumentException(

                    "Invalid page number."

            );

        }

        if (size < 1 || size > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(

                    "Page size must be between 1 and 100."

            );

        }

        return PageRequest.of(page, size);

    }


    /* ==========================================
       DATE RANGE VALIDATION
    ========================================== */

    private void validateDateRange(

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        if (

                startDate == null ||

                endDate == null ||

                !startDate.isBefore(endDate)

        ) {

            throw new IllegalArgumentException(

                    "Invalid transaction date range."

            );

        }

    }


    /* ==========================================
       GENERATE UNIQUE TRANSACTION REFERENCE
    ========================================== */

    private String generateTransactionReference() {

        for (int attempt = 0; attempt < 10; attempt++) {

            String reference = "NEXA-" +

                    UUID.randomUUID()

                            .toString()

                            .replace("-", "")

                            .toUpperCase(Locale.ROOT);

            if (

                    !transactionRepository

                            .existsByTransactionReference(reference)

            ) {

                return reference;

            }

        }

        throw new IllegalStateException(

                "Unable to generate transaction reference."

        );

    }


    /* ==========================================
       CONVERT ENTITY TO SAFE RESPONSE
    ========================================== */

    private TransactionResponse toResponse(

            Transaction transaction,

            boolean duplicateRequest

    ) {

        BankAccount account = transaction.getAccount();

        return new TransactionResponse(

                transaction.getId(),

                account.getId(),

                account.getMaskedAccountNumber(),

                account.getAccountType().name(),

                transaction.getTransactionReference(),

                transaction.getTransactionType().name(),

                transaction.getAmount(),

                transaction.getPreviousBalance(),

                transaction.getUpdatedBalance(),

                transaction.getCurrency(),

                transaction.getDescription(),

                transaction.getTransactionStatus().name(),

                transaction.getCreatedAt(),

                duplicateRequest

        );

    }


    /* ==========================================
       TRANSACTION RESPONSE RECORD
    ========================================== */

    public record TransactionResponse(

            Long id,

            Long accountId,

            String maskedAccountNumber,

            String accountType,

            String transactionReference,

            String transactionType,

            BigDecimal amount,

            BigDecimal previousBalance,

            BigDecimal updatedBalance,

            String currency,

            String description,

            String transactionStatus,

            LocalDateTime createdAt,

            boolean duplicateRequest

    ) {
    }


    /* ==========================================
       TRANSACTION SUMMARY RECORD
    ========================================== */

    public record TransactionSummary(

            BigDecimal totalDeposits,

            BigDecimal totalWithdrawals,

            BigDecimal netCashFlow,

            long totalTransactions,

            long depositCount,

            long withdrawalCount,

            String currency

    ) {
    }


    /* ==========================================
       PERIOD SUMMARY RECORD
    ========================================== */

    public record PeriodSummary(

            LocalDateTime startDate,

            LocalDateTime endDate,

            BigDecimal totalDeposits,

            BigDecimal totalWithdrawals,

            BigDecimal netCashFlow,

            String currency

    ) {
    }

}

/* ==========================================
   END OF TRANSACTION SERVICE
========================================== */

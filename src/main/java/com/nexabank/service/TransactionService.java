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
import org.springframework.transaction.annotation.Isolation;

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
import java.util.ArrayList;

/* ==========================================
   NEXA BANK - TRANSACTION SERVICE
   PHASE 26 - MONEY TRANSFER INTEGRATION
========================================== */

@Service
public class TransactionService {

    private static final Logger logger =
            LoggerFactory.getLogger(TransactionService.class);

    private final TransactionRepository transactionRepository;
    private final BankAccountRepository bankAccountRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    private static final BigDecimal MAX_TRANSACTION_AMOUNT =
            new BigDecimal("1000000.00");

    private static final BigDecimal ZERO =
            new BigDecimal("0.00");

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_STATEMENT_ROWS = 5000;
    private static final int MAX_STATEMENT_DAYS = 366;

    // ==========================================
    // 1. CONSTRUCTOR
    // ==========================================

    public TransactionService(
            TransactionRepository transactionRepository,
            BankAccountRepository bankAccountRepository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.transactionRepository = transactionRepository;
        this.bankAccountRepository = bankAccountRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    // ==========================================
    // 2. DEPOSIT MONEY
    // ==========================================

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

    // ==========================================
    // 3. WITHDRAW MONEY
    // ==========================================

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

    // ==========================================
    // 4. CORE DEPOSIT AND WITHDRAWAL PROCESSING
    // ==========================================

    private TransactionResponse processTransaction(
            Long accountId,
            BigDecimal amount,
            String idempotencyKey,
            String description,
            TransactionType transactionType
    ) {

        // Transfers must use a separate atomic transfer service.

        if (transactionType != TransactionType.DEPOSIT
                && transactionType != TransactionType.WITHDRAWAL) {

            throw new IllegalArgumentException(
                    "Unsupported transaction operation."
            );
        }

        validateAccountId(accountId);

        amount = validateAmount(amount);

        idempotencyKey =
                validateIdempotencyKey(idempotencyKey);

        description =
                normalizeDescription(description);

        User user = getAuthenticatedUser(true);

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

        // Duplicate transaction protection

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

            if (!sameType
                    || !sameAmount
                    || !sameDescription) {

                throw new IllegalStateException(
                        "Idempotency key already used for a different transaction."
                );
            }

            return toResponse(existing, true);
        }

        // Account status validation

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
                validateStoredMoney(account.getBalance());

        // Deposit processing

        if (transactionType == TransactionType.DEPOSIT) {

            BigDecimal expectedBalance =
                    previousBalance.add(amount);

            validateAccountBalanceLimit(expectedBalance);

            account.deposit(amount);

        } else {

            if (previousBalance.compareTo(amount) < 0) {

                throw new IllegalStateException(
                        "Insufficient account balance."
                );
            }

            account.withdraw(amount);
        }

        BigDecimal updatedBalance =
                validateStoredMoney(account.getBalance());

        validateAccountBalanceLimit(updatedBalance);

        String reference =
                generateTransactionReference();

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

        Transaction savedTransaction =
                transactionRepository.saveAndFlush(
                        transaction
                );

        TransactionResponse response =
                toResponse(savedTransaction, false);

        publishTransactionCompletedEvent(
                user,
                response
        );

        return response;
    }

    // ==========================================
    // 5. AUTOMATIC TRANSACTION EMAIL EVENT
    // ==========================================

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

            // Transfer notifications will be handled
            // separately by the Money Transfer Service.

            if (!"DEPOSIT".equals(transaction.transactionType())
                    && !"WITHDRAWAL".equals(
                            transaction.transactionType()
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

            logger.error(
                    "Unable to publish transaction notification. Type: {}, Error: {}",
                    transaction.transactionType(),
                    exception.getClass().getSimpleName()
            );
        }
    }

    // ==========================================
    // 6. GET USER TRANSACTION HISTORY
    // ==========================================

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getMyTransactions(
            int page,
            int size
    ) {

        User user = getAuthenticatedUser(false);

        PageRequest pageable =
                createPageRequest(page, size);

        return transactionRepository
                .findByAccount_User_IdOrderByCreatedAtDescIdDesc(
                        user.getId(),
                        pageable
                )
                .map(transaction ->
                        toResponse(transaction, false)
                );
    }

    // ==========================================
    // 7. GET ACCOUNT TRANSACTION HISTORY
    // ==========================================

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getAccountTransactions(
            Long accountId,
            int page,
            int size
    ) {

        validateAccountId(accountId);

        User user = getAuthenticatedUser(false);

        requireOwnedAccount(
                accountId,
                user.getId()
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

    // ==========================================
    // 8. GET TRANSACTION DETAILS
    // ==========================================

    @Transactional(readOnly = true)
    public TransactionResponse getTransactionDetails(
            Long transactionId
    ) {

        if (transactionId == null || transactionId <= 0) {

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

    // ==========================================
    // 9. SEARCH BY TRANSACTION REFERENCE
    // ==========================================

    @Transactional(readOnly = true)
    public TransactionResponse getTransactionByReference(
            String reference
    ) {

        if (reference == null
                || reference.isBlank()
                || reference.length() > 50) {

            throw new IllegalArgumentException(
                    "Invalid transaction reference."
            );
        }

        User user = getAuthenticatedUser(false);

        Transaction transaction = transactionRepository
                .findByTransactionReferenceAndAccount_User_Id(
                        reference.trim().toUpperCase(Locale.ROOT),
                        user.getId()
                )
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Transaction not found."
                        )
                );

        return toResponse(transaction, false);
    }

    // ==========================================
    // 10. FILTER TRANSACTIONS BY TYPE
    // ==========================================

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

        validateOptionalTransactionType(transactionType);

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

    // ==========================================
    // 11. FILTER TRANSACTIONS BY DATE
    // ==========================================

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactionsByDate(
            LocalDateTime startDate,
            LocalDateTime endDate,
            int page,
            int size
    ) {

        validateDateRange(startDate, endDate);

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

    // ==========================================
    // 12. COMPLETE TRANSACTION SUMMARY
    // ==========================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public TransactionSummary getTransactionSummary() {

        User user = getAuthenticatedUser(false);

        return calculateFilteredSummary(
                user.getId(),
                null,
                null,
                null,
                null,
                null
        );
    }

    // ==========================================
    // 13. PERIOD BASED ANALYTICS
    // ==========================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public PeriodSummary getPeriodSummary(
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {

        validateDateRange(startDate, endDate);

        User user = getAuthenticatedUser(false);

        TransactionSummary summary =
                calculateFilteredSummary(
                        user.getId(),
                        null,
                        null,
                        startDate,
                        endDate,
                        null
                );

        return new PeriodSummary(
                startDate,
                endDate,
                summary.totalDeposits(),
                summary.totalWithdrawals(),
                summary.netCashFlow(),
                "INR",
                summary.totalTransferIn(),
                summary.totalTransferOut(),
                summary.totalCredits(),
                summary.totalDebits()
        );
    }

    // ==========================================
    // 14. COMBINED TRANSACTION FILTER
    // ==========================================

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getFilteredTransactions(
            Long accountId,
            TransactionType transactionType,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String reference,
            int page,
            int size
    ) {

        User user = getAuthenticatedUser(false);

        validateOptionalDateRange(
                startDate,
                endDate
        );

        validateOptionalTransactionType(
                transactionType
        );

        String normalizedReference =
                normalizeReference(reference);

        if (accountId != null) {

            requireOwnedAccount(
                    accountId,
                    user.getId()
            );
        }

        return transactionRepository
                .findFilteredTransactions(
                        user.getId(),
                        accountId,
                        transactionType,
                        startDate,
                        endDate,
                        normalizedReference,
                        createPageRequest(page, size)
                )
                .map(transaction ->
                        toResponse(transaction, false)
                );
    }

    // ==========================================
    // 15. ACCOUNT WISE DATE RANGE HISTORY
    // ==========================================

    @Transactional(readOnly = true)
    public Page<TransactionResponse>
    getAccountTransactionsByDateRange(
            Long accountId,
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

        requireOwnedAccount(
                accountId,
                user.getId()
        );

        return transactionRepository
                .findAccountTransactionsByDateRange(
                        user.getId(),
                        accountId,
                        startDate,
                        endDate,
                        createPageRequest(page, size)
                )
                .map(transaction ->
                        toResponse(transaction, false)
                );
    }

    // ==========================================
    // 16. FILTERED TRANSACTION SUMMARY
    // ==========================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public TransactionSummary getFilteredTransactionSummary(
            Long accountId,
            TransactionType transactionType,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String reference
    ) {

        User user = getAuthenticatedUser(false);

        validateOptionalDateRange(
                startDate,
                endDate
        );

        validateOptionalTransactionType(
                transactionType
        );

        String normalizedReference =
                normalizeReference(reference);

        if (accountId != null) {

            requireOwnedAccount(
                    accountId,
                    user.getId()
            );
        }

        return calculateFilteredSummary(
                user.getId(),
                accountId,
                transactionType,
                startDate,
                endDate,
                normalizedReference
        );
    }

    // ==========================================
    // 17. FILTERED SUMMARY CALCULATION
    // ALL FOUR TRANSACTION TYPES
    // ==========================================

    private TransactionSummary calculateFilteredSummary(
            Long userId,
            Long accountId,
            TransactionType transactionType,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String reference
    ) {

        BigDecimal deposits = ZERO;
        BigDecimal withdrawals = ZERO;

        BigDecimal transferIn = ZERO;
        BigDecimal transferOut = ZERO;

        long depositCount = 0;
        long withdrawalCount = 0;

        long transferInCount = 0;
        long transferOutCount = 0;

        // Deposit totals

        if (transactionType == null
                || transactionType == TransactionType.DEPOSIT) {

            deposits = calculateTypeTotal(
                    userId,
                    accountId,
                    TransactionType.DEPOSIT,
                    startDate,
                    endDate,
                    reference
            );

            depositCount = calculateTypeCount(
                    userId,
                    accountId,
                    TransactionType.DEPOSIT,
                    startDate,
                    endDate,
                    reference
            );
        }

        // Withdrawal totals

        if (transactionType == null
                || transactionType == TransactionType.WITHDRAWAL) {

            withdrawals = calculateTypeTotal(
                    userId,
                    accountId,
                    TransactionType.WITHDRAWAL,
                    startDate,
                    endDate,
                    reference
            );

            withdrawalCount = calculateTypeCount(
                    userId,
                    accountId,
                    TransactionType.WITHDRAWAL,
                    startDate,
                    endDate,
                    reference
            );
        }

        // Incoming transfer totals

        if (transactionType == null
                || transactionType == TransactionType.TRANSFER_IN) {

            transferIn = calculateTypeTotal(
                    userId,
                    accountId,
                    TransactionType.TRANSFER_IN,
                    startDate,
                    endDate,
                    reference
            );

            transferInCount = calculateTypeCount(
                    userId,
                    accountId,
                    TransactionType.TRANSFER_IN,
                    startDate,
                    endDate,
                    reference
            );
        }

        // Outgoing transfer totals

        if (transactionType == null
                || transactionType == TransactionType.TRANSFER_OUT) {

            transferOut = calculateTypeTotal(
                    userId,
                    accountId,
                    TransactionType.TRANSFER_OUT,
                    startDate,
                    endDate,
                    reference
            );

            transferOutCount = calculateTypeCount(
                    userId,
                    accountId,
                    TransactionType.TRANSFER_OUT,
                    startDate,
                    endDate,
                    reference
            );
        }

        BigDecimal totalCredits =
                deposits.add(transferIn);

        BigDecimal totalDebits =
                withdrawals.add(transferOut);

        BigDecimal netCashFlow =
                totalCredits.subtract(totalDebits);

        long creditCount = Math.addExact(
                depositCount,
                transferInCount
        );

        long debitCount = Math.addExact(
                withdrawalCount,
                transferOutCount
        );

        long transferCount = Math.addExact(
                transferInCount,
                transferOutCount
        );

        long totalTransactions =
                transactionRepository.countFilteredTransactions(
                        userId,
                        accountId,
                        transactionType,
                        startDate,
                        endDate,
                        reference
                );

        long calculatedTotal = Math.addExact(
                creditCount,
                debitCount
        );

        if (depositCount < 0
                || withdrawalCount < 0
                || transferInCount < 0
                || transferOutCount < 0
                || totalTransactions != calculatedTotal) {

            throw new IllegalStateException(
                    "Transaction summary is inconsistent."
            );
        }

        return new TransactionSummary(
                deposits,
                withdrawals,
                netCashFlow,
                totalTransactions,
                depositCount,
                withdrawalCount,
                "INR",
                transferIn,
                transferOut,
                totalCredits,
                totalDebits,
                transferInCount,
                transferOutCount,
                creditCount,
                debitCount,
                transferCount
        );
    }

    // ==========================================
    // 18. CALCULATE INDIVIDUAL TYPE TOTAL
    // ==========================================

    private BigDecimal calculateTypeTotal(
            Long userId,
            Long accountId,
            TransactionType transactionType,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String reference
    ) {

        return validateStoredMoney(
                transactionRepository.calculateFilteredTotalAmount(
                        userId,
                        accountId,
                        transactionType,
                        startDate,
                        endDate,
                        reference
                )
        );
    }

    // ==========================================
    // 19. CALCULATE INDIVIDUAL TYPE COUNT
    // ==========================================

    private long calculateTypeCount(
            Long userId,
            Long accountId,
            TransactionType transactionType,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String reference
    ) {

        long count =
                transactionRepository.countFilteredTransactions(
                        userId,
                        accountId,
                        transactionType,
                        startDate,
                        endDate,
                        reference
                );

        if (count < 0) {

            throw new IllegalStateException(
                    "Invalid transaction count."
            );
        }

        return count;
    }

    // ==========================================
    // 20. COMBINED HISTORY AND SUMMARY
    // SINGLE DATABASE SNAPSHOT
    // ==========================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public TransactionHistoryResponse getTransactionHistory(
            Long accountId,
            TransactionType transactionType,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String reference,
            int page,
            int size
    ) {

        User user = getAuthenticatedUser(false);

        validateOptionalDateRange(
                startDate,
                endDate
        );

        validateOptionalTransactionType(
                transactionType
        );

        String normalizedReference =
                normalizeReference(reference);

        PageRequest pageable =
                createPageRequest(page, size);

        if (accountId != null) {

            requireOwnedAccount(
                    accountId,
                    user.getId()
            );
        }

        Page<TransactionResponse> transactions =
                transactionRepository
                        .findFilteredTransactions(
                                user.getId(),
                                accountId,
                                transactionType,
                                startDate,
                                endDate,
                                normalizedReference,
                                pageable
                        )
                        .map(transaction ->
                                toResponse(transaction, false)
                        );

        TransactionSummary summary =
                calculateFilteredSummary(
                        user.getId(),
                        accountId,
                        transactionType,
                        startDate,
                        endDate,
                        normalizedReference
                );

        if (transactions.getTotalElements()
                != summary.totalTransactions()) {

            throw new IllegalStateException(
                    "Transaction history is inconsistent."
            );
        }

        return new TransactionHistoryResponse(
                List.copyOf(transactions.getContent()),
                summary,
                transactions.getNumber(),
                transactions.getSize(),
                transactions.getTotalElements(),
                transactions.getTotalPages(),
                transactions.isFirst(),
                transactions.isLast()
        );
    }

    // ==========================================
    // 21. GENERATE BANK STATEMENT DATA
    // SUPPORT ALL FOUR TRANSACTION TYPES
    // ==========================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public StatementData getBankStatement(
            Long accountId,
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {

        validateAccountId(accountId);

        validateStatementDateRange(
                startDate,
                endDate
        );

        User user = getAuthenticatedUser(false);

        BankAccount account = requireOwnedAccount(
                accountId,
                user.getId()
        );

        if (!"INR".equals(account.getCurrency())) {

            throw new IllegalStateException(
                    "Unsupported account currency."
            );
        }

        // Statement size protection

        long transactionCount =
                transactionRepository.countStatementTransactions(
                        user.getId(),
                        accountId,
                        startDate,
                        endDate
                );

        if (transactionCount > MAX_STATEMENT_ROWS) {

            throw new IllegalArgumentException(
                    "Statement contains too many transactions. Select a shorter date range."
            );
        }

        if (transactionCount < 0) {

            throw new IllegalStateException(
                    "Invalid statement transaction count."
            );
        }

        // Oldest to newest transactions

        List<Transaction> transactions =
                transactionRepository.findStatementTransactions(
                        user.getId(),
                        accountId,
                        startDate,
                        endDate,
                        PageRequest.of(
                                0,
                                MAX_STATEMENT_ROWS + 1
                        )
                );

        if (transactions.size() > MAX_STATEMENT_ROWS
                || transactions.size() != transactionCount) {

            throw new IllegalStateException(
                    "Statement transaction data is inconsistent."
            );
        }

        BigDecimal openingBalance =
                calculateOpeningBalance(
                        account,
                        user.getId(),
                        startDate
                );

        BigDecimal runningBalance =
                openingBalance;

        BigDecimal totalCredits = ZERO;
        BigDecimal totalDebits = ZERO;

        long creditCount = 0;
        long debitCount = 0;

        List<StatementTransaction> statementTransactions =
                new ArrayList<>(transactions.size());

        // Calculate and verify each ledger entry

        for (Transaction transaction : transactions) {

            validateStatementTransaction(
                    transaction,
                    accountId,
                    user.getId()
            );

            BigDecimal amount =
                    validateStoredMoney(
                            transaction.getAmount()
                    );

            BigDecimal previousBalance =
                    validateStoredMoney(
                            transaction.getPreviousBalance()
                    );

            BigDecimal updatedBalance =
                    validateStoredMoney(
                            transaction.getUpdatedBalance()
                    );

            if (amount.signum() <= 0) {

                throw new IllegalStateException(
                        "Invalid statement transaction amount."
                );
            }

            if (runningBalance.compareTo(previousBalance) != 0) {

                throw new IllegalStateException(
                        "Statement opening or running balance is inconsistent."
                );
            }

            BigDecimal credit = ZERO;
            BigDecimal debit = ZERO;

            // DEPOSIT or TRANSFER_IN

            if (transaction.isCredit()) {

                credit = amount;

                totalCredits =
                        totalCredits.add(amount);

                runningBalance =
                        runningBalance.add(amount);

                creditCount++;

            // WITHDRAWAL or TRANSFER_OUT

            } else if (transaction.isDebit()) {

                debit = amount;

                totalDebits =
                        totalDebits.add(amount);

                runningBalance =
                        runningBalance.subtract(amount);

                debitCount++;

            } else {

                throw new IllegalStateException(
                        "Unsupported statement transaction type."
                );
            }

            if (runningBalance.signum() < 0
                    || runningBalance.compareTo(updatedBalance) != 0) {

                throw new IllegalStateException(
                        "Statement running balance is inconsistent."
                );
            }

            String description =
                    transaction.getDescription();

            if (description == null || description.isBlank()) {

                description = defaultTransactionDescription(
                        transaction.getTransactionType()
                );
            }

            statementTransactions.add(
                    new StatementTransaction(
                            transaction.getTransactionReference(),
                            transaction.getTransactionType().name(),
                            description,
                            credit,
                            debit,
                            previousBalance,
                            runningBalance,
                            transaction.getTransactionStatus().name(),
                            transaction.getCreatedAt()
                    )
            );
        }

        // Independent closing balance verification

        BigDecimal expectedClosingBalance =
                calculateClosingBalance(
                        account,
                        user.getId(),
                        endDate
                );

        if (runningBalance.compareTo(expectedClosingBalance) != 0) {

            throw new IllegalStateException(
                    "Statement closing balance is inconsistent."
            );
        }

        // Independent credit and debit verification

        BigDecimal expectedCredits =
                validateStoredMoney(
                        transactionRepository.calculateStatementCredits(
                                user.getId(),
                                accountId,
                                startDate,
                                endDate
                        )
                );

        BigDecimal expectedDebits =
                validateStoredMoney(
                        transactionRepository.calculateStatementDebits(
                                user.getId(),
                                accountId,
                                startDate,
                                endDate
                        )
                );

        long expectedCreditCount =
                transactionRepository.countStatementCredits(
                        user.getId(),
                        accountId,
                        startDate,
                        endDate
                );

        long expectedDebitCount =
                transactionRepository.countStatementDebits(
                        user.getId(),
                        accountId,
                        startDate,
                        endDate
                );

        if (totalCredits.compareTo(expectedCredits) != 0
                || totalDebits.compareTo(expectedDebits) != 0
                || creditCount != expectedCreditCount
                || debitCount != expectedDebitCount
                || Math.addExact(creditCount, debitCount)
                        != transactionCount) {

            throw new IllegalStateException(
                    "Statement financial totals are inconsistent."
            );
        }

        BigDecimal calculatedClosingBalance =
                openingBalance
                        .add(totalCredits)
                        .subtract(totalDebits);

        if (calculatedClosingBalance.compareTo(
                expectedClosingBalance
        ) != 0) {

            throw new IllegalStateException(
                    "Statement balance verification failed."
            );
        }

        // Return safe statement information

        return new StatementData(
                generateStatementReference(),
                user.getFullName(),
                account.getId(),
                account.getMaskedAccountNumber(),
                account.getAccountType().name(),
                account.getCurrency(),
                startDate,
                endDate,
                openingBalance,
                totalCredits,
                totalDebits,
                expectedClosingBalance,
                transactionCount,
                creditCount,
                debitCount,
                List.copyOf(statementTransactions),
                LocalDateTime.now()
        );
    }

    // ==========================================
    // 22. DEFAULT TRANSACTION DESCRIPTION
    // ==========================================

    private String defaultTransactionDescription(
            TransactionType transactionType
    ) {

        if (transactionType == null) {

            throw new IllegalStateException(
                    "Transaction type is missing."
            );
        }

        return switch (transactionType) {

            case DEPOSIT ->
                    "Deposit Money";

            case WITHDRAWAL ->
                    "Withdrawal Money";

            case TRANSFER_IN ->
                    "Money Received";

            case TRANSFER_OUT ->
                    "Money Transferred";
        };
    }

    // ==========================================
    // 23. CALCULATE OPENING BALANCE
    // ==========================================

    private BigDecimal calculateOpeningBalance(
            BankAccount account,
            Long userId,
            LocalDateTime startDate
    ) {

        Optional<Transaction> previousTransaction =
                transactionRepository
                        .findFirstByAccount_IdAndAccount_User_IdAndCreatedAtLessThanOrderByCreatedAtDescIdDesc(
                                account.getId(),
                                userId,
                                startDate
                        );

        if (previousTransaction.isPresent()) {

            Transaction transaction =
                    previousTransaction.get();

            validateStatementTransaction(
                    transaction,
                    account.getId(),
                    userId
            );

            return validateStoredMoney(
                    transaction.getUpdatedBalance()
            );
        }

        return calculateInitialBalance(
                account,
                userId
        );
    }

    // ==========================================
    // 24. CALCULATE CLOSING BALANCE
    // ==========================================

    private BigDecimal calculateClosingBalance(
            BankAccount account,
            Long userId,
            LocalDateTime endDate
    ) {

        List<Transaction> previousTransactions =
                transactionRepository
                        .findTransactionsBeforeStatementEnd(
                                userId,
                                account.getId(),
                                endDate,
                                PageRequest.of(0, 1)
                        );

        if (!previousTransactions.isEmpty()) {

            Transaction transaction =
                    previousTransactions.get(0);

            validateStatementTransaction(
                    transaction,
                    account.getId(),
                    userId
            );

            return validateStoredMoney(
                    transaction.getUpdatedBalance()
            );
        }

        return calculateInitialBalance(
                account,
                userId
        );
    }

    // ==========================================
    // 25. CALCULATE INITIAL ACCOUNT BALANCE
    // ==========================================

    private BigDecimal calculateInitialBalance(
            BankAccount account,
            Long userId
    ) {

        Optional<Transaction> firstTransaction =
                transactionRepository
                        .findFirstByAccount_IdAndAccount_User_IdOrderByCreatedAtAscIdAsc(
                                account.getId(),
                                userId
                        );

        if (firstTransaction.isPresent()) {

            Transaction transaction =
                    firstTransaction.get();

            validateStatementTransaction(
                    transaction,
                    account.getId(),
                    userId
            );

            BigDecimal initialBalance =
                    validateStoredMoney(
                            transaction.getPreviousBalance()
                    );

            if (initialBalance.signum() != 0) {

                throw new IllegalStateException(
                        "Initial account balance cannot be verified."
                );
            }

            return initialBalance;
        }

        BigDecimal currentBalance =
                validateStoredMoney(
                        account.getBalance()
                );

        if (currentBalance.signum() != 0) {

            throw new IllegalStateException(
                    "Account balance exists without transaction history."
            );
        }

        return ZERO;
    }

    // ==========================================
    // 26. STATEMENT TRANSACTION VALIDATION
    // ==========================================

    private void validateStatementTransaction(
            Transaction transaction,
            Long accountId,
            Long userId
    ) {

        if (transaction == null
                || transaction.getAccount() == null
                || !Objects.equals(
                        transaction.getAccount().getId(),
                        accountId
                )
                || transaction.getAccount().getUser() == null
                || !Objects.equals(
                        transaction.getAccount().getUser().getId(),
                        userId
                )) {

            throw new IllegalStateException(
                    "Statement transaction ownership is inconsistent."
            );
        }

        if (!"INR".equals(transaction.getCurrency())
                || transaction.getTransactionStatus() == null
                || !"COMPLETED".equals(
                        transaction.getTransactionStatus().name()
                )
                || transaction.getCreatedAt() == null
                || transaction.getTransactionReference() == null
                || !transaction.getTransactionReference().matches(
                        "^NEXA-[A-F0-9]{32}$"
                )
                || transaction.getTransactionType() == null) {

            throw new IllegalStateException(
                    "Invalid statement transaction record."
            );
        }

        BigDecimal amount =
                validateStoredMoney(
                        transaction.getAmount()
                );

        BigDecimal previous =
                validateStoredMoney(
                        transaction.getPreviousBalance()
                );

        BigDecimal updated =
                validateStoredMoney(
                        transaction.getUpdatedBalance()
                );

        if (amount.signum() <= 0) {

            throw new IllegalStateException(
                    "Invalid stored transaction amount."
            );
        }

        BigDecimal expectedBalance;

        // Deposit and incoming transfer

        if (transaction.isCredit()) {

            expectedBalance =
                    previous.add(amount);

        // Withdrawal and outgoing transfer

        } else if (transaction.isDebit()) {

            expectedBalance =
                    previous.subtract(amount);

        } else {

            throw new IllegalStateException(
                    "Unsupported transaction type."
            );
        }

        if (expectedBalance.signum() < 0
                || expectedBalance.compareTo(updated) != 0) {

            throw new IllegalStateException(
                    "Stored transaction balance is inconsistent."
            );
        }

        validateAccountBalanceLimit(previous);
        validateAccountBalanceLimit(updated);
    }

    // ==========================================
    // 27. STATEMENT REFERENCE GENERATION
    // ==========================================

    private String generateStatementReference() {

        return "NEXA-STMT-" +
                UUID.randomUUID()
                        .toString()
                        .replace("-", "")
                        .toUpperCase(Locale.ROOT);
    }

    // ==========================================
    // 28. ACCOUNT OWNERSHIP VALIDATION
    // ==========================================

    private BankAccount requireOwnedAccount(
            Long accountId,
            Long userId
    ) {

        validateAccountId(accountId);

        return bankAccountRepository
                .findByIdAndUser_Id(
                        accountId,
                        userId
                )
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Account not found."
                        )
                );
    }

    // ==========================================
    // 29. AUTHENTICATED USER VALIDATION
    // ==========================================

    private User getAuthenticatedUser(
            boolean lockUser
    ) {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()) {

            throw new AccessDeniedException(
                    "Authentication required."
            );
        }

        String email =
                authentication.getName();

        if (email == null
                || !email.contains("@")
                || email.length() > 254) {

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

        if (!user.canLogin()
                || !user.isEmailVerified()
                || user.getRole() == null) {

            throw new AccessDeniedException(
                    "Account unavailable."
            );
        }

        String expectedRole =
                "ROLE_" + user.getRole().name();

        if (!"ROLE_USER".equals(expectedRole)
                && !"ROLE_ADMIN".equals(expectedRole)) {

            throw new AccessDeniedException(
                    "Invalid account permissions."
            );
        }

        long roleCount =
                authentication.getAuthorities()
                        .stream()
                        .filter(authority ->
                                authority.getAuthority()
                                        .startsWith("ROLE_")
                        )
                        .count();

        boolean validRole =
                authentication.getAuthorities()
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

    // ==========================================
    // 30. ACCOUNT ID VALIDATION
    // ==========================================

    private void validateAccountId(Long accountId) {

        if (accountId == null || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid account ID."
            );
        }
    }

    // ==========================================
    // 31. TRANSACTION AMOUNT VALIDATION
    // ==========================================

    private BigDecimal validateAmount(
            BigDecimal amount
    ) {

        if (amount == null || amount.signum() <= 0) {

            throw new IllegalArgumentException(
                    "Amount must be greater than zero."
            );
        }

        if (amount.scale() > 2) {

            throw new IllegalArgumentException(
                    "Maximum two decimal places are allowed."
            );
        }

        if (amount.compareTo(MAX_TRANSACTION_AMOUNT) > 0) {

            throw new IllegalArgumentException(
                    "Maximum transaction amount is INR 1000000."
            );
        }

        return amount.setScale(
                2,
                RoundingMode.UNNECESSARY
        );
    }

    // ==========================================
    // 32. STORED FINANCIAL VALUE VALIDATION
    // ==========================================

    private BigDecimal validateStoredMoney(
            BigDecimal amount
    ) {

        if (amount == null || amount.signum() < 0) {

            throw new IllegalStateException(
                    "Invalid stored financial value."
            );
        }

        try {

            return amount.setScale(
                    2,
                    RoundingMode.UNNECESSARY
            );

        } catch (ArithmeticException exception) {

            throw new IllegalStateException(
                    "Invalid stored financial precision."
            );
        }
    }

    // ==========================================
    // 33. ACCOUNT BALANCE DATABASE LIMIT
    // DECIMAL(19,2)
    // ==========================================

    private void validateAccountBalanceLimit(
            BigDecimal balance
    ) {

        BigDecimal normalized =
                validateStoredMoney(balance);

        if (normalized.precision() > 19) {

            throw new IllegalStateException(
                    "Account balance exceeds the supported limit."
            );
        }
    }

    // ==========================================
    // 34. IDEMPOTENCY KEY VALIDATION
    // ==========================================

    private String validateIdempotencyKey(
            String key
    ) {

        if (key == null
                || !key.matches(
                        "^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-" +
                        "[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-" +
                        "[a-fA-F0-9]{12}$"
                )) {

            throw new IllegalArgumentException(
                    "Valid transaction request ID is required."
            );
        }

        return key.toLowerCase(Locale.ROOT);
    }

    // ==========================================
    // 35. DESCRIPTION VALIDATION
    // ==========================================

    private String normalizeDescription(
            String description
    ) {

        if (description == null || description.isBlank()) {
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

    // ==========================================
    // 36. TRANSACTION REFERENCE VALIDATION
    // ==========================================

    private String normalizeReference(
            String reference
    ) {

        if (reference == null || reference.isBlank()) {
            return null;
        }

        if (reference.length() > 100) {

            throw new IllegalArgumentException(
                    "Invalid transaction reference."
            );
        }

        reference = reference.trim()
                .toUpperCase(Locale.ROOT);

        if (!reference.matches(
                "^NEXA-[A-F0-9]{32}$"
        )) {

            throw new IllegalArgumentException(
                    "Enter a valid NEXA transaction reference."
            );
        }

        return reference;
    }

    // ==========================================
    // 37. TRANSACTION TYPE VALIDATION
    // ==========================================

    private void validateOptionalTransactionType(
            TransactionType transactionType
    ) {

        if (transactionType == null) {
            return;
        }

        switch (transactionType) {

            case DEPOSIT,
                 WITHDRAWAL,
                 TRANSFER_IN,
                 TRANSFER_OUT -> {
                return;
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported transaction type."
            );
        }
    }

    // ==========================================
    // 38. PAGINATION VALIDATION
    // ==========================================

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

    // ==========================================
    // 39. DATE RANGE VALIDATION
    // ==========================================

    private void validateDateRange(
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {

        if (startDate == null
                || endDate == null
                || !startDate.isBefore(endDate)) {

            throw new IllegalArgumentException(
                    "Invalid transaction date range."
            );
        }

        validateSupportedDate(startDate);
        validateSupportedDate(endDate);
    }

    // ==========================================
    // 40. OPTIONAL DATE RANGE VALIDATION
    // ==========================================

    private void validateOptionalDateRange(
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {

        validateSupportedDate(startDate);
        validateSupportedDate(endDate);

        if (startDate != null
                && endDate != null
                && !startDate.isBefore(endDate)) {

            throw new IllegalArgumentException(
                    "Invalid transaction date range."
            );
        }
    }

    // ==========================================
    // 41. SUPPORTED DATABASE DATE VALIDATION
    // ==========================================

    private void validateSupportedDate(
            LocalDateTime date
    ) {

        if (date == null) {
            return;
        }

        if (date.getYear() < 1000
                || date.getYear() > 9999) {

            throw new IllegalArgumentException(
                    "Date is outside the supported range."
            );
        }
    }

    // ==========================================
    // 42. STATEMENT DATE RANGE VALIDATION
    // ==========================================

    private void validateStatementDateRange(
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {

        validateDateRange(
                startDate,
                endDate
        );

        LocalDateTime now =
                LocalDateTime.now();

        if (startDate.isAfter(now)) {

            throw new IllegalArgumentException(
                    "Statement start date cannot be in the future."
            );
        }

        LocalDateTime latestEndDate =
                now.toLocalDate()
                        .plusDays(1)
                        .atStartOfDay();

        if (endDate.isAfter(latestEndDate)) {

            throw new IllegalArgumentException(
                    "Statement end date is outside the allowed range."
            );
        }

        if (endDate.isAfter(
                startDate.plusDays(MAX_STATEMENT_DAYS)
        )) {

            throw new IllegalArgumentException(
                    "Statement date range cannot exceed 366 days."
            );
        }
    }

    // ==========================================
    // 43. UNIQUE TRANSACTION REFERENCE
    // ==========================================

    private String generateTransactionReference() {

        for (int attempt = 0; attempt < 10; attempt++) {

            String reference = "NEXA-" +
                    UUID.randomUUID()
                            .toString()
                            .replace("-", "")
                            .toUpperCase(Locale.ROOT);

            if (!transactionRepository
                    .existsByTransactionReference(reference)) {

                return reference;
            }
        }

        throw new IllegalStateException(
                "Unable to generate transaction reference."
        );
    }

    // ==========================================
    // 44. CONVERT ENTITY TO SAFE RESPONSE
    // ==========================================

    private TransactionResponse toResponse(
            Transaction transaction,
            boolean duplicateRequest
    ) {

        BankAccount account =
                transaction.getAccount();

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

    // ==========================================
    // 45. TRANSACTION RESPONSE RECORD
    // ==========================================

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

    // ==========================================
    // 46. UPGRADED TRANSACTION SUMMARY
    // ==========================================

    public record TransactionSummary(

            // Existing fields

            BigDecimal totalDeposits,
            BigDecimal totalWithdrawals,
            BigDecimal netCashFlow,
            long totalTransactions,
            long depositCount,
            long withdrawalCount,
            String currency,

            // Money transfer fields

            BigDecimal totalTransferIn,
            BigDecimal totalTransferOut,

            BigDecimal totalCredits,
            BigDecimal totalDebits,

            long transferInCount,
            long transferOutCount,

            long creditCount,
            long debitCount,

            long transferCount

    ) {

        // Backward-compatible constructor

        public TransactionSummary(
                BigDecimal totalDeposits,
                BigDecimal totalWithdrawals,
                BigDecimal netCashFlow,
                long totalTransactions,
                long depositCount,
                long withdrawalCount,
                String currency
        ) {

            this(
                    totalDeposits,
                    totalWithdrawals,
                    netCashFlow,
                    totalTransactions,
                    depositCount,
                    withdrawalCount,
                    currency,
                    ZERO,
                    ZERO,
                    totalDeposits,
                    totalWithdrawals,
                    0L,
                    0L,
                    depositCount,
                    withdrawalCount,
                    0L
            );
        }
    }

    // ==========================================
    // 47. UPGRADED PERIOD SUMMARY
    // ==========================================

    public record PeriodSummary(

            LocalDateTime startDate,
            LocalDateTime endDate,

            BigDecimal totalDeposits,
            BigDecimal totalWithdrawals,
            BigDecimal netCashFlow,

            String currency,

            BigDecimal totalTransferIn,
            BigDecimal totalTransferOut,

            BigDecimal totalCredits,
            BigDecimal totalDebits

    ) {

        // Backward-compatible constructor

        public PeriodSummary(
                LocalDateTime startDate,
                LocalDateTime endDate,
                BigDecimal totalDeposits,
                BigDecimal totalWithdrawals,
                BigDecimal netCashFlow,
                String currency
        ) {

            this(
                    startDate,
                    endDate,
                    totalDeposits,
                    totalWithdrawals,
                    netCashFlow,
                    currency,
                    ZERO,
                    ZERO,
                    totalDeposits,
                    totalWithdrawals
            );
        }
    }

    // ==========================================
    // 48. ADVANCED TRANSACTION HISTORY RESPONSE
    // ==========================================

    public record TransactionHistoryResponse(

            List<TransactionResponse> transactions,

            TransactionSummary summary,

            int page,
            int size,

            long totalElements,

            int totalPages,

            boolean first,
            boolean last

    ) {
    }

    // ==========================================
    // 49. BANK STATEMENT TRANSACTION RECORD
    // ==========================================

    public record StatementTransaction(

            String transactionReference,
            String transactionType,
            String description,

            BigDecimal credit,
            BigDecimal debit,

            BigDecimal previousBalance,
            BigDecimal runningBalance,

            String transactionStatus,

            LocalDateTime createdAt

    ) {
    }

    // ==========================================
    // 50. COMPLETE BANK STATEMENT DATA
    // ==========================================

    public record StatementData(

            String statementReference,

            String customerName,

            Long accountId,

            String maskedAccountNumber,
            String accountType,

            String currency,

            LocalDateTime startDate,
            LocalDateTime endDate,

            BigDecimal openingBalance,
            BigDecimal totalCredits,
            BigDecimal totalDebits,
            BigDecimal closingBalance,

            long totalTransactions,

            long creditCount,
            long debitCount,

            List<StatementTransaction> transactions,

            LocalDateTime generatedAt

    ) {
    }
}

/* ==========================================
   END OF NEXA BANK TRANSACTION SERVICE
========================================== */

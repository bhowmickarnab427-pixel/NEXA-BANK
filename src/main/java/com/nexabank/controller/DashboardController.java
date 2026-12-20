package com.nexabank.controller;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import com.nexabank.service.BankAccountService;
import com.nexabank.service.BankAccountService.AccountResponse;

import com.nexabank.service.TransactionService;
import com.nexabank.service.TransactionService.TransactionResponse;
import com.nexabank.service.TransactionService.PeriodSummary;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/* ==========================================
   NEXA BANK - FINANCIAL DASHBOARD CONTROLLER
   Version: 5.0
   Phase 26 - Money Transfer Integration
========================================== */

@RestController
@RequestMapping(
        value = "/api/user",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class DashboardController {

    // ==========================================
    // 1. CONFIGURATION
    // ==========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                    DashboardController.class
            );

    private static final Set<String> ALLOWED_PERIODS =
            Set.of("7d", "30d", "90d", "1y");

    private static final String CURRENCY = "INR";

    private static final BigDecimal ZERO_BALANCE =
            new BigDecimal("0.00");

    private static final int RECENT_TRANSACTION_LIMIT = 10;

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern(
                    "dd MMM",
                    Locale.ENGLISH
            );

    private static final DateTimeFormatter MONTH_FORMATTER =
            DateTimeFormatter.ofPattern(
                    "MMM yyyy",
                    Locale.ENGLISH
            );

    // ==========================================
    // 2. SERVICE DEPENDENCIES
    // ==========================================

    private final UserRepository userRepository;

    private final BankAccountService bankAccountService;

    private final TransactionService transactionService;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public DashboardController(
            UserRepository userRepository,
            BankAccountService bankAccountService,
            TransactionService transactionService
    ) {

        this.userRepository = userRepository;

        this.bankAccountService = bankAccountService;

        this.transactionService = transactionService;
    }

    // ==========================================
    // 4. FINANCIAL DASHBOARD API
    // ==========================================

    @GetMapping("/dashboard")
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public ResponseEntity<?> getDashboard(

            @RequestParam(
                    name = "period",
                    defaultValue = "30d"
            )
            String period,

            Authentication authentication,

            HttpServletRequest request

    ) {

        if (!isAuthenticated(authentication)) {

            return unauthorizedResponse();
        }

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            return unauthorizedResponse();
        }

        String email = authentication.getName();

        if (!isValidPrincipal(email)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);

        List<User> matchingUsers =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        if (matchingUsers.size() != 1) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        User user = matchingUsers.get(0);

        if (!user.isAccountActive()
                || !user.isEmailVerified()
                || !user.canLogin()) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        if (!hasValidRole(authentication, user)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        if (!isValidPeriod(period)) {

            return errorResponse(

                    HttpStatus.BAD_REQUEST,

                    true,

                    "INVALID_ANALYTICS_PERIOD",

                    "Supported periods are 7d, 30d, 90d and 1y.",

                    null
            );
        }

        LocalDateTime now =
                LocalDateTime.now();

        List<AccountResponse> accounts =
                bankAccountService.getMyAccounts();

        AccountSummary accountSummary =
                calculateAccountSummary(accounts);

        DashboardData dashboard =
                createDashboard(
                        period,
                        accountSummary,
                        now
                );

        DashboardResponse response =
                new DashboardResponse(

                        true,

                        true,

                        true,

                        null,

                        "Financial dashboard retrieved successfully.",

                        dashboard
                );

        return secureResponse(
                HttpStatus.OK,
                response
        );
    }

    // ==========================================
    // 5. ACCOUNT SUMMARY CALCULATION
    // ==========================================

    private AccountSummary calculateAccountSummary(
            List<AccountResponse> accounts
    ) {

        if (accounts == null) {

            throw new IllegalStateException(
                    "Account information unavailable."
            );
        }

        BigDecimal totalBalance = ZERO_BALANCE;

        BigDecimal savingsBalance = ZERO_BALANCE;

        BigDecimal currentBalance = ZERO_BALANCE;

        long totalAccounts = 0;

        long activeAccounts = 0;

        long frozenAccounts = 0;

        long closedAccounts = 0;

        long savingsAccounts = 0;

        long currentAccounts = 0;

        Set<Long> accountIds = new HashSet<>();

        for (AccountResponse account : accounts) {

            if (account == null
                    || account.id() == null
                    || account.id() <= 0) {

                throw new IllegalStateException(
                        "Invalid account information."
                );
            }

            if (!accountIds.add(account.id())) {

                throw new IllegalStateException(
                        "Duplicate account information."
                );
            }

            String accountType =
                    account.accountType();

            String accountStatus =
                    account.accountStatus();

            BigDecimal balance =
                    validateMoney(account.balance());

            if (!CURRENCY.equals(account.currency())) {

                throw new IllegalStateException(
                        "Unsupported account currency."
                );
            }

            if (balance.precision() > 19) {

                throw new IllegalStateException(
                        "Invalid account balance precision."
                );
            }

            if (!"SAVINGS".equals(accountType)
                    && !"CURRENT".equals(accountType)) {

                throw new IllegalStateException(
                        "Invalid account type."
                );
            }

            if (!"ACTIVE".equals(accountStatus)
                    && !"FROZEN".equals(accountStatus)
                    && !"CLOSED".equals(accountStatus)) {

                throw new IllegalStateException(
                        "Invalid account status."
                );
            }

            totalAccounts++;

            if ("SAVINGS".equals(accountType)) {

                savingsAccounts++;

            } else {

                currentAccounts++;
            }

            switch (accountStatus) {

                case "ACTIVE" -> activeAccounts++;

                case "FROZEN" -> frozenAccounts++;

                case "CLOSED" -> closedAccounts++;

                default -> throw new IllegalStateException(
                        "Unsupported account status."
                );
            }

            /*
             * Closed accounts are excluded.
             * Frozen balances remain included.
             */

            if ("CLOSED".equals(accountStatus)) {

                continue;
            }

            totalBalance =
                    totalBalance.add(balance);

            if ("SAVINGS".equals(accountType)) {

                savingsBalance =
                        savingsBalance.add(balance);

            } else {

                currentBalance =
                        currentBalance.add(balance);
            }
        }

        if (savingsBalance.add(currentBalance)
                .compareTo(totalBalance) != 0) {

            throw new IllegalStateException(
                    "Account balance verification failed."
            );
        }

        if (activeAccounts
                + frozenAccounts
                + closedAccounts
                != totalAccounts) {

            throw new IllegalStateException(
                    "Account status count mismatch."
            );
        }

        return new AccountSummary(

                totalBalance,

                savingsBalance,

                currentBalance,

                totalAccounts,

                activeAccounts,

                frozenAccounts,

                closedAccounts,

                savingsAccounts,

                currentAccounts,

                CURRENCY
        );
    }

    // ==========================================
    // 6. CREATE FINANCIAL DASHBOARD
    // ==========================================

    private DashboardData createDashboard(

            String period,

            AccountSummary accountSummary,

            LocalDateTime now

    ) {

        LocalDateTime monthStart =
                now.toLocalDate()
                        .withDayOfMonth(1)
                        .atStartOfDay();

        LocalDateTime previousMonthStart =
                monthStart.minusMonths(1);

        PeriodSummary currentMonth =
                getValidatedPeriodSummary(
                        monthStart,
                        now
                );

        PeriodSummary previousMonth =
                getValidatedPeriodSummary(
                        previousMonthStart,
                        monthStart
                );

        BigDecimal monthlyDeposits =
                currentMonth.totalDeposits();

        BigDecimal monthlyWithdrawals =
                currentMonth.totalWithdrawals();

        BigDecimal monthlyTransferIn =
                currentMonth.totalTransferIn();

        BigDecimal monthlyTransferOut =
                currentMonth.totalTransferOut();

        BigDecimal monthlyCredits =
                currentMonth.totalCredits();

        BigDecimal monthlyDebits =
                currentMonth.totalDebits();

        BigDecimal monthlyNetCashFlow =
                monthlyCredits.subtract(monthlyDebits);

        String depositComparison =
                createComparison(

                        monthlyDeposits,

                        previousMonth.totalDeposits()
                );

        String withdrawalComparison =
                createComparison(

                        monthlyWithdrawals,

                        previousMonth.totalWithdrawals()
                );

        String transferInComparison =
                createComparison(

                        monthlyTransferIn,

                        previousMonth.totalTransferIn()
                );

        String transferOutComparison =
                createComparison(

                        monthlyTransferOut,

                        previousMonth.totalTransferOut()
                );

        String creditComparison =
                createComparison(

                        monthlyCredits,

                        previousMonth.totalCredits()
                );

        String debitComparison =
                createComparison(

                        monthlyDebits,

                        previousMonth.totalDebits()
                );

        FinancialSummary summary =
                new FinancialSummary(

                        accountSummary.totalBalance(),

                        monthlyDeposits,

                        monthlyWithdrawals,

                        accountSummary.savingsBalance(),

                        depositComparison,

                        withdrawalComparison,

                        monthlyDeposits,

                        monthlyWithdrawals,

                        monthlyTransferIn,

                        monthlyTransferOut,

                        monthlyCredits,

                        monthlyDebits,

                        monthlyNetCashFlow,

                        transferInComparison,

                        transferOutComparison,

                        creditComparison,

                        debitComparison
                );

        List<TransactionSummary> recentTransactions =
                getRecentTransactions();

        LocalDateTime periodStart =
                calculatePeriodStart(
                        period,
                        now
                );

        List<CashFlowPoint> cashFlow =
                generateCashFlow(
                        period,
                        periodStart,
                        now
                );

        PeriodSummary selectedPeriod =
                getValidatedPeriodSummary(
                        periodStart,
                        now
                );

        validateCashFlowTotals(
                cashFlow,
                selectedPeriod
        );

        List<SpendingCategory> spendingBreakdown =
                generateTransactionBreakdown(
                        selectedPeriod
                );

        TransferSummary transferSummary =
                new TransferSummary(

                        selectedPeriod.totalTransferIn(),

                        selectedPeriod.totalTransferOut(),

                        selectedPeriod.totalTransferIn()
                                .subtract(
                                        selectedPeriod.totalTransferOut()
                                ),

                        selectedPeriod.totalCredits(),

                        selectedPeriod.totalDebits(),

                        selectedPeriod.netCashFlow(),

                        periodStart,

                        now,

                        CURRENCY
                );

        /*
         * Transfer service remains disabled until
         * atomic transfer execution and OTP are ready.
         */

        ServiceAvailability availability =
                new ServiceAvailability(

                        true,   // Accounts

                        true,   // Transactions

                        false,  // Transfers

                        true,   // Deposits

                        true,   // Withdrawals

                        false,  // Cards

                        true    // Analytics
                );

        return new DashboardData(

                CURRENCY,

                period,

                Instant.now(),

                availability,

                summary,

                null,

                recentTransactions,

                cashFlow,

                spendingBreakdown,

                accountSummary,

                transferSummary
        );
    }

    // ==========================================
    // 7. VALIDATED PERIOD SUMMARY
    // ==========================================

    private PeriodSummary getValidatedPeriodSummary(

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        if (startDate == null
                || endDate == null
                || !startDate.isBefore(endDate)) {

            throw new IllegalStateException(
                    "Invalid financial analytics period."
            );
        }

        PeriodSummary summary =
                transactionService.getPeriodSummary(
                        startDate,
                        endDate
                );

        if (summary == null) {

            throw new IllegalStateException(
                    "Transaction summary unavailable."
            );
        }

        if (!CURRENCY.equals(summary.currency())) {

            throw new IllegalStateException(
                    "Unsupported transaction currency."
            );
        }

        if (!startDate.equals(summary.startDate())
                || !endDate.equals(summary.endDate())) {

            throw new IllegalStateException(
                    "Transaction summary period mismatch."
            );
        }

        BigDecimal deposits =
                validateMoney(summary.totalDeposits());

        BigDecimal withdrawals =
                validateMoney(summary.totalWithdrawals());

        BigDecimal transferIn =
                validateMoney(summary.totalTransferIn());

        BigDecimal transferOut =
                validateMoney(summary.totalTransferOut());

        BigDecimal credits =
                validateMoney(summary.totalCredits());

        BigDecimal debits =
                validateMoney(summary.totalDebits());

        if (deposits.add(transferIn)
                .compareTo(credits) != 0) {

            throw new IllegalStateException(
                    "Credit summary verification failed."
            );
        }

        if (withdrawals.add(transferOut)
                .compareTo(debits) != 0) {

            throw new IllegalStateException(
                    "Debit summary verification failed."
            );
        }

        if (summary.netCashFlow() == null
                || credits.subtract(debits)
                        .compareTo(summary.netCashFlow()) != 0) {

            throw new IllegalStateException(
                    "Net cash flow verification failed."
            );
        }

        return summary;
    }

    // ==========================================
    // 8. FINANCIAL VALUE VALIDATION
    // ==========================================

    private BigDecimal validateMoney(
            BigDecimal amount
    ) {

        if (amount == null
                || amount.signum() < 0) {

            throw new IllegalStateException(
                    "Invalid financial amount."
            );
        }

        try {

            return amount.setScale(
                    2,
                    RoundingMode.UNNECESSARY
            );

        } catch (ArithmeticException exception) {

            throw new IllegalStateException(
                    "Invalid financial precision."
            );
        }
    }

    // ==========================================
    // 9. MONTHLY COMPARISON
    // ==========================================

    private String createComparison(

            BigDecimal currentAmount,

            BigDecimal previousAmount

    ) {

        if (currentAmount == null
                || previousAmount == null) {

            return "Comparison unavailable";
        }

        if (previousAmount.signum() == 0) {

            if (currentAmount.signum() == 0) {

                return "No activity this month";
            }

            return "New activity this month";
        }

        int comparison =
                currentAmount.compareTo(
                        previousAmount
                );

        if (comparison > 0) {

            return "Higher than last month's total";
        }

        if (comparison < 0) {

            return "Lower than last month's total";
        }

        return "Same as last month's total";
    }

    // ==========================================
    // 10. RECENT TRANSACTIONS
    // ==========================================

    private List<TransactionSummary>
    getRecentTransactions() {

        List<TransactionResponse> transactions =
                transactionService.getMyTransactions(
                        0,
                        RECENT_TRANSACTION_LIMIT
                ).getContent();

        List<TransactionSummary> recentTransactions =
                new ArrayList<>();

        Set<String> references =
                new HashSet<>();

        for (TransactionResponse transaction :
                transactions) {

            if (transaction == null) {

                throw new IllegalStateException(
                        "Invalid transaction information."
                );
            }

            if (!CURRENCY.equals(
                    transaction.currency()
            )) {

                throw new IllegalStateException(
                        "Unsupported transaction currency."
                );
            }

            if (!"COMPLETED".equals(
                    transaction.transactionStatus()
            )) {

                continue;
            }

            BigDecimal amount =
                    validateMoney(transaction.amount());

            if (amount.signum() <= 0
                    || transaction.createdAt() == null) {

                throw new IllegalStateException(
                        "Invalid transaction data."
                );
            }

            if (transaction.transactionReference() == null
                    || !transaction.transactionReference()
                            .matches("^NEXA-[A-F0-9]{32}$")) {

                throw new IllegalStateException(
                        "Invalid transaction reference."
                );
            }

            if (!references.add(
                    transaction.transactionReference()
            )) {

                throw new IllegalStateException(
                        "Duplicate transaction reference."
                );
            }

            String transactionType =
                    transaction.transactionType();

            if (transactionType == null) {

                throw new IllegalStateException(
                        "Transaction type unavailable."
                );
            }

            String category;

            String defaultDescription;

            boolean credit;

            boolean transfer;

            switch (transactionType) {

                case "DEPOSIT" -> {

                    category = "Deposit";

                    defaultDescription = "Deposit Money";

                    credit = true;

                    transfer = false;
                }

                case "WITHDRAWAL" -> {

                    category = "Withdrawal";

                    defaultDescription = "Withdrawal Money";

                    credit = false;

                    transfer = false;
                }

                case "TRANSFER_IN" -> {

                    category = "Transfer In";

                    defaultDescription = "Money Received";

                    credit = true;

                    transfer = true;
                }

                case "TRANSFER_OUT" -> {

                    category = "Transfer Out";

                    defaultDescription = "Money Transferred";

                    credit = false;

                    transfer = true;
                }

                default -> throw new IllegalStateException(
                        "Unsupported transaction type."
                );
            }

            BigDecimal previousBalance =
                    validateMoney(
                            transaction.previousBalance()
                    );

            BigDecimal updatedBalance =
                    validateMoney(
                            transaction.updatedBalance()
                    );

            BigDecimal expectedBalance =
                    credit
                            ? previousBalance.add(amount)
                            : previousBalance.subtract(amount);

            if (expectedBalance.signum() < 0
                    || expectedBalance.compareTo(
                            updatedBalance
                    ) != 0) {

                throw new IllegalStateException(
                        "Transaction balance verification failed."
                );
            }

            String description =
                    transaction.description();

            if (description == null
                    || description.isBlank()) {

                description = defaultDescription;
            }

            recentTransactions.add(

                    new TransactionSummary(

                            transaction.transactionReference(),

                            description,

                            category,

                            transactionType,

                            amount,

                            transaction.transactionStatus(),

                            transaction.createdAt(),

                            transaction.maskedAccountNumber(),

                            transaction.accountType(),

                            credit ? "CREDIT" : "DEBIT",

                            credit,

                            !credit,

                            transfer
                    )
            );
        }

        return List.copyOf(
                recentTransactions
        );
    }

    // ==========================================
    // 11. ANALYTICS PERIOD CALCULATION
    // ==========================================

    private LocalDateTime calculatePeriodStart(

            String period,

            LocalDateTime now

    ) {

        LocalDate today =
                now.toLocalDate();

        return switch (period) {

            case "7d" ->
                    today.minusDays(6)
                            .atStartOfDay();

            case "30d" ->
                    today.minusDays(29)
                            .atStartOfDay();

            case "90d" ->
                    today.minusDays(89)
                            .atStartOfDay();

            case "1y" ->
                    today.minusYears(1)
                            .plusDays(1)
                            .atStartOfDay();

            default -> throw new IllegalStateException(
                    "Unsupported analytics period."
            );
        };
    }

    // ==========================================
    // 12. CASH FLOW ANALYTICS
    // ==========================================

    private List<CashFlowPoint> generateCashFlow(

            String period,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        List<CashFlowPoint> cashFlow =
                new ArrayList<>();

        LocalDateTime cursor = startDate;

        while (cursor.isBefore(endDate)) {

            LocalDateTime nextDate =
                    calculateNextBucket(
                            period,
                            cursor
                    );

            if (nextDate.isAfter(endDate)) {

                nextDate = endDate;
            }

            if (!nextDate.isAfter(cursor)) {

                throw new IllegalStateException(
                        "Invalid analytics bucket."
                );
            }

            PeriodSummary bucketSummary =
                    getValidatedPeriodSummary(
                            cursor,
                            nextDate
                    );

            String label =
                    createBucketLabel(
                            period,
                            cursor,
                            nextDate
                    );

            cashFlow.add(

                    new CashFlowPoint(

                            label,

                            bucketSummary.totalDeposits(),

                            bucketSummary.totalWithdrawals(),

                            bucketSummary.totalDeposits(),

                            bucketSummary.totalWithdrawals(),

                            bucketSummary.totalTransferIn(),

                            bucketSummary.totalTransferOut(),

                            bucketSummary.totalCredits(),

                            bucketSummary.totalDebits(),

                            bucketSummary.netCashFlow()
                    )
            );

            cursor = nextDate;
        }

        return List.copyOf(cashFlow);
    }

    // ==========================================
    // 13. CASH FLOW TOTAL VERIFICATION
    // ==========================================

    private void validateCashFlowTotals(

            List<CashFlowPoint> cashFlow,

            PeriodSummary summary

    ) {

        BigDecimal deposits = ZERO_BALANCE;

        BigDecimal withdrawals = ZERO_BALANCE;

        BigDecimal transferIn = ZERO_BALANCE;

        BigDecimal transferOut = ZERO_BALANCE;

        BigDecimal credits = ZERO_BALANCE;

        BigDecimal debits = ZERO_BALANCE;

        BigDecimal netCashFlow = ZERO_BALANCE;

        for (CashFlowPoint point : cashFlow) {

            deposits =
                    deposits.add(point.deposits());

            withdrawals =
                    withdrawals.add(point.withdrawals());

            transferIn =
                    transferIn.add(point.transferIn());

            transferOut =
                    transferOut.add(point.transferOut());

            credits =
                    credits.add(point.credits());

            debits =
                    debits.add(point.debits());

            netCashFlow =
                    netCashFlow.add(point.netCashFlow());
        }

        if (deposits.compareTo(
                    summary.totalDeposits()
                ) != 0

                || withdrawals.compareTo(
                    summary.totalWithdrawals()
                ) != 0

                || transferIn.compareTo(
                    summary.totalTransferIn()
                ) != 0

                || transferOut.compareTo(
                    summary.totalTransferOut()
                ) != 0

                || credits.compareTo(
                    summary.totalCredits()
                ) != 0

                || debits.compareTo(
                    summary.totalDebits()
                ) != 0

                || netCashFlow.compareTo(
                    summary.netCashFlow()
                ) != 0) {

            throw new IllegalStateException(
                    "Cash flow analytics verification failed."
            );
        }
    }

    // ==========================================
    // 14. ANALYTICS BUCKET CALCULATION
    // ==========================================

    private LocalDateTime calculateNextBucket(

            String period,

            LocalDateTime cursor

    ) {

        return switch (period) {

            case "7d" ->
                    cursor.plusDays(1);

            case "30d" ->
                    cursor.plusDays(5);

            case "90d" ->
                    cursor.plusDays(7);

            case "1y" ->
                    cursor.toLocalDate()
                            .withDayOfMonth(1)
                            .plusMonths(1)
                            .atStartOfDay();

            default -> throw new IllegalStateException(
                    "Unsupported analytics bucket."
            );
        };
    }

    // ==========================================
    // 15. ANALYTICS BUCKET LABEL
    // ==========================================

    private String createBucketLabel(

            String period,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        if ("1y".equals(period)) {

            return startDate.format(
                    MONTH_FORMATTER
            );
        }

        String startLabel =
                startDate.format(
                        DATE_FORMATTER
                );

        if ("7d".equals(period)) {

            return startLabel;
        }

        String endLabel =
                endDate.minusNanos(1)
                        .format(DATE_FORMATTER);

        if (startLabel.equals(endLabel)) {

            return startLabel;
        }

        return startLabel + " - " + endLabel;
    }

    // ==========================================
    // 16. TRANSACTION BREAKDOWN
    // ==========================================

    private List<SpendingCategory>
    generateTransactionBreakdown(
            PeriodSummary summary
    ) {

        List<SpendingCategory> categories =
                new ArrayList<>();

        addBreakdownCategory(

                categories,

                "Deposits",

                summary.totalDeposits()
        );

        addBreakdownCategory(

                categories,

                "Withdrawals",

                summary.totalWithdrawals()
        );

        addBreakdownCategory(

                categories,

                "Transfers In",

                summary.totalTransferIn()
        );

        addBreakdownCategory(

                categories,

                "Transfers Out",

                summary.totalTransferOut()
        );

        return List.copyOf(categories);
    }

    // ==========================================
    // 17. BREAKDOWN CATEGORY HELPER
    // ==========================================

    private void addBreakdownCategory(

            List<SpendingCategory> categories,

            String category,

            BigDecimal amount

    ) {

        BigDecimal validatedAmount =
                validateMoney(amount);

        if (validatedAmount.signum() > 0) {

            categories.add(

                    new SpendingCategory(

                            category,

                            validatedAmount
                    )
            );
        }
    }

    // ==========================================
    // 18. AUTHENTICATION VALIDATION
    // ==========================================

    private boolean isAuthenticated(
            Authentication authentication
    ) {

        return authentication != null

                && authentication.isAuthenticated()

                && !(authentication
                    instanceof AnonymousAuthenticationToken);
    }

    // ==========================================
    // 19. EMAIL PRINCIPAL VALIDATION
    // ==========================================

    private boolean isValidPrincipal(
            String email
    ) {

        if (email == null
                || email.isBlank()) {

            return false;
        }

        if (email.length() > 254) {

            return false;
        }

        return email.matches(
                "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"
        );
    }

    // ==========================================
    // 20. ROLE VALIDATION
    // ==========================================

    private boolean hasValidRole(

            Authentication authentication,

            User user

    ) {

        if (user.getRole() == null) {

            return false;
        }

        if (user.getRole() != User.Role.USER
                && user.getRole() != User.Role.ADMIN) {

            return false;
        }

        String expectedAuthority =
                "ROLE_" + user.getRole().name();

        return authentication.getAuthorities() != null

                && authentication.getAuthorities().size() == 1

                && authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->

                                expectedAuthority.equals(
                                        authority.getAuthority()
                                )
                        );
    }

    // ==========================================
    // 21. ANALYTICS PERIOD VALIDATION
    // ==========================================

    private boolean isValidPeriod(
            String period
    ) {

        return period != null

                && ALLOWED_PERIODS.contains(period);
    }

    // ==========================================
    // 22. SESSION INVALIDATION
    // ==========================================

    private void invalidateSession(
            HttpServletRequest request
    ) {

        SecurityContextHolder.clearContext();

        HttpSession session =
                request.getSession(false);

        if (session != null) {

            try {

                session.invalidate();

            } catch (IllegalStateException ignored) {

                // Session already invalidated.
            }
        }
    }

    // ==========================================
    // 23. UNAUTHORIZED RESPONSE
    // ==========================================

    private ResponseEntity<ErrorResponse>
    unauthorizedResponse() {

        return errorResponse(

                HttpStatus.UNAUTHORIZED,

                false,

                "AUTHENTICATION_REQUIRED",

                "Your session is no longer valid. Please login again.",

                null
        );
    }

    // ==========================================
    // 24. STANDARD ERROR RESPONSE
    // ==========================================

    private ResponseEntity<ErrorResponse>
    errorResponse(

            HttpStatus status,

            Boolean authenticated,

            String errorCode,

            String message,

            String requestId

    ) {

        ErrorResponse response =
                new ErrorResponse(

                        false,

                        authenticated,

                        errorCode,

                        message,

                        requestId
                );

        return secureResponse(
                status,
                response
        );
    }

    // ==========================================
    // 25. SECURE JSON RESPONSE
    // ==========================================

    private <T> ResponseEntity<T> secureResponse(

            HttpStatus status,

            T body

    ) {

        return ResponseEntity

                .status(status)

                .contentType(
                        MediaType.APPLICATION_JSON
                )

                .cacheControl(
                        CacheControl.noStore()
                )

                .header(
                        "Pragma",
                        "no-cache"
                )

                .header(
                        "Expires",
                        "0"
                )

                .header(
                        "X-Content-Type-Options",
                        "nosniff"
                )

                .header(
                        "Referrer-Policy",
                        "no-referrer"
                )

                .body(body);
    }

    // ==========================================
    // 26. ACCESS DENIED EXCEPTION
    // ==========================================

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse>
    handleAccessDeniedException(
            AccessDeniedException exception
    ) {

        return errorResponse(

                HttpStatus.FORBIDDEN,

                null,

                "ACCESS_DENIED",

                "You do not have permission to access this information.",

                null
        );
    }

    // ==========================================
    // 27. DATABASE EXCEPTION HANDLING
    // ==========================================

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse>
    handleDatabaseException(
            DataAccessException exception
    ) {

        String requestId =
                UUID.randomUUID().toString();

        logger.error(

                "Dashboard database error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                null,

                "DATABASE_UNAVAILABLE",

                "Dashboard service is temporarily unavailable.",

                requestId
        );
    }

    // ==========================================
    // 28. FINANCIAL SERVICE EXCEPTION
    // ==========================================

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse>
    handleFinancialServiceException(
            IllegalStateException exception
    ) {

        String requestId =
                UUID.randomUUID().toString();

        logger.error(

                "Dashboard financial service error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                null,

                "FINANCIAL_SERVICE_UNAVAILABLE",

                "Financial information is temporarily unavailable.",

                requestId
        );
    }

    // ==========================================
    // 29. GENERAL EXCEPTION HANDLING
    // ==========================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse>
    handleUnexpectedException(
            Exception exception
    ) {

        String requestId =
                UUID.randomUUID().toString();

        logger.error(

                "Unexpected dashboard error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.INTERNAL_SERVER_ERROR,

                null,

                "INTERNAL_SERVER_ERROR",

                "Unable to retrieve dashboard information.",

                requestId
        );
    }

    // ==========================================
    // 30. ACCOUNT SUMMARY DTO
    // ==========================================

    public record AccountSummary(

            BigDecimal totalBalance,

            BigDecimal savingsBalance,

            BigDecimal currentBalance,

            long totalAccounts,

            long activeAccounts,

            long frozenAccounts,

            long closedAccounts,

            long savingsAccounts,

            long currentAccounts,

            String currency

    ) {}

    // ==========================================
    // 31. FINANCIAL SUMMARY DTO
    // ==========================================

    public record FinancialSummary(

            BigDecimal totalBalance,

            BigDecimal monthlyIncome,

            BigDecimal monthlyExpenses,

            BigDecimal totalSavings,

            String incomeComparison,

            String expenseComparison,

            BigDecimal monthlyDeposits,

            BigDecimal monthlyWithdrawals,

            BigDecimal monthlyTransferIn,

            BigDecimal monthlyTransferOut,

            BigDecimal monthlyCredits,

            BigDecimal monthlyDebits,

            BigDecimal monthlyNetCashFlow,

            String transferInComparison,

            String transferOutComparison,

            String creditComparison,

            String debitComparison

    ) {}

    // ==========================================
    // 32. RECENT TRANSACTION DTO
    // ==========================================

    public record TransactionSummary(

            String transactionId,

            String description,

            String category,

            String type,

            BigDecimal amount,

            String status,

            LocalDateTime createdAt,

            String maskedAccountNumber,

            String accountType,

            String direction,

            boolean credit,

            boolean debit,

            boolean transfer

    ) {}

    // ==========================================
    // 33. VIRTUAL DEBIT CARD DTO
    // ==========================================

    public record DebitCardSummary(

            boolean issued,

            String lastFour,

            String holderName,

            String expiry,

            String status

    ) {}

    // ==========================================
    // 34. CASH FLOW ANALYTICS DTO
    // ==========================================

    public record CashFlowPoint(

            String label,

            BigDecimal income,

            BigDecimal expenses,

            BigDecimal deposits,

            BigDecimal withdrawals,

            BigDecimal transferIn,

            BigDecimal transferOut,

            BigDecimal credits,

            BigDecimal debits,

            BigDecimal netCashFlow

    ) {}

    // ==========================================
    // 35. TRANSACTION BREAKDOWN DTO
    // ==========================================

    public record SpendingCategory(

            String category,

            BigDecimal amount

    ) {}

    // ==========================================
    // 36. TRANSFER SUMMARY DTO
    // ==========================================

    public record TransferSummary(

            BigDecimal totalTransferIn,

            BigDecimal totalTransferOut,

            BigDecimal netTransfers,

            BigDecimal totalCredits,

            BigDecimal totalDebits,

            BigDecimal netCashFlow,

            LocalDateTime startDate,

            LocalDateTime endDate,

            String currency

    ) {}

    // ==========================================
    // 37. SERVICE AVAILABILITY DTO
    // ==========================================

    public record ServiceAvailability(

            boolean accounts,

            boolean transactions,

            boolean transfers,

            boolean deposits,

            boolean withdrawals,

            boolean cards,

            boolean analytics

    ) {}

    // ==========================================
    // 38. COMPLETE DASHBOARD DATA DTO
    // ==========================================

    public record DashboardData(

            String currency,

            String period,

            Instant generatedAt,

            ServiceAvailability availability,

            FinancialSummary summary,

            DebitCardSummary debitCard,

            List<TransactionSummary> recentTransactions,

            List<CashFlowPoint> cashFlow,

            List<SpendingCategory> spendingBreakdown,

            AccountSummary accountSummary,

            TransferSummary transferSummary

    ) {}

    // ==========================================
    // 39. DASHBOARD RESPONSE DTO
    // ==========================================

    public record DashboardResponse(

            boolean success,

            boolean authenticated,

            boolean bankingAvailable,

            String errorCode,

            String message,

            DashboardData dashboard

    ) {}

    // ==========================================
    // 40. ERROR RESPONSE DTO
    // ==========================================

    public record ErrorResponse(

            boolean success,

            Boolean authenticated,

            String errorCode,

            String message,

            String requestId

    ) {}
}

/* ==========================================
   END OF NEXA BANK DASHBOARD CONTROLLER
========================================== */

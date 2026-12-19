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

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;


/* ==========================================
   NEXA BANK - FINANCIAL DASHBOARD CONTROLLER
   Version: 4.0

   Account Management
   Deposit and Withdrawal Integration
   Transaction History
   Financial Analytics
   Secure Session Authentication
   ========================================== */

@RestController
@RequestMapping(
        value = "/api/user",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class DashboardController {


    /* ==========================================
       1. CONFIGURATION
       ========================================== */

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


    /* ==========================================
       2. SERVICE DEPENDENCIES
       ========================================== */

    private final UserRepository userRepository;

    private final BankAccountService bankAccountService;

    private final TransactionService transactionService;


    /* ==========================================
       3. CONSTRUCTOR
       ========================================== */

    public DashboardController(

            UserRepository userRepository,

            BankAccountService bankAccountService,

            TransactionService transactionService

    ) {

        this.userRepository = userRepository;

        this.bankAccountService = bankAccountService;

        this.transactionService = transactionService;
    }


    /* ==========================================
       4. FINANCIAL DASHBOARD API

       GET /api/user/dashboard?period=30d
       ========================================== */

    @GetMapping("/dashboard")
    @Transactional(readOnly = true)
    public ResponseEntity<?> getDashboard(

            @RequestParam(
                    name = "period",
                    defaultValue = "30d"
            )
            String period,

            Authentication authentication,

            HttpServletRequest request

    ) {


        /* Validate authenticated session. */

        if (!isAuthenticated(authentication)) {

            return unauthorizedResponse();
        }


        HttpSession session =
                request.getSession(false);

        if (session == null) {

            return unauthorizedResponse();
        }


        /* Validate authenticated email. */

        String email = authentication.getName();

        if (!isValidPrincipal(email)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);


        /* Retrieve authenticated customer. */

        List<User> matchingUsers =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        if (matchingUsers.size() != 1) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        User user = matchingUsers.get(0);


        /* Validate account status. */

        if (!user.isAccountActive()) {

            invalidateSession(request);

            return unauthorizedResponse();
        }


        /* Validate email and login eligibility. */

        if (!user.isEmailVerified()
                || !user.canLogin()) {

            invalidateSession(request);

            return unauthorizedResponse();
        }


        /* Validate authenticated role. */

        if (!hasValidRole(authentication, user)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }


        /* Validate analytics period. */

        if (!isValidPeriod(period)) {

            return errorResponse(

                    HttpStatus.BAD_REQUEST,

                    true,

                    "INVALID_ANALYTICS_PERIOD",

                    "Supported periods are 7d, 30d, 90d and 1y.",

                    null
            );
        }


        /* Retrieve customer's actual bank accounts. */

        List<AccountResponse> accounts =
                bankAccountService.getMyAccounts();


        AccountSummary accountSummary =
                calculateAccountSummary(accounts);


        /* Capture one reference time. */

        LocalDateTime now =
                LocalDateTime.now();


        /* Build complete financial dashboard. */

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


    /* ==========================================
       5. ACCOUNT SUMMARY CALCULATION
       ========================================== */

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


        for (AccountResponse account : accounts) {

            if (account == null) {

                throw new IllegalStateException(
                        "Invalid account information."
                );
            }


            String accountType =
                    account.accountType();

            String accountStatus =
                    account.accountStatus();

            BigDecimal balance =
                    account.balance();


            /* Validate currency. */

            if (!CURRENCY.equals(account.currency())) {

                throw new IllegalStateException(
                        "Unsupported account currency."
                );
            }


            /* Validate balance. */

            if (balance == null
                    || balance.signum() < 0) {

                throw new IllegalStateException(
                        "Invalid account balance."
                );
            }


            /* Validate account type. */

            if (!"SAVINGS".equals(accountType)
                    && !"CURRENT".equals(accountType)) {

                throw new IllegalStateException(
                        "Invalid account type."
                );
            }


            /* Validate account status. */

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
             * Closed accounts are excluded from
             * financial balance calculations.
             *
             * Frozen account balances remain included.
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


    /* ==========================================
       6. CREATE COMPLETE FINANCIAL DASHBOARD
       ========================================== */

    private DashboardData createDashboard(

            String period,

            AccountSummary accountSummary,

            LocalDateTime now

    ) {


        /* Calculate current calendar month. */

        LocalDateTime monthStart =
                now.toLocalDate()
                        .withDayOfMonth(1)
                        .atStartOfDay();


        LocalDateTime previousMonthStart =
                monthStart.minusMonths(1);


        /*
         * Calculate current and previous month
         * using actual completed transactions.
         */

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


        /* Calculate monthly comparison messages. */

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


        /* Build financial summary. */

        FinancialSummary summary =
                new FinancialSummary(

                        accountSummary.totalBalance(),

                        monthlyDeposits,

                        monthlyWithdrawals,

                        accountSummary.savingsBalance(),

                        depositComparison,

                        withdrawalComparison
                );


        /* Retrieve recent transactions. */

        List<TransactionSummary> recentTransactions =
                getRecentTransactions();


        /* Calculate selected analytics period. */

        LocalDateTime periodStart =
                calculatePeriodStart(

                        period,

                        now
                );


        /* Generate actual cash flow analytics. */

        List<CashFlowPoint> cashFlow =
                generateCashFlow(

                        period,

                        periodStart,

                        now
                );


        /* Calculate actual period totals. */

        PeriodSummary selectedPeriod =
                getValidatedPeriodSummary(

                        periodStart,

                        now
                );


        /* Generate transaction breakdown. */

        List<SpendingCategory> spendingBreakdown =
                generateTransactionBreakdown(
                        selectedPeriod
                );


        /* Configure service availability. */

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


        /* Return complete dashboard data. */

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

                accountSummary
        );
    }


    /* ==========================================
       7. VALIDATED PERIOD SUMMARY
       ========================================== */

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


        if (summary.totalDeposits() == null

                || summary.totalWithdrawals() == null

                || summary.totalDeposits().signum() < 0

                || summary.totalWithdrawals().signum() < 0) {

            throw new IllegalStateException(
                    "Invalid transaction summary."
            );
        }


        return summary;
    }


    /* ==========================================
       8. MONTHLY COMPARISON
       ========================================== */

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


    /* ==========================================
       9. RECENT TRANSACTIONS
       ========================================== */

    private List<TransactionSummary>
            getRecentTransactions() {


        List<TransactionResponse> transactions =
                transactionService.getMyTransactions(

                        0,

                        RECENT_TRANSACTION_LIMIT

                ).getContent();


        List<TransactionSummary> recentTransactions =
                new ArrayList<>();


        for (TransactionResponse transaction
                : transactions) {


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


            if (transaction.amount() == null

                    || transaction.amount().signum() <= 0

                    || transaction.createdAt() == null) {

                throw new IllegalStateException(
                        "Invalid transaction data."
                );
            }


            String transactionType =
                    transaction.transactionType();


            String category;

            String defaultDescription;


            switch (transactionType) {

                case "DEPOSIT" -> {

                    category = "Deposit";

                    defaultDescription = "Deposit Money";
                }

                case "WITHDRAWAL" -> {

                    category = "Withdrawal";

                    defaultDescription = "Withdrawal Money";
                }

                default -> throw new IllegalStateException(
                        "Unsupported transaction type."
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

                            transaction.amount(),

                            transaction.transactionStatus(),

                            transaction.createdAt(),

                            transaction.maskedAccountNumber(),

                            transaction.accountType()
                    )
            );
        }


        return List.copyOf(
                recentTransactions
        );
    }


    /* ==========================================
       10. ANALYTICS PERIOD CALCULATION
       ========================================== */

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


    /* ==========================================
       11. CASH FLOW ANALYTICS
       ========================================== */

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

                            bucketSummary.totalWithdrawals()
                    )
            );


            cursor = nextDate;
        }


        return List.copyOf(cashFlow);
    }


    /* ==========================================
       12. ANALYTICS BUCKET CALCULATION
       ========================================== */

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


    /* ==========================================
       13. ANALYTICS BUCKET LABEL
       ========================================== */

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


    /* ==========================================
       14. TRANSACTION BREAKDOWN
       ========================================== */

    private List<SpendingCategory>
            generateTransactionBreakdown(

                    PeriodSummary summary

            ) {

        List<SpendingCategory> categories =
                new ArrayList<>();


        if (summary.totalDeposits().signum() > 0) {

            categories.add(

                    new SpendingCategory(

                            "Deposits",

                            summary.totalDeposits()
                    )
            );
        }


        if (summary.totalWithdrawals().signum() > 0) {

            categories.add(

                    new SpendingCategory(

                            "Withdrawals",

                            summary.totalWithdrawals()
                    )
            );
        }


        return List.copyOf(categories);
    }


    /* ==========================================
       15. AUTHENTICATION VALIDATION
       ========================================== */

    private boolean isAuthenticated(

            Authentication authentication

    ) {

        return authentication != null

                && authentication.isAuthenticated()

                && !(authentication
                    instanceof AnonymousAuthenticationToken);
    }


    /* ==========================================
       16. EMAIL PRINCIPAL VALIDATION
       ========================================== */

    private boolean isValidPrincipal(

            String email

    ) {

        if (email == null || email.isBlank()) {

            return false;
        }


        if (email.length() > 254) {

            return false;
        }


        return email.matches(

                "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"
        );
    }


    /* ==========================================
       17. ROLE VALIDATION
       ========================================== */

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


    /* ==========================================
       18. ANALYTICS PERIOD VALIDATION
       ========================================== */

    private boolean isValidPeriod(

            String period

    ) {

        return period != null

                && ALLOWED_PERIODS.contains(period);
    }


    /* ==========================================
       19. SESSION INVALIDATION
       ========================================== */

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

                // Session may already be invalidated.
            }
        }
    }


    /* ==========================================
       20. UNAUTHORIZED RESPONSE
       ========================================== */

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


    /* ==========================================
       21. STANDARD ERROR RESPONSE
       ========================================== */

    private ResponseEntity<ErrorResponse> errorResponse(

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


    /* ==========================================
       22. SECURE JSON RESPONSE
       ========================================== */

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


    /* ==========================================
       23. ACCESS DENIED EXCEPTION
       ========================================== */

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


    /* ==========================================
       24. DATABASE EXCEPTION HANDLING
       ========================================== */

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


    /* ==========================================
       25. FINANCIAL SERVICE EXCEPTION
       ========================================== */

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


    /* ==========================================
       26. GENERAL EXCEPTION HANDLING
       ========================================== */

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


    /* ==========================================
       27. ACCOUNT SUMMARY DTO
       ========================================== */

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


    /* ==========================================
       28. FINANCIAL SUMMARY DTO

       Legacy field names retained for frontend
       compatibility.

       monthlyIncome = Monthly Deposits
       monthlyExpenses = Monthly Withdrawals
       ========================================== */

    public record FinancialSummary(

            BigDecimal totalBalance,

            BigDecimal monthlyIncome,

            BigDecimal monthlyExpenses,

            BigDecimal totalSavings,

            String incomeComparison,

            String expenseComparison

    ) {}


    /* ==========================================
       29. RECENT TRANSACTION DTO
       ========================================== */

    public record TransactionSummary(

            String transactionId,

            String description,

            String category,

            String type,

            BigDecimal amount,

            String status,

            LocalDateTime createdAt,

            String maskedAccountNumber,

            String accountType

    ) {}


    /* ==========================================
       30. VIRTUAL DEBIT CARD DTO
       ========================================== */

    public record DebitCardSummary(

            boolean issued,

            String lastFour,

            String holderName,

            String expiry,

            String status

    ) {}


    /* ==========================================
       31. CASH FLOW ANALYTICS DTO

       income = Deposits
       expenses = Withdrawals
       ========================================== */

    public record CashFlowPoint(

            String label,

            BigDecimal income,

            BigDecimal expenses

    ) {}


    /* ==========================================
       32. TRANSACTION BREAKDOWN DTO
       ========================================== */

    public record SpendingCategory(

            String category,

            BigDecimal amount

    ) {}


    /* ==========================================
       33. SERVICE AVAILABILITY DTO
       ========================================== */

    public record ServiceAvailability(

            boolean accounts,

            boolean transactions,

            boolean transfers,

            boolean deposits,

            boolean withdrawals,

            boolean cards,

            boolean analytics

    ) {}


    /* ==========================================
       34. COMPLETE DASHBOARD DATA DTO
       ========================================== */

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

            AccountSummary accountSummary

    ) {}


    /* ==========================================
       35. DASHBOARD RESPONSE DTO
       ========================================== */

    public record DashboardResponse(

            boolean success,

            boolean authenticated,

            boolean bankingAvailable,

            String errorCode,

            String message,

            DashboardData dashboard

    ) {}


    /* ==========================================
       36. ERROR RESPONSE DTO
       ========================================== */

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


package com.nexabank.controller;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;
import com.nexabank.service.BankAccountService;
import com.nexabank.service.BankAccountService.AccountResponse;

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

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/* ==========================================
   NEXA BANK - FINANCIAL DASHBOARD CONTROLLER
   Version: 3.0
   Email OTP and Bank Account Integration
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

    private final UserRepository userRepository;

    private final BankAccountService bankAccountService;


    /* ==========================================
       2. CONSTRUCTOR
       ========================================== */

    public DashboardController(
            UserRepository userRepository,
            BankAccountService bankAccountService
    ) {

        this.userRepository = userRepository;

        this.bankAccountService = bankAccountService;
    }


    /* ==========================================
       3. FINANCIAL DASHBOARD API

       GET /api/user/dashboard?period=30d
       ========================================== */

    @GetMapping("/dashboard")
    public ResponseEntity<?> getDashboard(

            @RequestParam(
                    name = "period",
                    defaultValue = "30d"
            )
            String period,

            Authentication authentication,

            HttpServletRequest request
    ) {

        // Validate authenticated session.

        if (!isAuthenticated(authentication)) {

            return unauthorizedResponse();
        }

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            return unauthorizedResponse();
        }


        // Extract authenticated email.

        String email = authentication.getName();

        if (!isValidPrincipal(email)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);


        // Retrieve actual authenticated user.

        List<User> matchingUsers =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        if (matchingUsers.size() != 1) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        User user = matchingUsers.get(0);


        // Validate account status.

        if (!user.isAccountActive()) {

            invalidateSession(request);

            return unauthorizedResponse();
        }


        // Validate email verification and terms.

        if (!user.isEmailVerified()
                || !user.canLogin()) {

            invalidateSession(request);

            return unauthorizedResponse();
        }


        // Validate authenticated role.

        if (!hasValidRole(authentication, user)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }


        // Validate analytics period.

        if (!isValidPeriod(period)) {

            return errorResponse(

                    HttpStatus.BAD_REQUEST,

                    true,

                    "INVALID_ANALYTICS_PERIOD",

                    "Supported periods are 7d, 30d, 90d and 1y.",

                    null
            );
        }


        /*
         * Retrieve accounts belonging only to the
         * currently authenticated customer.
         *
         * BankAccountService performs its own
         * authentication and ownership validation.
         */

        List<AccountResponse> accounts =
                bankAccountService.getMyAccounts();


        // Calculate actual financial summary.

        AccountSummary accountSummary =
                calculateAccountSummary(accounts);


        // Build dashboard response.

        DashboardData dashboard =
                createDashboard(
                        period,
                        accountSummary
                );


        DashboardResponse response =
                new DashboardResponse(

                        true,

                        true,

                        true,

                        null,

                        "Bank account dashboard retrieved successfully. "
                        + "Transaction services are not available yet.",

                        dashboard
                );


        return secureResponse(

                HttpStatus.OK,

                response
        );
    }


    /* ==========================================
       4. ACCOUNT SUMMARY CALCULATION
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


            // Validate account currency.

            if (!CURRENCY.equals(account.currency())) {

                throw new IllegalStateException(
                        "Unsupported account currency."
                );
            }


            // Validate balance.

            if (balance == null
                    || balance.signum() < 0) {

                throw new IllegalStateException(
                        "Invalid account balance."
                );
            }


            // Validate account type.

            if (!"SAVINGS".equals(accountType)
                    && !"CURRENT".equals(accountType)) {

                throw new IllegalStateException(
                        "Invalid account type."
                );
            }


            // Validate account status.

            if (!"ACTIVE".equals(accountStatus)
                    && !"FROZEN".equals(accountStatus)
                    && !"CLOSED".equals(accountStatus)) {

                throw new IllegalStateException(
                        "Invalid account status."
                );
            }


            // Count all accounts.

            totalAccounts++;


            // Count accounts by type.

            if ("SAVINGS".equals(accountType)) {

                savingsAccounts++;

            } else {

                currentAccounts++;
            }


            // Count accounts by status.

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
             * Frozen accounts remain included because
             * their funds still belong to the customer.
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
       5. CREATE FINANCIAL DASHBOARD
       ========================================== */

    private DashboardData createDashboard(

            String period,

            AccountSummary accountSummary

    ) {

        /*
         * Only account balances are available.
         *
         * Monthly income and expenses remain null
         * until transaction services are implemented.
         */

        FinancialSummary summary =
                new FinancialSummary(

                        accountSummary.totalBalance(),

                        null,

                        null,

                        accountSummary.savingsBalance(),

                        "Transaction data unavailable",

                        "Transaction data unavailable"
                );


        // Actual backend service availability.

        ServiceAvailability availability =
                new ServiceAvailability(

                        true,   // Accounts

                        false,  // Transactions

                        false,  // Transfers

                        false,  // Deposits

                        false,  // Withdrawals

                        false,  // Cards

                        false   // Analytics
                );


        return new DashboardData(

                CURRENCY,

                period,

                Instant.now(),

                availability,

                summary,

                null,

                List.of(),

                List.of(),

                List.of(),

                accountSummary
        );
    }


    /* ==========================================
       6. AUTHENTICATION VALIDATION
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
       7. EMAIL PRINCIPAL VALIDATION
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
       8. ROLE VALIDATION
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
       9. ANALYTICS PERIOD VALIDATION
       ========================================== */

    private boolean isValidPeriod(
            String period
    ) {

        return period != null

                && ALLOWED_PERIODS.contains(period);
    }


    /* ==========================================
       10. SESSION INVALIDATION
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
       11. UNAUTHORIZED RESPONSE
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
       12. STANDARD ERROR RESPONSE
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
       13. SECURE JSON RESPONSE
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
       14. ACCESS DENIED EXCEPTION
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
       15. DATABASE EXCEPTION HANDLING
       ========================================== */

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse>
            handleDatabaseException(

                    DataAccessException exception

            ) {

        String requestId =
                UUID.randomUUID().toString();


        // Never log sensitive account information.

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
       16. ACCOUNT SERVICE EXCEPTION
       ========================================== */

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse>
            handleAccountServiceException(

                    IllegalStateException exception

            ) {

        String requestId =
                UUID.randomUUID().toString();


        logger.error(

                "Dashboard account service error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );


        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                null,

                "ACCOUNT_SERVICE_UNAVAILABLE",

                "Account information is temporarily unavailable.",

                requestId
        );
    }


    /* ==========================================
       17. GENERAL EXCEPTION HANDLING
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
       18. ACCOUNT SUMMARY DTO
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
       19. FINANCIAL SUMMARY DTO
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
       20. RECENT TRANSACTION DTO
       ========================================== */

    public record TransactionSummary(

            String transactionId,

            String description,

            String category,

            String type,

            BigDecimal amount,

            String status,

            Instant createdAt

    ) {}


    /* ==========================================
       21. VIRTUAL DEBIT CARD DTO
       ========================================== */

    public record DebitCardSummary(

            boolean issued,

            String lastFour,

            String holderName,

            String expiry,

            String status

    ) {}


    /* ==========================================
       22. CASH FLOW ANALYTICS DTO
       ========================================== */

    public record CashFlowPoint(

            String label,

            BigDecimal income,

            BigDecimal expenses

    ) {}


    /* ==========================================
       23. SPENDING BREAKDOWN DTO
       ========================================== */

    public record SpendingCategory(

            String category,

            BigDecimal amount

    ) {}


    /* ==========================================
       24. SERVICE AVAILABILITY DTO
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
       25. COMPLETE DASHBOARD DATA DTO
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
       26. DASHBOARD RESPONSE DTO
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
       27. ERROR RESPONSE DTO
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

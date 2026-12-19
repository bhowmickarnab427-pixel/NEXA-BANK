
package com.nexabank.controller;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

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
   Version: 2.0
   Email OTP Authentication
   ========================================== */

@RestController
@RequestMapping(
        value = "/api/user",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class DashboardController {

    /* ==========================================
       1. LOGGER AND CONFIGURATION
       ========================================== */

    private static final Logger logger =
            LoggerFactory.getLogger(
                    DashboardController.class
            );

    private static final Set<String> ALLOWED_PERIODS =
            Set.of("7d", "30d", "90d", "1y");

    private static final String CURRENCY = "INR";

    private final UserRepository userRepository;

    public DashboardController(
            UserRepository userRepository
    ) {

        this.userRepository = userRepository;
    }

    /* ==========================================
       2. FINANCIAL DASHBOARD API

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

        // Step 1: Validate authenticated session.

        if (!isAuthenticated(authentication)) {

            return unauthorizedResponse();
        }

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            return unauthorizedResponse();
        }

        // Step 2: Extract authenticated email.
        // Never trust a user ID or email supplied
        // by the browser.

        String email = authentication.getName();

        if (!isValidPrincipal(email)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);

        // Step 3: Retrieve actual user from MySQL
        // using the authenticated email address.

        List<User> matchingUsers =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        // Reject missing or duplicate accounts.

        if (matchingUsers.size() != 1) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        User user = matchingUsers.get(0);

        // Step 4: Validate account status.

        if (!user.isAccountActive()) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        // Step 5: Validate email verification,
        // terms acceptance and login eligibility.
        //
        // Mobile verification is not required
        // for Email OTP authentication.

        if (!user.isEmailVerified()
                || !user.canLogin()) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        // Step 6: Validate authenticated role.

        if (!hasValidRole(authentication, user)) {

            invalidateSession(request);

            return unauthorizedResponse();
        }

        // Step 7: Validate analytics period.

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
         * Banking database is not implemented yet.
         *
         * Never generate fake account balances,
         * transaction records, card details or charts.
         *
         * Return an explicit unavailable response
         * until financial services are implemented.
         */

        DashboardData dashboard =
                createUnavailableDashboard(period);

        DashboardResponse response =
                new DashboardResponse(

                        false,

                        true,

                        false,

                        "BANKING_SERVICE_NOT_AVAILABLE",

                        "Financial services are not available yet.",

                        dashboard
                );

        return secureResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                response
        );
    }

    /* ==========================================
       3. AUTHENTICATION VALIDATION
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
       4. EMAIL PRINCIPAL VALIDATION
       ========================================== */

    private boolean isValidPrincipal(String email) {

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
       5. ROLE VALIDATION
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
       6. ANALYTICS PERIOD VALIDATION
       ========================================== */

    private boolean isValidPeriod(String period) {

        return period != null

                && ALLOWED_PERIODS.contains(period);
    }

    /* ==========================================
       7. UNAVAILABLE FINANCIAL DASHBOARD
       ========================================== */

    private DashboardData createUnavailableDashboard(
            String period
    ) {

        FinancialSummary summary =
                new FinancialSummary(

                        null,

                        null,

                        null,

                        null,

                        "Financial data unavailable",

                        "Financial data unavailable"
                );

        ServiceAvailability availability =
                new ServiceAvailability(

                        false,

                        false,

                        false,

                        false,

                        false,

                        false,

                        false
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

                List.of()
        );
    }

    /* ==========================================
       8. SESSION INVALIDATION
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
       9. UNAUTHORIZED RESPONSE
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
       10. STANDARD ERROR RESPONSE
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
       11. SECURE JSON RESPONSE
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
       12. DATABASE EXCEPTION HANDLING
       ========================================== */

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse>
            handleDatabaseException(
                    DataAccessException exception
            ) {

        String requestId =
                UUID.randomUUID().toString();

        // Never log sensitive account details.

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
       13. GENERAL EXCEPTION HANDLING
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
       14. FINANCIAL SUMMARY DTO

       BigDecimal is used instead of double
       for monetary values.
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
       15. RECENT TRANSACTION DTO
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
       16. VIRTUAL DEBIT CARD DTO

       Never expose full card number,
       PIN or CVV through the dashboard.
       ========================================== */

    public record DebitCardSummary(

            boolean issued,

            String lastFour,

            String holderName,

            String expiry,

            String status

    ) {}

    /* ==========================================
       17. CASH FLOW ANALYTICS DTO
       ========================================== */

    public record CashFlowPoint(

            String label,

            BigDecimal income,

            BigDecimal expenses

    ) {}

    /* ==========================================
       18. SPENDING BREAKDOWN DTO
       ========================================== */

    public record SpendingCategory(

            String category,

            BigDecimal amount

    ) {}

    /* ==========================================
       19. SERVICE AVAILABILITY DTO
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
       20. COMPLETE DASHBOARD DATA DTO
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

            List<SpendingCategory> spendingBreakdown

    ) {}

    /* ==========================================
       21. DASHBOARD RESPONSE DTO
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
       22. ERROR RESPONSE DTO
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

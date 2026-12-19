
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/* ==========================================
   NEXA BANK - NOTIFICATION CONTROLLER
   Version: 2.0
   Email OTP Authentication
   ========================================== */

@RestController
@RequestMapping(
        value = "/api/user/notifications",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class NotificationController {

    /* ==========================================
       1. LOGGER AND DEPENDENCIES
       ========================================== */

    private static final Logger logger =
            LoggerFactory.getLogger(
                    NotificationController.class
            );

    private final UserRepository userRepository;

    public NotificationController(
            UserRepository userRepository
    ) {

        this.userRepository = userRepository;
    }

    /* ==========================================
       2. GET USER NOTIFICATIONS

       GET /api/user/notifications
       ========================================== */

    @GetMapping
    public ResponseEntity<?> getNotifications(

            Authentication authentication,

            HttpServletRequest request

    ) {

        Optional<User> authenticatedUser =
                validateAuthenticatedUser(
                        authentication,
                        request
                );

        if (authenticatedUser.isEmpty()) {

            return unauthorizedResponse();
        }

        /*
         * Notification database is not implemented yet.
         *
         * Do not generate fake notifications.
         * Do not report an artificial unread count.
         */

        NotificationResponse response =
                new NotificationResponse(

                        false,

                        true,

                        false,

                        "NOTIFICATION_SERVICE_UNAVAILABLE",

                        "Notification service is not available yet.",

                        List.of(),

                        null
                );

        return secureResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                response
        );
    }

    /* ==========================================
       3. MARK ALL NOTIFICATIONS AS READ

       POST /api/user/notifications/read-all
       ========================================== */

    @PostMapping("/read-all")
    public ResponseEntity<?> markAllNotificationsRead(

            Authentication authentication,

            HttpServletRequest request

    ) {

        /*
         * CSRF validation is handled by
         * Spring Security.
         *
         * The browser must provide a valid
         * X-CSRF-TOKEN request header.
         */

        Optional<User> authenticatedUser =
                validateAuthenticatedUser(

                        authentication,

                        request
                );

        if (authenticatedUser.isEmpty()) {

            return unauthorizedResponse();
        }

        /*
         * Future implementation:
         *
         * Update only notifications belonging
         * to the authenticated user's ID.
         *
         * Execute the update inside a database
         * transaction.
         *
         * Return success only after the update
         * has been committed successfully.
         */

        MarkReadResponse response =
                new MarkReadResponse(

                        false,

                        true,

                        false,

                        "NOTIFICATION_SERVICE_UNAVAILABLE",

                        "Notifications cannot be updated yet.",

                        null,

                        null
                );

        return secureResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                response
        );
    }

    /* ==========================================
       4. AUTHENTICATED USER VALIDATION
       ========================================== */

    private Optional<User> validateAuthenticatedUser(

            Authentication authentication,

            HttpServletRequest request

    ) {

        // Step 1: Validate authentication.

        if (!isAuthenticated(authentication)) {

            return Optional.empty();
        }

        // Step 2: Require existing server-side session.

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            invalidateSession(request);

            return Optional.empty();
        }

        // Step 3: Extract authenticated email.
        //
        // AuthService now stores the verified email
        // as the authentication principal.

        String email = authentication.getName();

        if (!isValidPrincipal(email)) {

            invalidateSession(request);

            return Optional.empty();
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);

        // Step 4: Retrieve actual user from MySQL.
        //
        // Never trust a user ID, email or mobile
        // number supplied by the browser.

        List<User> matchingUsers =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        // Reject missing or duplicate accounts.

        if (matchingUsers.size() != 1) {

            invalidateSession(request);

            return Optional.empty();
        }

        User user = matchingUsers.get(0);

        // Step 5: Validate account status.

        if (!user.isAccountActive()) {

            invalidateSession(request);

            return Optional.empty();
        }

        // Step 6: Validate email verification,
        // terms acceptance and login eligibility.
        //
        // Mobile verification is not required
        // for Email OTP authentication.

        if (!user.isEmailVerified()
                || !user.canLogin()) {

            invalidateSession(request);

            return Optional.empty();
        }

        // Step 7: Validate role and authorities.

        if (!hasValidRole(authentication, user)) {

            invalidateSession(request);

            return Optional.empty();
        }

        return Optional.of(user);
    }

    /* ==========================================
       5. AUTHENTICATION VALIDATION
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
       6. EMAIL PRINCIPAL VALIDATION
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
       7. ROLE-BASED ACCESS VALIDATION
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
       8. INVALID SESSION CLEANUP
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

        // Never log private notification content,
        // emails, mobile numbers, OTPs or tokens.

        logger.error(

                "Notification database error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                null,

                "DATABASE_UNAVAILABLE",

                "Notification service is temporarily unavailable.",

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

                "Unexpected notification error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.INTERNAL_SERVER_ERROR,

                null,

                "INTERNAL_SERVER_ERROR",

                "Unable to process your notification request.",

                requestId
        );
    }

    /* ==========================================
       14. NOTIFICATION TYPE ENUM
       ========================================== */

    public enum NotificationType {

        ACCOUNT,

        SECURITY,

        TRANSACTION,

        TRANSFER,

        DEPOSIT,

        WITHDRAWAL,

        CARD,

        SYSTEM
    }

    /* ==========================================
       15. NOTIFICATION RESPONSE ITEM DTO
       ========================================== */

    public record NotificationItem(

            Long id,

            String title,

            String message,

            NotificationType type,

            boolean read,

            Instant createdAt,

            Instant readAt

    ) {}

    /* ==========================================
       16. NOTIFICATION LIST RESPONSE DTO
       ========================================== */

    public record NotificationResponse(

            boolean success,

            boolean authenticated,

            boolean notificationsAvailable,

            String errorCode,

            String message,

            List<NotificationItem> notifications,

            Long unreadCount

    ) {}

    /* ==========================================
       17. MARK ALL READ RESPONSE DTO
       ========================================== */

    public record MarkReadResponse(

            boolean success,

            boolean authenticated,

            boolean notificationsAvailable,

            String errorCode,

            String message,

            Long updatedCount,

            Long unreadCount

    ) {}

    /* ==========================================
       18. ERROR RESPONSE DTO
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
   END OF NEXA BANK NOTIFICATION CONTROLLER
   ========================================== */

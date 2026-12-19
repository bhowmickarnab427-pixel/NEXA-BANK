
package com.nexabank.controller;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.Locale;

/* ==========================================
   NEXA BANK - USER PROFILE CONTROLLER
   Version: 2.0
   Email OTP Authentication
   ========================================== */

@RestController
@RequestMapping(
        value = "/api/user",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class UserController {

    /* ==========================================
       1. LOGGER AND DEPENDENCIES
       ========================================== */

    private static final Logger logger =
            LoggerFactory.getLogger(UserController.class);

    private final UserRepository userRepository;

    public UserController(UserRepository userRepository) {

        this.userRepository = userRepository;
    }

    /* ==========================================
       2. AUTHENTICATED USER PROFILE API

       GET /api/user/me
       ========================================== */

    @GetMapping("/me")
    public ResponseEntity<?> getCurrentUser(

            Authentication authentication,

            HttpServletRequest request,

            HttpServletResponse response

    ) {

        // Step 1: Validate authentication.

        if (!isAuthenticated(authentication)) {

            return unauthorizedResponse();
        }

        // Step 2: Validate existing HTTP session.

        HttpSession session = request.getSession(false);

        if (session == null) {

            return unauthorizedResponse();
        }

        // Step 3: Extract authenticated email.
        // AuthService now uses verified email
        // as the authentication principal.

        String email = authentication.getName();

        if (!isValidPrincipal(email)) {

            invalidateSession(request, response);

            return unauthorizedResponse();
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);

        // Step 4: Retrieve authenticated user
        // using the verified email address.
        //
        // Never trust email, mobile or user ID
        // supplied by the browser.

        List<User> matchingUsers =
                userRepository.findByEmailIgnoreCase(email);

        // Reject missing or duplicate accounts.

        if (matchingUsers.size() != 1) {

            invalidateSession(request, response);

            return unauthorizedResponse();
        }

        User user = matchingUsers.get(0);

        // Step 5: Validate account status.

        if (!user.isAccountActive()) {

            invalidateSession(request, response);

            return unauthorizedResponse();
        }

        // Step 6: Validate email verification,
        // terms acceptance and login eligibility.
        //
        // Mobile verification is not required
        // for email OTP authentication.

        if (!user.isEmailVerified()
                || !user.canLogin()) {

            invalidateSession(request, response);

            return unauthorizedResponse();
        }

        // Step 7: Validate role and authorities.

        if (!hasValidRole(authentication, user)) {

            invalidateSession(request, response);

            return unauthorizedResponse();
        }

        // Step 8: Build restricted profile DTO.
        // Never serialize the complete User entity.

        UserProfile profile = createUserProfile(user);

        ProfileResponse profileResponse =
                new ProfileResponse(

                        true,

                        true,

                        "User profile retrieved successfully.",

                        profile
                );

        // Step 9: Return secure JSON response.

        return secureResponse(

                HttpStatus.OK,

                profileResponse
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
       5. ROLE BASED ACCESS VALIDATION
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

        if (authentication.getAuthorities() == null

                || authentication.getAuthorities().size() != 1) {

            return false;
        }

        return authentication

                .getAuthorities()

                .stream()

                .map(GrantedAuthority::getAuthority)

                .anyMatch(expectedAuthority::equals);
    }

    /* ==========================================
       6. SECURE USER PROFILE DTO MAPPING
       ========================================== */

    private UserProfile createUserProfile(User user) {

        return new UserProfile(

                user.getId(),

                user.getFullName(),

                maskEmail(user.getEmail()),

                maskMobile(user.getMobile()),

                user.isEmailVerified(),

                user.isMobileVerified(),

                user.getRole().name(),

                user.getAccountStatus().name(),

                user.isTermsAccepted(),

                user.getCreatedAt(),

                user.getLastLogin()
        );
    }

    /* ==========================================
       7. MOBILE NUMBER MASKING
       ========================================== */

    private String maskMobile(String mobile) {

        if (mobile == null

                || !mobile.matches(
                        "^\\+91[6-9][0-9]{9}$"
                )) {

            return "Unavailable";
        }

        return "+91******"

                + mobile.substring(
                        mobile.length() - 4
                );
    }

    /* ==========================================
       8. EMAIL ADDRESS MASKING
       ========================================== */

    private String maskEmail(String email) {

        if (email == null || email.isBlank()) {

            return "Unavailable";
        }

        int separator = email.lastIndexOf('@');

        if (separator <= 0

                || separator >= email.length() - 1) {

            return "Unavailable";
        }

        String localPart =
                email.substring(0, separator);

        String domain =
                email.substring(separator + 1);

        int firstCharacterEnd =
                localPart.offsetByCodePoints(0, 1);

        return localPart.substring(
                        0,
                        firstCharacterEnd
                )

                + "***@"

                + domain;
    }

    /* ==========================================
       9. INVALID SESSION CLEANUP
       ========================================== */

    private void invalidateSession(

            HttpServletRequest request,

            HttpServletResponse response

    ) {

        // Clear current authentication.

        SecurityContextHolder.clearContext();

        // Invalidate existing server-side session.

        HttpSession session =
                request.getSession(false);

        if (session != null) {

            try {

                session.invalidate();

            } catch (IllegalStateException ignored) {

                // Session already invalidated.
            }
        }

        // Remove configured session cookie.

        Cookie cookie = new Cookie(

                "JSESSIONID",

                ""
        );

        cookie.setMaxAge(0);

        cookie.setPath("/");

        cookie.setHttpOnly(true);

        cookie.setSecure(request.isSecure());

        cookie.setAttribute(
                "SameSite",
                "Lax"
        );

        response.addCookie(cookie);
    }

    /* ==========================================
       10. UNAUTHORIZED RESPONSE
       ========================================== */

    private ResponseEntity<ErrorResponse>
            unauthorizedResponse() {

        ErrorResponse error = new ErrorResponse(

                false,

                false,

                "AUTHENTICATION_REQUIRED",

                "Your session is no longer valid. Please login again.",

                null
        );

        return secureResponse(

                HttpStatus.UNAUTHORIZED,

                error
        );
    }

    /* ==========================================
       11. SECURE RESPONSE HEADERS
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

        // Never log email, mobile, OTP,
        // credentials or authentication tokens.

        logger.error(

                "User profile database error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );

        ErrorResponse error = new ErrorResponse(

                false,

                null,

                "DATABASE_UNAVAILABLE",

                "Profile service is temporarily unavailable. " +
                        "Please try again later.",

                requestId
        );

        return secureResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                error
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

                "Unexpected profile error. Request ID: {}, Type: {}",

                requestId,

                exception.getClass().getSimpleName()
        );

        ErrorResponse error = new ErrorResponse(

                false,

                null,

                "INTERNAL_SERVER_ERROR",

                "Unable to retrieve your profile. " +
                        "Please try again later.",

                requestId
        );

        return secureResponse(

                HttpStatus.INTERNAL_SERVER_ERROR,

                error
        );
    }

    /* ==========================================
       14. USER PROFILE RESPONSE DTO
       ========================================== */

    public record UserProfile(

            Long id,

            String fullName,

            String maskedEmail,

            String maskedMobile,

            boolean emailVerified,

            boolean mobileVerified,

            String role,

            String accountStatus,

            boolean termsAccepted,

            LocalDateTime createdAt,

            LocalDateTime lastLogin

    ) {}

    /* ==========================================
       15. SUCCESS RESPONSE DTO
       ========================================== */

    public record ProfileResponse(

            boolean success,

            boolean authenticated,

            String message,

            UserProfile user

    ) {}

    /* ==========================================
       16. ERROR RESPONSE DTO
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
   END OF NEXA BANK USER CONTROLLER
   ========================================== */

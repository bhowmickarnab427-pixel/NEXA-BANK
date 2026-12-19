
package com.nexabank.controller;

// ==========================================
// NEXA BANK - AUTHENTICATION REST CONTROLLER
// ==========================================

import com.nexabank.service.AuthService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.security.web.csrf.CsrfToken;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(
    value = "/api/auth",
    produces = MediaType.APPLICATION_JSON_VALUE
)
public class AuthController {

    // ======================================
    // LOGGER
    // ======================================

    private static final Logger logger =
        LoggerFactory.getLogger(AuthController.class);

    // ======================================
    // VALIDATION PATTERNS
    // ======================================

    private static final String MOBILE_PATTERN =
        "^(\\+91)?[6-9][0-9]{9}$";

    private static final String OTP_PATTERN =
        "^[0-9]{6}$";

    private static final String TOKEN_PATTERN =
        "^[A-Za-z0-9_-]{43}$";

    private static final String CHALLENGE_PATTERN =
        "^[0-9a-fA-F]{8}-"
        + "[0-9a-fA-F]{4}-"
        + "[0-9a-fA-F]{4}-"
        + "[0-9a-fA-F]{4}-"
        + "[0-9a-fA-F]{12}$";

    // ======================================
    // AUTHENTICATION SERVICE
    // ======================================

    private final AuthService authService;

    public AuthController(AuthService authService) {

        this.authService = authService;

    }

    // ======================================
    // 1. SEND OTP REQUEST DTO
    // ======================================

    public record SendOtpRequest(

        @NotBlank(message = "Full name is required.")

        @Size(
            min = 2,
            max = 100,
            message = "Full name must contain 2 to 100 characters."
        )

        String fullName,

        @NotBlank(message = "Email address is required.")

        @Email(message = "Enter a valid email address.")

        @Size(
            max = 254,
            message = "Email address is too long."
        )

        String email,

        @NotBlank(message = "Mobile number is required.")

        @Pattern(
            regexp = MOBILE_PATTERN,
            message = "Enter a valid Indian mobile number."
        )

        String mobile,

        @AssertTrue(
            message = "Terms and conditions must be accepted."
        )

        boolean termsAccepted

    ) {}

    // ======================================
    // 2. RESEND OTP REQUEST DTO
    // ======================================

    public record ResendOtpRequest(

        @NotBlank(message = "Mobile number is required.")

        @Pattern(
            regexp = MOBILE_PATTERN,
            message = "Invalid mobile number."
        )

        String mobile,

        @NotBlank(message = "OTP challenge is required.")

        @Pattern(
            regexp = CHALLENGE_PATTERN,
            message = "Invalid OTP challenge."
        )

        String challengeId

    ) {}

    // ======================================
    // 3. VERIFY OTP REQUEST DTO
    // ======================================

    public record VerifyOtpRequest(

        @NotBlank(message = "Mobile number is required.")

        @Pattern(
            regexp = MOBILE_PATTERN,
            message = "Invalid mobile number."
        )

        String mobile,

        @NotBlank(message = "OTP challenge is required.")

        @Pattern(
            regexp = CHALLENGE_PATTERN,
            message = "Invalid OTP challenge."
        )

        String challengeId,

        @NotBlank(message = "OTP is required.")

        @Pattern(
            regexp = OTP_PATTERN,
            message = "Enter a valid 6-digit OTP."
        )

        String otp

    ) {}

    // ======================================
    // 4. EMAIL VERIFICATION REQUEST DTO
    // ======================================

    public record VerifyEmailRequest(

        @NotNull(message = "User ID is required.")

        @Positive(message = "Invalid user ID.")

        Long userId,

        @NotBlank(
            message = "Verification token is required."
        )

        @Pattern(
            regexp = TOKEN_PATTERN,
            message = "Invalid verification token."
        )

        String token

    ) {}

    // ======================================
    // 5. GET CSRF TOKEN
    // ======================================

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, Object>>
        getCsrfToken(CsrfToken csrfToken) {

        return respond(

            HttpStatus.OK,

            Map.of(

                "success", true,

                "token", csrfToken.getToken(),

                "headerName", csrfToken.getHeaderName(),

                "parameterName", csrfToken.getParameterName()

            )

        );

    }

    // ======================================
    // 6. SEND REAL MOBILE OTP
    // ======================================

    @PostMapping(
        value = "/send-otp",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<Map<String, Object>> sendOtp(

        @Valid @RequestBody SendOtpRequest body,

        HttpServletRequest request

    ) {

        Map<String, Object> result =

            authService.sendOtp(

                body.fullName(),

                body.email(),

                body.mobile(),

                body.termsAccepted(),

                request

            );

        return respond(

            isSuccessful(result)

                ? HttpStatus.OK

                : HttpStatus.BAD_REQUEST,

            result

        );

    }

    // ======================================
    // 7. RESEND REAL MOBILE OTP
    // ======================================

    @PostMapping(
        value = "/resend-otp",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<Map<String, Object>> resendOtp(

        @Valid @RequestBody ResendOtpRequest body,

        HttpServletRequest request

    ) {

        Map<String, Object> result =

            authService.resendOtp(

                body.mobile(),

                body.challengeId(),

                request

            );

        return respond(

            isSuccessful(result)

                ? HttpStatus.OK

                : HttpStatus.BAD_REQUEST,

            result

        );

    }

    // ======================================
    // 8. VERIFY MOBILE OTP
    // ======================================

    @PostMapping(
        value = "/verify-otp",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<Map<String, Object>> verifyOtp(

        @Valid @RequestBody VerifyOtpRequest body,

        HttpServletRequest request,

        HttpServletResponse response

    ) {

        Map<String, Object> result =

            authService.verifyOtp(

                body.mobile(),

                body.challengeId(),

                body.otp(),

                request,

                response

            );

        if (!isSuccessful(result)) {

            Object remaining =
                result.get("attemptsRemaining");

            if (

                remaining instanceof Number number

                && number.intValue() == 0

            ) {

                return respond(

                    HttpStatus.TOO_MANY_REQUESTS,

                    result

                );

            }

            return respond(

                HttpStatus.BAD_REQUEST,

                result

            );

        }

        // A successful OTP does not necessarily
        // mean the user is fully authenticated.
        //
        // First-time users must verify their email.

        return respond(

            HttpStatus.OK,

            result

        );

    }

    // ======================================
    // 9. VERIFY EMAIL ADDRESS
    // ======================================

    @PostMapping(
        value = "/verify-email",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<Map<String, Object>> verifyEmail(

        @Valid @RequestBody VerifyEmailRequest body

    ) {

        Map<String, Object> result =

            authService.verifyEmail(

                body.userId(),

                body.token()

            );

        // Email verification alone never creates
        // an authenticated user session.

        return respond(

            isSuccessful(result)

                ? HttpStatus.OK

                : HttpStatus.BAD_REQUEST,

            result

        );

    }

    // ======================================
    // 10. RESEND VERIFICATION EMAIL
    // ======================================

    @PostMapping("/resend-email")
    public ResponseEntity<Map<String, Object>>
        resendVerificationEmail(

            HttpServletRequest request

        ) {

        // The user ID is obtained from the
        // verified pending session by AuthService.
        //
        // Never accept an arbitrary user ID
        // or email address from the frontend.

        Map<String, Object> result =

            authService.resendVerificationEmail(
                request
            );

        return respond(

            isSuccessful(result)

                ? HttpStatus.OK

                : HttpStatus.BAD_REQUEST,

            result

        );

    }

    // ======================================
    // 11. COMPLETE AUTHENTICATION
    // ======================================

    @PostMapping("/complete-login")
    public ResponseEntity<Map<String, Object>> completeLogin(

        HttpServletRequest request,

        HttpServletResponse response

    ) {

        Map<String, Object> result =

            authService.completeLogin(

                request,

                response

            );

        boolean authenticated =

            Boolean.TRUE.equals(

                result.get("authenticated")

            );

        if (

            isSuccessful(result)

            && authenticated

        ) {

            return respond(

                HttpStatus.OK,

                result

            );

        }

        return respond(

            HttpStatus.FORBIDDEN,

            result

        );

    }

    // ======================================
    // 12. CHECK AUTHENTICATION RESULT
    // ======================================

    private boolean isSuccessful(

        Map<String, Object> result

    ) {

        return Boolean.TRUE.equals(

            result.get("success")

        );

    }

    // ======================================
    // 13. SECURE RESPONSE BUILDER
    // ======================================

    private ResponseEntity<Map<String, Object>> respond(

        HttpStatus status,

        Map<String, Object> body

    ) {

        return ResponseEntity

            .status(status)

            .contentType(MediaType.APPLICATION_JSON)

            .cacheControl(CacheControl.noStore())

            .header("Pragma", "no-cache")

            .header("Expires", "0")

            .body(body);

    }

    // ======================================
    // 14. STANDARD ERROR RESPONSE
    // ======================================

    private ResponseEntity<Map<String, Object>> error(

        HttpStatus status,

        String errorCode,

        String message

    ) {

        return respond(

            status,

            Map.of(

                "success", false,

                "errorCode", errorCode,

                "message", message

            )

        );

    }

    // ======================================
    // 15. REQUEST VALIDATION EXCEPTION
    // ======================================

    @ExceptionHandler(
        MethodArgumentNotValidException.class
    )
    public ResponseEntity<Map<String, Object>>
        handleValidationException(

            MethodArgumentNotValidException exception

        ) {

        Map<String, String> fieldErrors =
            new LinkedHashMap<>();

        exception.getBindingResult()

            .getFieldErrors()

            .forEach(fieldError -> {

                String message =
                    fieldError.getDefaultMessage();

                fieldErrors.putIfAbsent(

                    fieldError.getField(),

                    message == null

                        ? "Invalid field value."

                        : message

                );

            });

        return respond(

            HttpStatus.BAD_REQUEST,

            Map.of(

                "success", false,

                "errorCode", "VALIDATION_FAILED",

                "message",
                "Please check the information you entered.",

                "errors", fieldErrors

            )

        );

    }

    // ======================================
    // 16. INVALID JSON REQUEST
    // ======================================

    @ExceptionHandler(
        HttpMessageNotReadableException.class
    )
    public ResponseEntity<Map<String, Object>>
        handleInvalidJson(

            HttpMessageNotReadableException exception

        ) {

        // Never return the raw request body,
        // parser details, OTP or verification token.

        return error(

            HttpStatus.BAD_REQUEST,

            "INVALID_REQUEST",

            "Invalid request data."

        );

    }

    // ======================================
    // 17. INVALID ARGUMENT EXCEPTION
    // ======================================

    @ExceptionHandler(
        IllegalArgumentException.class
    )
    public ResponseEntity<Map<String, Object>>
        handleIllegalArgument(

            IllegalArgumentException exception

        ) {

        return error(

            HttpStatus.BAD_REQUEST,

            "INVALID_INPUT",

            "Invalid authentication information."

        );

    }

    // ======================================
    // 18. AUTHENTICATION STATE EXCEPTION
    // ======================================

    @ExceptionHandler(
        IllegalStateException.class
    )
    public ResponseEntity<Map<String, Object>>
        handleIllegalState(

            IllegalStateException exception

        ) {

        String message = exception.getMessage();

        if (message == null) {

            return internalServerError();

        }

        // ==================================
        // RATE LIMIT EXCEEDED
        // ==================================

        if (

            message.startsWith("Too many")

            || message.startsWith("Maximum")

        ) {

            return error(

                HttpStatus.TOO_MANY_REQUESTS,

                "RATE_LIMIT_EXCEEDED",

                "Too many requests or attempts. Please try again later."

            );

        }

        // ==================================
        // RESEND COOLDOWN
        // ==================================

        if (message.startsWith("Please wait")) {

            return error(

                HttpStatus.TOO_MANY_REQUESTS,

                "RESEND_COOLDOWN",

                "Please wait before requesting another code or email."

            );

        }

        // ==================================
        // OTP SESSION EXPIRED
        // ==================================

        if (message.startsWith("OTP session expired")) {

            return error(

                HttpStatus.BAD_REQUEST,

                "OTP_SESSION_EXPIRED",

                "OTP session expired. Please request a new OTP."

            );

        }

        // ==================================
        // PENDING LOGIN SESSION EXPIRED
        // ==================================

        if (message.startsWith("Login session expired")) {

            return error(

                HttpStatus.BAD_REQUEST,

                "LOGIN_SESSION_EXPIRED",

                "Login session expired. Please start again."

            );

        }

        // ==================================
        // BLOCKED OR INACTIVE ACCOUNT
        // ==================================

        if (message.equals("Account is unavailable.")) {

            return error(

                HttpStatus.FORBIDDEN,

                "ACCOUNT_UNAVAILABLE",

                "Account access is unavailable."

            );

        }

        // ==================================
        // ALREADY AUTHENTICATED
        // ==================================

        if (message.startsWith("Please logout")) {

            return error(

                HttpStatus.CONFLICT,

                "ALREADY_AUTHENTICATED",

                "Please logout before starting a new login."

            );

        }

        // ==================================
        // EMAIL ALREADY VERIFIED
        // ==================================

        if (message.equals("Email is already verified.")) {

            return error(

                HttpStatus.CONFLICT,

                "EMAIL_ALREADY_VERIFIED",

                "Email is already verified. Please complete your login."

            );

        }

        // ==================================
        // VERIFICATION REQUIREMENTS
        // ==================================

        if (

            message.equals("Mobile verification is required.")

            || message.equals("Terms acceptance is required.")

        ) {

            return error(

                HttpStatus.FORBIDDEN,

                "VERIFICATION_REQUIRED",

                "Complete the required account verification."

            );

        }

        // ==================================
        // SMS OR EMAIL PROVIDER FAILURE
        // ==================================

        if (

            message.startsWith("Unable")

            || message.startsWith("Email could not")

        ) {

            return error(

                HttpStatus.SERVICE_UNAVAILABLE,

                "SERVICE_UNAVAILABLE",

                "Authentication service is temporarily unavailable. Please try again later."

            );

        }

        // Unknown internal errors must not
        // expose configuration or security details.

        return internalServerError();

    }

    // ======================================
    // 19. DATABASE CONSTRAINT EXCEPTION
    // ======================================

    @ExceptionHandler(
        DataIntegrityViolationException.class
    )
    public ResponseEntity<Map<String, Object>>
        handleDatabaseConflict(

            DataIntegrityViolationException exception

        ) {

        logger.warn(

            "Authentication database constraint conflict."

        );

        return error(

            HttpStatus.CONFLICT,

            "DATABASE_CONFLICT",

            "The request could not be completed. Please try again."

        );

    }

    // ======================================
    // 20. DATABASE SERVICE FAILURE
    // ======================================

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>>
        handleDatabaseFailure(

            DataAccessException exception

        ) {

        logger.warn(

            "Authentication database operation failed."

        );

        return error(

            HttpStatus.SERVICE_UNAVAILABLE,

            "DATABASE_UNAVAILABLE",

            "Authentication service is temporarily unavailable."

        );

    }

    // ======================================
    // 21. INTERNAL SERVER ERROR
    // ======================================

    private ResponseEntity<Map<String, Object>>
        internalServerError() {

        String requestId =
            UUID.randomUUID().toString();

        logger.error(

            "Authentication operation failed. Reference: {}",

            requestId

        );

        return respond(

            HttpStatus.INTERNAL_SERVER_ERROR,

            Map.of(

                "success", false,

                "errorCode", "INTERNAL_SERVER_ERROR",

                "message",
                "Something went wrong. Please try again later.",

                "requestId", requestId

            )

        );

    }

    // ======================================
    // 22. UNEXPECTED EXCEPTION HANDLER
    // ======================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>>
        handleUnexpectedException(

            Exception exception

        ) {

        // Do not expose stack traces, database
        // queries, SMTP credentials, mobile numbers,
        // OTP values or verification tokens.

        return internalServerError();

    }

}

// ==========================================
// END OF NEXA BANK AUTH CONTROLLER
// ==========================================


package com.nexabank.controller;

import com.nexabank.service.AuthService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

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

    private static final Logger logger =
            LoggerFactory.getLogger(AuthController.class);

    private static final String MOBILE_PATTERN =
            "^(\\+91)?[6-9][0-9]{9}$";

    private static final String OTP_PATTERN =
            "^[0-9]{6}$";

    private static final String CHALLENGE_PATTERN =
            "^[0-9a-fA-F]{8}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{12}$";

    private final AuthService authService;

    public AuthController(AuthService authService) {

        this.authService = authService;
    }

    // ======================================
    // 1. SEND EMAIL OTP REQUEST
    // ======================================

    public record SendOtpRequest(

            @NotBlank(message = "Full name is required.")
            @Size(
                    min = 2,
                    max = 100,
                    message = "Enter a valid full name."
            )
            String fullName,

            @NotBlank(message = "Email is required.")
            @Email(message = "Enter a valid email address.")
            @Size(max = 254)
            String email,

            @NotBlank(message = "Mobile number is required.")
            @Pattern(
                    regexp = MOBILE_PATTERN,
                    message = "Enter a valid Indian mobile number."
            )
            String mobile,

            @AssertTrue(
                    message = "Please accept terms and conditions."
            )
            boolean termsAccepted

    ) {}

    // ======================================
    // 2. RESEND EMAIL OTP REQUEST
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
    // 3. VERIFY EMAIL OTP REQUEST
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
    // 4. GET CSRF TOKEN
    // ======================================

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, Object>> getCsrfToken(
            CsrfToken csrfToken) {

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
    // 5. SEND REAL EMAIL OTP
    // ======================================

    @PostMapping(
            value = "/send-otp",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<Map<String, Object>> sendOtp(

            @Valid @RequestBody SendOtpRequest body,

            HttpServletRequest request) {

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
    // 6. RESEND REAL EMAIL OTP
    // ======================================

    @PostMapping(
            value = "/resend-otp",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<Map<String, Object>> resendOtp(

            @Valid @RequestBody ResendOtpRequest body,

            HttpServletRequest request) {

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
    // 7. VERIFY REAL EMAIL OTP
    // ======================================

    @PostMapping(
            value = "/verify-otp",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<Map<String, Object>> verifyOtp(

            @Valid @RequestBody VerifyOtpRequest body,

            HttpServletRequest request,

            HttpServletResponse response) {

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

            if (remaining instanceof Number number
                    && number.intValue() == 0) {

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

        return respond(
                HttpStatus.OK,
                result
        );
    }

    // ======================================
    // 8. RETIRED EMAIL LINK ENDPOINT
    // ======================================

    @PostMapping("/verify-email")
    public ResponseEntity<Map<String, Object>> verifyEmail() {

        return legacyEndpointResponse();
    }

    // ======================================
    // 9. RETIRED EMAIL RESEND ENDPOINT
    // ======================================

    @PostMapping("/resend-email")
    public ResponseEntity<Map<String, Object>>
            resendVerificationEmail() {

        return legacyEndpointResponse();
    }

    // ======================================
    // 10. RETIRED COMPLETE LOGIN ENDPOINT
    // ======================================

    @PostMapping("/complete-login")
    public ResponseEntity<Map<String, Object>>
            completeLogin() {

        return legacyEndpointResponse();
    }

    private ResponseEntity<Map<String, Object>>
            legacyEndpointResponse() {

        return error(
                HttpStatus.GONE,
                "LEGACY_AUTH_DISABLED",
                "Please use the new email OTP login."
        );
    }

    // ======================================
    // 11. CHECK AUTHENTICATION RESULT
    // ======================================

    private boolean isSuccessful(
            Map<String, Object> result) {

        return Boolean.TRUE.equals(
                result.get("success")
        );
    }

    // ======================================
    // 12. SECURE RESPONSE BUILDER
    // ======================================

    private ResponseEntity<Map<String, Object>> respond(

            HttpStatus status,

            Map<String, Object> body) {

        return ResponseEntity
                .status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .header("Expires", "0")
                .body(body);
    }

    // ======================================
    // 13. STANDARD ERROR RESPONSE
    // ======================================

    private ResponseEntity<Map<String, Object>> error(

            HttpStatus status,

            String errorCode,

            String message) {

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
    // 14. VALIDATION EXCEPTION
    // ======================================

    @ExceptionHandler(
            MethodArgumentNotValidException.class
    )
    public ResponseEntity<Map<String, Object>>
            handleValidationException(

            MethodArgumentNotValidException exception) {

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
    // 15. INVALID JSON REQUEST
    // ======================================

    @ExceptionHandler(
            HttpMessageNotReadableException.class
    )
    public ResponseEntity<Map<String, Object>>
            handleInvalidJson(

            HttpMessageNotReadableException exception) {

        return error(
                HttpStatus.BAD_REQUEST,
                "INVALID_REQUEST",
                "Invalid request data."
        );
    }

    // ======================================
    // 16. INVALID ARGUMENT
    // ======================================

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>>
            handleIllegalArgument(

            IllegalArgumentException exception) {

        return error(
                HttpStatus.BAD_REQUEST,
                "INVALID_INPUT",
                "Invalid authentication information."
        );
    }

    // ======================================
    // 17. AUTHENTICATION STATE EXCEPTION
    // ======================================

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>>
            handleIllegalState(

            IllegalStateException exception) {

        String message = exception.getMessage();

        if (message == null) {

            return internalServerError();
        }

        // Rate limiting

        if (message.startsWith("Too many")
                || message.startsWith("Maximum")
                || message.startsWith("OTP send limit")
                || message.startsWith("OTP attempt limit")) {

            return error(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMIT_EXCEEDED",
                    "Too many requests or attempts. Please try again later."
            );
        }

        // Resend cooldown

        if (message.startsWith("Please wait")) {

            return error(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RESEND_COOLDOWN",
                    "Please wait before requesting another OTP."
            );
        }

        // Invalid or expired challenge

        if (message.startsWith("OTP session expired")
                || message.startsWith("Invalid OTP challenge")) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "OTP_SESSION_EXPIRED",
                    "OTP session expired. Please request a new OTP."
            );
        }

        // Account unavailable

        if (message.equals("Account is unavailable.")
                || message.equals("Account unavailable.")
                || message.equals(
                        "Account requires manual verification.")) {

            return error(
                    HttpStatus.FORBIDDEN,
                    "ACCOUNT_UNAVAILABLE",
                    "Account access is unavailable."
            );
        }

        // Registration conflict

        if (message.equals(
                "Unable to register with these details.")) {

            return error(
                    HttpStatus.CONFLICT,
                    "REGISTRATION_CONFLICT",
                    "Unable to register with these details."
            );
        }

        // Already authenticated

        if (message.startsWith("Please logout")) {

            return error(
                    HttpStatus.CONFLICT,
                    "ALREADY_AUTHENTICATED",
                    "Please logout before starting a new login."
            );
        }

        // Email delivery failure

        if (message.startsWith("Unable to send email OTP")) {

            return error(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "EMAIL_DELIVERY_FAILED",
                    "Unable to send email OTP. Please try again later."
            );
        }

        // Authentication service failure

        if (message.startsWith("Unable")
                || message.equals("Authentication failed.")) {

            return error(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "SERVICE_UNAVAILABLE",
                    "Authentication service is temporarily unavailable."
            );
        }

        return internalServerError();
    }

    // ======================================
    // 18. DATABASE CONFLICT
    // ======================================

    @ExceptionHandler(
            DataIntegrityViolationException.class
    )
    public ResponseEntity<Map<String, Object>>
            handleDatabaseConflict(

            DataIntegrityViolationException exception) {

        logger.warn(
                "Authentication database constraint conflict."
        );

        return error(
                HttpStatus.CONFLICT,
                "DATABASE_CONFLICT",
                "The request could not be completed."
        );
    }

    // ======================================
    // 19. DATABASE SERVICE FAILURE
    // ======================================

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>>
            handleDatabaseFailure(

            DataAccessException exception) {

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
    // 20. INTERNAL SERVER ERROR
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
    // 21. UNEXPECTED EXCEPTION
    // ======================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>>
            handleUnexpectedException(

            Exception exception) {

        return internalServerError();
    }
}

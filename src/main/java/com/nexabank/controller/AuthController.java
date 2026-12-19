
package com.nexabank.controller;

import com.nexabank.service.AuthService;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;

import org.springframework.security.web.csrf.CsrfToken;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.dao.DataIntegrityViolationException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// ==========================================
// NEXA BANK - AUTHENTICATION CONTROLLER
// ==========================================

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger logger =
            LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;

    // ======================================
    // CONSTRUCTOR
    // ======================================

    public AuthController(AuthService authService) {

        this.authService = authService;

    }

    // ======================================
    // SEND OTP REQUEST MODEL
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
                    regexp = "^(\\+91)?[6-9][0-9]{9}$",
                    message = "Enter a valid Indian mobile number."
            )
            String mobile,

            @AssertTrue(
                    message = "Accept the terms and conditions."
            )
            boolean termsAccepted

    ) {}

    // ======================================
    // RESEND OTP REQUEST MODEL
    // ======================================

    public record ResendOtpRequest(

            @NotBlank(message = "Mobile number is required.")
            @Pattern(
                    regexp = "^(\\+91)?[6-9][0-9]{9}$",
                    message = "Invalid mobile number."
            )
            String mobile,

            @NotBlank(message = "Challenge ID is required.")
            @Size(max = 36)
            String challengeId

    ) {}

    // ======================================
    // VERIFY OTP REQUEST MODEL
    // ======================================

    public record VerifyOtpRequest(

            @NotBlank(message = "Mobile number is required.")
            @Pattern(
                    regexp = "^(\\+91)?[6-9][0-9]{9}$",
                    message = "Invalid mobile number."
            )
            String mobile,

            @NotBlank(message = "Challenge ID is required.")
            @Size(max = 36)
            String challengeId,

            @NotBlank(message = "OTP is required.")
            @Pattern(
                    regexp = "^[0-9]{6}$",
                    message = "Enter a valid 6-digit OTP."
            )
            String otp

    ) {}

    // ======================================
    // EMAIL VERIFICATION REQUEST MODEL
    // ======================================

    public record VerifyEmailRequest(

            @NotNull(message = "User ID is required.")
            @Positive(message = "Invalid user ID.")
            Long userId,

            @NotBlank(message = "Verification token is required.")
            @Pattern(
                    regexp = "^[A-Za-z0-9_-]{43}$",
                    message = "Invalid verification token."
            )
            String token

    ) {}

    // ======================================
    // 1. GET CSRF SECURITY TOKEN
    // ======================================

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, Object>> getCsrfToken(
            CsrfToken csrfToken
    ) {

        return createResponse(
                Map.of(
                        "success", true,
                        "token", csrfToken.getToken(),
                        "headerName", csrfToken.getHeaderName(),
                        "parameterName", csrfToken.getParameterName()
                ),
                HttpStatus.OK
        );

    }

    // ======================================
    // 2. SEND MOBILE SMS OTP
    // ======================================

    @PostMapping("/send-otp")
    public ResponseEntity<Map<String, Object>> sendOtp(

            @Valid @RequestBody SendOtpRequest data,

            HttpServletRequest request

    ) {

        Map<String, Object> result =
                authService.sendOtp(
                        data.fullName(),
                        data.email(),
                        data.mobile(),
                        data.termsAccepted(),
                        request
                );

        return createResponse(
                result,
                HttpStatus.OK
        );

    }

    // ======================================
    // 3. RESEND MOBILE SMS OTP
    // ======================================

    @PostMapping("/resend-otp")
    public ResponseEntity<Map<String, Object>> resendOtp(

            @Valid @RequestBody ResendOtpRequest data,

            HttpServletRequest request

    ) {

        Map<String, Object> result =
                authService.resendOtp(
                        data.mobile(),
                        data.challengeId(),
                        request
                );

        return createResponse(
                result,
                HttpStatus.OK
        );

    }

    // ======================================
    // 4. VERIFY MOBILE SMS OTP
    // ======================================

    @PostMapping("/verify-otp")
    public ResponseEntity<Map<String, Object>> verifyOtp(

            @Valid @RequestBody VerifyOtpRequest data,

            HttpServletRequest request,

            HttpServletResponse response

    ) {

        Map<String, Object> result =
                authService.verifyOtp(
                        data.mobile(),
                        data.challengeId(),
                        data.otp(),
                        request,
                        response
                );

        boolean success = Boolean.TRUE.equals(
                result.get("success")
        );

        return createResponse(
                result,
                success
                        ? HttpStatus.OK
                        : HttpStatus.BAD_REQUEST
        );

    }

    // ======================================
    // 5. VERIFY EMAIL ADDRESS
    // ======================================

    @PostMapping("/verify-email")
    public ResponseEntity<Map<String, Object>> verifyEmail(

            @Valid @RequestBody VerifyEmailRequest data

    ) {

        Map<String, Object> result =
                authService.verifyEmail(
                        data.userId(),
                        data.token()
                );

        boolean success = Boolean.TRUE.equals(
                result.get("success")
        );

        return createResponse(
                result,
                success
                        ? HttpStatus.OK
                        : HttpStatus.BAD_REQUEST
        );

    }

    // ======================================
    // 6. RESEND EMAIL VERIFICATION LINK
    // ======================================

    @PostMapping("/resend-email")
    public ResponseEntity<Map<String, Object>> resendEmail(

            HttpServletRequest request

    ) {

        Map<String, Object> result =
                authService.resendVerificationEmail(
                        request
                );

        return createResponse(
                result,
                HttpStatus.OK
        );

    }

    // ======================================
    // 7. COMPLETE AUTHENTICATION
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

        boolean authenticated = Boolean.TRUE.equals(
                result.get("authenticated")
        );

        return createResponse(
                result,
                authenticated
                        ? HttpStatus.OK
                        : HttpStatus.FORBIDDEN
        );

    }

    // ======================================
    // SECURE RESPONSE GENERATOR
    // ======================================

    private ResponseEntity<Map<String, Object>> createResponse(

            Map<String, Object> body,

            HttpStatus status

    ) {

        return ResponseEntity
                .status(status)
                .cacheControl(CacheControl.noStore())
                .body(body);

    }

    // ======================================
    // ERROR RESPONSE GENERATOR
    // ======================================

    private ResponseEntity<Map<String, Object>> errorResponse(

            String message,

            HttpStatus status

    ) {

        return createResponse(

                Map.of(
                        "success", false,
                        "message", message,
                        "status", status.value()
                ),

                status

        );

    }

    // ======================================
    // INPUT VALIDATION EXCEPTION
    // ======================================

    @ExceptionHandler(
            MethodArgumentNotValidException.class
    )
    public ResponseEntity<Map<String, Object>>
    handleValidationException(

            MethodArgumentNotValidException exception

    ) {

        String message = exception
                .getBindingResult()
                .getFieldErrors()
                .stream()
                .findFirst()
                .map(error -> error.getDefaultMessage())
                .orElse("Invalid request data.");

        return errorResponse(
                message,
                HttpStatus.BAD_REQUEST
        );

    }

    // ======================================
    // INVALID JSON EXCEPTION
    // ======================================

    @ExceptionHandler(
            HttpMessageNotReadableException.class
    )
    public ResponseEntity<Map<String, Object>>
    handleInvalidJson(

            HttpMessageNotReadableException exception

    ) {

        return errorResponse(
                "Invalid request format.",
                HttpStatus.BAD_REQUEST
        );

    }

    // ======================================
    // INVALID ARGUMENT EXCEPTION
    // ======================================

    @ExceptionHandler(
            IllegalArgumentException.class
    )
    public ResponseEntity<Map<String, Object>>
    handleIllegalArgument(

            IllegalArgumentException exception

    ) {

        return errorResponse(
                "Invalid verification request or input.",
                HttpStatus.BAD_REQUEST
        );

    }

    // ======================================
    // AUTHENTICATION STATE EXCEPTION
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

            message = "";

        }

        // Handle rate limiting and cooldown

        if (message.startsWith("Too many")
                || message.startsWith("Please wait")
                || message.startsWith("Maximum")) {

            return errorResponse(
                    "Request limit reached. Please try again later.",
                    HttpStatus.TOO_MANY_REQUESTS
            );

        }

        // Handle expired verification sessions

        if (message.contains("expired")
                || message.contains("Request a new OTP")) {

            return errorResponse(
                    "Verification expired. Please request a new OTP.",
                    HttpStatus.BAD_REQUEST
            );

        }

        // Handle blocked or unavailable accounts

        if (message.contains("account is unavailable")
                || message.contains("Account unavailable")
                || message.contains("Account is unavailable")
                || message.contains("verification is incomplete")) {

            return errorResponse(
                    "Account access is unavailable.",
                    HttpStatus.FORBIDDEN
            );

        }

        // Handle SMS and Email provider failures

        if (message.startsWith("Unable")
                || message.startsWith("Email could not")) {

            return errorResponse(
                    "Verification service is temporarily unavailable.",
                    HttpStatus.SERVICE_UNAVAILABLE
            );

        }

        logger.warn(
                "Authentication state error."
        );

        return errorResponse(
                "Unable to complete authentication.",
                HttpStatus.BAD_REQUEST
        );

    }

    // ======================================
    // DATABASE CONFLICT EXCEPTION
    // ======================================

    @ExceptionHandler(
            DataIntegrityViolationException.class
    )
    public ResponseEntity<Map<String, Object>>
    handleDatabaseConflict(

            DataIntegrityViolationException exception

    ) {

        logger.warn(
                "Authentication database conflict."
        );

        return errorResponse(
                "Account request could not be completed. Please retry.",
                HttpStatus.CONFLICT
        );

    }

    // ======================================
    // GLOBAL CONTROLLER EXCEPTION
    // ======================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>>
    handleUnexpectedException(

            Exception exception

    ) {

        logger.error(
                "Unexpected authentication error: {}",
                exception.getClass().getSimpleName()
        );

        return errorResponse(
                "Something went wrong. Please try again later.",
                HttpStatus.INTERNAL_SERVER_ERROR
        );

    }

}

// ==========================================
// END OF NEXA BANK AUTHENTICATION CONTROLLER
// ==========================================

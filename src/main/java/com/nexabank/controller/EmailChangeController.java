package com.nexabank.controller;

import com.nexabank.service.SecureEmailChangeService;

import com.nexabank.service.EmailChangeOtpService.OtpResponse;
import com.nexabank.service.EmailChangeOtpService.EmailChangeOtpException;
import com.nexabank.service.SecureEmailChangeService.EmailChangeResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.nexabank.service.SecureSessionInvalidationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.security.access.AccessDeniedException;

import org.springframework.transaction.TransactionException;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

// ============================================
// NEXA BANK - EMAIL CHANGE REST CONTROLLER
// EDUCATIONAL BANKING SIMULATION
// ============================================

@RestController
@RequestMapping(
    value = "/api/profile/email-change",
    produces = MediaType.APPLICATION_JSON_VALUE,
    consumes = MediaType.APPLICATION_JSON_VALUE
)
public class EmailChangeController {

    // ========================================
    // 1. LOGGER
    // ========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                EmailChangeController.class
            );

    // ========================================
    // 2. VALIDATION CONSTANTS
    // ========================================

    private static final String CHALLENGE_PATTERN =
            "^[0-9a-fA-F]{8}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{12}$";

    private static final String OTP_PATTERN =
            "^[0-9]{6}$";

    private static final String EMAIL_PATTERN =
            "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$";

    // ========================================
    // 3. DEPENDENCY
    // ========================================

    private final SecureEmailChangeService
            secureEmailChangeService;

    private final SecureSessionInvalidationService
            secureSessionInvalidationService;

    // ========================================
    // 4. CONSTRUCTOR
    // ========================================

    public EmailChangeController(
            SecureEmailChangeService secureEmailChangeService,
            SecureSessionInvalidationService secureSessionInvalidationService
    ) {

        this.secureEmailChangeService =
                secureEmailChangeService;

        this.secureSessionInvalidationService =
                secureSessionInvalidationService;
    }

    // ========================================
    // 5. REQUEST EMAIL CHANGE
    // SEND OTP TO CURRENT EMAIL
    // ========================================

    @PostMapping("/request")
    public ResponseEntity<OtpResponse>
            requestEmailChange(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        EmailChangeRequest request

    ) {

        OtpResponse response =
                secureEmailChangeService
                    .requestEmailChange(

                        servletRequest,

                        request.newEmail()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 6. VERIFY CURRENT EMAIL OTP
    // ========================================

    @PostMapping("/verify-current")
    public ResponseEntity<OtpResponse>
            verifyCurrentEmailOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        VerifyOtpRequest request

    ) {

        OtpResponse response =
                secureEmailChangeService
                    .verifyCurrentEmailOtp(

                        servletRequest,

                        request.challengeId(),

                        request.otp()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 7. REQUEST NEW EMAIL OTP
    // ========================================

    @PostMapping("/request-new")
    public ResponseEntity<OtpResponse>
            requestNewEmailOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        ChallengeRequest request

    ) {

        OtpResponse response =
                secureEmailChangeService
                    .requestNewEmailOtp(

                        servletRequest,

                        request.challengeId()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 8. VERIFY NEW EMAIL OTP
    // ========================================

    @PostMapping("/verify-new")
    public ResponseEntity<OtpResponse>
            verifyNewEmailOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        VerifyOtpRequest request

    ) {

        OtpResponse response =
                secureEmailChangeService
                    .verifyNewEmailOtp(

                        servletRequest,

                        request.challengeId(),

                        request.otp()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 9. RESEND CURRENT STAGE OTP
    // ========================================

    @PostMapping("/resend")
    public ResponseEntity<OtpResponse>
            resendOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        ChallengeRequest request

    ) {

        OtpResponse response =
                secureEmailChangeService
                    .resendOtp(

                        servletRequest,

                        request.challengeId()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 10. COMPLETE EMAIL CHANGE
    // ========================================

    @PostMapping("/complete")
    public ResponseEntity<EmailChangeResponse>
            completeEmailChange(

        HttpServletRequest servletRequest,

        HttpServletResponse servletResponse,

        @Valid
        @RequestBody
        ChallengeRequest request

    ) {

        EmailChangeResponse response =
                secureEmailChangeService
                    .completeEmailChange(

                        servletRequest,

                        request.challengeId()
                    );

        // Invalidate the current session only after
        // successful completion of the database transaction.

        secureSessionInvalidationService
            .invalidateCurrentSession(
                servletRequest,
                servletResponse
            );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 11. CANCEL EMAIL CHANGE
    // ========================================

    @PostMapping("/cancel")
    public ResponseEntity<ActionResponse>
            cancelEmailChange(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        ChallengeRequest request

    ) {

        secureEmailChangeService
                .cancelEmailChange(

                    servletRequest,

                    request.challengeId()
                );

        return secureResponse(

            HttpStatus.OK,

            new ActionResponse(

                true,

                "Email change verification cancelled."
            )
        );
    }

    // ========================================
    // 12. SECURE RESPONSE HEADERS
    // ========================================

    private ResponseEntity.BodyBuilder
            secureHeaders(HttpStatus status) {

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
                );
    }

    private <T> ResponseEntity<T> secureResponse(

            HttpStatus status,

            T body

    ) {

        return secureHeaders(status)
                .body(body);
    }

    // ========================================
    // 13. EMAIL CHANGE OTP EXCEPTION HANDLING
    // ========================================

    @ExceptionHandler(EmailChangeOtpException.class)
    public ResponseEntity<ErrorResponse>
            handleOtpException(

        EmailChangeOtpException exception

    ) {

        String code = exception.getErrorCode();

        if (code == null) {

            code = "OTP_SERVICE_ERROR";
        }

        HttpStatus status;

        String message;

        long retryAfter = 0;

        switch (code) {

            case "INVALID_OTP" -> {

                status = HttpStatus.BAD_REQUEST;

                message =
                    "Incorrect verification OTP.";
            }

            case "INVALID_CHALLENGE" -> {

                status = HttpStatus.BAD_REQUEST;

                message =
                    "Email change verification is unavailable. "
                    + "Please start a new verification request.";
            }

            case "INVALID_STAGE" -> {

                status = HttpStatus.CONFLICT;

                message =
                    "This verification step is not available. "
                    + "Complete the previous step first.";
            }

            case "EMAIL_CHANGE_IN_PROGRESS" -> {

                status = HttpStatus.CONFLICT;

                message =
                    "An email change request is already active. "
                    + "Complete or cancel the existing request.";
            }

            case "OTP_EXPIRED" -> {

                status = HttpStatus.GONE;

                message =
                    "Verification OTP has expired. "
                    + "Request another OTP or restart verification.";
            }

            case "OTP_DELIVERY_PENDING" -> {

                status = HttpStatus.CONFLICT;

                message =
                    "Please wait for OTP delivery.";
            }

            case "OTP_COOLDOWN" -> {

                status =
                    HttpStatus.TOO_MANY_REQUESTS;

                message =
                    "Please wait before requesting another OTP.";

                retryAfter = 60;
            }

            case "OTP_SEND_LIMIT" -> {

                status =
                    HttpStatus.TOO_MANY_REQUESTS;

                message =
                    "OTP request limit reached. "
                    + "Please try again later.";

                retryAfter = 900;
            }

            case "OTP_ATTEMPTS_EXCEEDED" -> {

                status =
                    HttpStatus.TOO_MANY_REQUESTS;

                message =
                    "Too many incorrect OTP attempts. "
                    + "Please try again later.";

                retryAfter = 900;
            }

            case "OTP_DELIVERY_FAILED" -> {

                status =
                    HttpStatus.SERVICE_UNAVAILABLE;

                message =
                    "Unable to send verification OTP. "
                    + "Please try again later.";
            }

            case "OTP_SERVICE_BUSY" -> {

                status =
                    HttpStatus.SERVICE_UNAVAILABLE;

                message =
                    "Verification service is temporarily busy.";
            }

            default -> {

                status =
                    HttpStatus.INTERNAL_SERVER_ERROR;

                code = "OTP_SERVICE_ERROR";

                message =
                    "Unable to process email change verification.";

                logger.warn(
                    "Unhandled email change OTP error."
                );
            }
        }

        ResponseEntity.BodyBuilder builder =
                secureHeaders(status);

        if (retryAfter > 0) {

            builder.header(

                "Retry-After",

                Long.toString(retryAfter)
            );
        }

        return builder.body(

            new ErrorResponse(

                false,

                code,

                message
            )
        );
    }

    // ========================================
    // 14. REQUEST VALIDATION ERROR
    // ========================================

    @ExceptionHandler(
        MethodArgumentNotValidException.class
    )
    public ResponseEntity<ErrorResponse>
            handleValidationError(

        MethodArgumentNotValidException exception

    ) {

        return secureResponse(

            HttpStatus.BAD_REQUEST,

            new ErrorResponse(

                false,

                "INVALID_EMAIL_CHANGE_DATA",

                "Please enter valid email change information."
            )
        );
    }

    // ========================================
    // 15. INVALID JSON REQUEST
    // ========================================

    @ExceptionHandler(
        HttpMessageNotReadableException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidRequest(

        HttpMessageNotReadableException exception

    ) {

        return secureResponse(

            HttpStatus.BAD_REQUEST,

            new ErrorResponse(

                false,

                "INVALID_REQUEST",

                "Invalid email change request format."
            )
        );
    }

    // ========================================
    // 16. INVALID EMAIL CHANGE INFORMATION
    // ========================================

    @ExceptionHandler(
        IllegalArgumentException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidArgument(

        IllegalArgumentException exception

    ) {

        // Do not disclose whether an email
        // belongs to another customer or has
        // previously been permanently retired.

        return secureResponse(

            HttpStatus.BAD_REQUEST,

            new ErrorResponse(

                false,

                "EMAIL_CHANGE_NOT_AVAILABLE",

                "The requested email change is unavailable. "
                + "Please check your information and try again."
            )
        );
    }

    // ========================================
    // 17. ACCESS DENIED
    // ========================================

    @ExceptionHandler({

        AccessDeniedException.class,

        SecurityException.class
    })
    public ResponseEntity<ErrorResponse>
            handleAccessDenied(

        Exception exception

    ) {

        return secureResponse(

            HttpStatus.FORBIDDEN,

            new ErrorResponse(

                false,

                "ACCESS_DENIED",

                "You are not authorized to perform "
                + "this email change operation."
            )
        );
    }

    // ========================================
    // 18. CONCURRENT UPDATE CONFLICT
    // ========================================

    @ExceptionHandler(
        OptimisticLockingFailureException.class
    )
    public ResponseEntity<ErrorResponse>
            handleUpdateConflict(

        OptimisticLockingFailureException exception

    ) {

        return secureResponse(

            HttpStatus.CONFLICT,

            new ErrorResponse(

                false,

                "EMAIL_CHANGE_CONFLICT",

                "Your account information has changed. "
                + "Refresh your profile and restart verification."
            )
        );
    }

    // ========================================
    // 19. DATABASE AND TRANSACTION ERROR
    // ========================================

    @ExceptionHandler({

        DataAccessException.class,

        TransactionException.class
    })
    public ResponseEntity<ErrorResponse>
            handleDatabaseError(

        Exception exception

    ) {

        logger.warn(

            "Email change database operation failed: {}",

            exception.getClass().getSimpleName()
        );

        return secureResponse(

            HttpStatus.SERVICE_UNAVAILABLE,

            new ErrorResponse(

                false,

                "EMAIL_CHANGE_SERVICE_UNAVAILABLE",

                "Email change service is temporarily unavailable. "
                + "Check your account status before trying again."
            )
        );
    }

    // ========================================
    // 20. INVALID SERVICE STATE
    // ========================================

    @ExceptionHandler(
        IllegalStateException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidState(

        IllegalStateException exception

    ) {

        logger.warn(
            "Invalid email change service state detected."
        );

        return secureResponse(

            HttpStatus.INTERNAL_SERVER_ERROR,

            new ErrorResponse(

                false,

                "EMAIL_CHANGE_STATE_ERROR",

                "Unable to process email change verification."
            )
        );
    }

    // ========================================
    // 21. EMAIL CHANGE REQUEST DTO
    // ========================================

    public record EmailChangeRequest(

        @NotBlank

        @Size(max = 254)

        @Pattern(regexp = EMAIL_PATTERN)

        String newEmail

    ) {

        @Override
        public String toString() {

            return "EmailChangeRequest[REDACTED]";
        }
    }

    // ========================================
    // 22. CHALLENGE REQUEST DTO
    // ========================================

    public record ChallengeRequest(

        @NotBlank

        @Size(min = 36, max = 36)

        @Pattern(regexp = CHALLENGE_PATTERN)

        String challengeId

    ) {

        @Override
        public String toString() {

            return "ChallengeRequest[REDACTED]";
        }
    }

    // ========================================
    // 23. VERIFY OTP REQUEST DTO
    // ========================================

    public record VerifyOtpRequest(

        @NotBlank

        @Size(min = 36, max = 36)

        @Pattern(regexp = CHALLENGE_PATTERN)

        String challengeId,

        @NotBlank

        @Size(min = 6, max = 6)

        @Pattern(regexp = OTP_PATTERN)

        String otp

    ) {

        @Override
        public String toString() {

            return "VerifyOtpRequest[REDACTED]";
        }
    }

    // ========================================
    // 24. ACTION RESPONSE DTO
    // ========================================

    public record ActionResponse(

        boolean success,

        String message

    ) {
    }

    // ========================================
    // 25. ERROR RESPONSE DTO
    // ========================================

    public record ErrorResponse(

        boolean success,

        String errorCode,

        String message

    ) {
    }
}

// ============================================
// END OF NEXA BANK EMAIL CHANGE REST CONTROLLER
// ============================================

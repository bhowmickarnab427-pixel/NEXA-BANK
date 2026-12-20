package com.nexabank.controller;

import com.nexabank.service.StatementSecurityService;

import com.nexabank.service.StatementSecurityService.OtpChallengeResponse;

import com.nexabank.service.StatementSecurityService.StatementSecurityException;

import com.nexabank.service.StatementEmailService.StatementEmailResult;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.security.access.AccessDeniedException;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/transactions/statement/security")
public class StatementSecurityController {

    /* ==========================================
       1. CONFIGURATION
    ========================================== */

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    StatementSecurityController.class
            );

    private static final String CHALLENGE_PATTERN =
            "^[a-fA-F0-9]{8}-" +
            "[a-fA-F0-9]{4}-" +
            "[a-fA-F0-9]{4}-" +
            "[a-fA-F0-9]{4}-" +
            "[a-fA-F0-9]{12}$";

    private final StatementSecurityService
            statementSecurityService;

    /* ==========================================
       2. CONSTRUCTOR
    ========================================== */

    public StatementSecurityController(
            StatementSecurityService statementSecurityService
    ) {

        this.statementSecurityService =
                statementSecurityService;

    }

    /* ==========================================
       3. REQUEST STATEMENT OTP
    ========================================== */

    @PostMapping(
            value = "/request-otp",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpChallengeResponse> requestOtp(

            @Valid
            @RequestBody
            StatementOtpRequest request,

            HttpServletRequest servletRequest

    ) {

        HttpSession session =
                requireSession(servletRequest);

        OtpChallengeResponse response =
                statementSecurityService.requestOtp(

                        request.accountId(),

                        request.startDate(),

                        request.endDate(),

                        session

                );

        return secureResponse(
                HttpStatus.OK,
                response
        );

    }

    /* ==========================================
       4. RESEND STATEMENT OTP
    ========================================== */

    @PostMapping(
            value = "/resend-otp",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpChallengeResponse> resendOtp(

            @Valid
            @RequestBody
            ChallengeRequest request,

            HttpServletRequest servletRequest

    ) {

        HttpSession session =
                requireSession(servletRequest);

        OtpChallengeResponse response =
                statementSecurityService.resendOtp(

                        request.challengeId(),

                        session

                );

        return secureResponse(
                HttpStatus.OK,
                response
        );

    }

    /* ==========================================
       5. VERIFY OTP AND SEND STATEMENT EMAIL
    ========================================== */

    @PostMapping(
            value = "/verify-otp",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<StatementDeliveryResponse>
    verifyOtpAndSend(

            @Valid
            @RequestBody
            StatementVerificationRequest request,

            HttpServletRequest servletRequest

    ) {

        HttpSession session =
                requireSession(servletRequest);

        StatementEmailResult result =
                statementSecurityService.verifyOtpAndSend(

                        request.challengeId(),

                        request.otp(),

                        request.pdfPassword(),

                        session

                );

        if (result == null) {

            throw new IllegalStateException(
                    "Statement delivery result unavailable."
            );

        }

        if (!result.success()) {

            StatementDeliveryResponse response =
                    new StatementDeliveryResponse(

                            false,

                            "EMAIL_DELIVERY_UNCONFIRMED",

                            "OTP verified, but statement email " +
                            "delivery could not be confirmed. " +
                            "Check your inbox before requesting again.",

                            result.deliveryReference(),

                            result.statementReference(),

                            result.maskedEmail(),

                            null,

                            true

                    );

            return secureResponse(

                    HttpStatus.SERVICE_UNAVAILABLE,

                    response

            );

        }

        StatementDeliveryResponse response =
                new StatementDeliveryResponse(

                        true,

                        null,

                        "OTP verified. Your password-protected " +
                        "statement has been submitted to your " +
                        "registered email address.",

                        result.deliveryReference(),

                        result.statementReference(),

                        result.maskedEmail(),

                        result.submittedAt(),

                        true

                );

        return secureResponse(

                HttpStatus.OK,

                response

        );

    }

    /* ==========================================
       6. CANCEL OTP CHALLENGE
    ========================================== */

    @PostMapping(
            value = "/cancel",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<BasicResponse> cancelChallenge(

            @Valid
            @RequestBody
            ChallengeRequest request,

            HttpServletRequest servletRequest

    ) {

        HttpSession session =
                requireSession(servletRequest);

        statementSecurityService.cancelChallenge(

                request.challengeId(),

                session

        );

        BasicResponse response =
                new BasicResponse(

                        true,

                        "Statement verification request cancelled."

                );

        return secureResponse(

                HttpStatus.OK,

                response

        );

    }

    /* ==========================================
       7. EXISTING SESSION VALIDATION
    ========================================== */

    private HttpSession requireSession(
            HttpServletRequest request
    ) {

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            throw new AccessDeniedException(
                    "Authenticated session required."
            );

        }

        try {

            session.getCreationTime();

            if (session.getId() == null ||
                    session.getId().isBlank()) {

                throw new AccessDeniedException(
                        "Invalid customer session."
                );

            }

        } catch (IllegalStateException exception) {

            throw new AccessDeniedException(
                    "Customer session expired."
            );

        }

        return session;

    }

    /* ==========================================
       8. OTP SECURITY EXCEPTION HANDLING
    ========================================== */

    @ExceptionHandler(
            StatementSecurityException.class
    )
    public ResponseEntity<SecurityErrorResponse>
    handleSecurityException(
            StatementSecurityException exception
    ) {

        String errorCode =
                exception.getErrorCode();

        if (errorCode == null) {

            errorCode = "SECURITY_VERIFICATION_FAILED";

        }

        HttpStatus status;

        String message;

        switch (errorCode) {

            case "INVALID_OTP" -> {

                status = HttpStatus.BAD_REQUEST;

                message = exception.getMessage();

            }

            case "OTP_EXPIRED" -> {

                status = HttpStatus.GONE;

                message =
                        "Your OTP has expired. Request a new OTP.";

            }

            case "INVALID_CHALLENGE" -> {

                status = HttpStatus.NOT_FOUND;

                message =
                        "Statement verification request unavailable. " +
                        "Please request a new OTP.";

            }

            case "OTP_COOLDOWN" -> {

                status = HttpStatus.TOO_MANY_REQUESTS;

                message = exception.getMessage();

            }

            case "OTP_SEND_LIMIT_REACHED" -> {

                status = HttpStatus.TOO_MANY_REQUESTS;

                message =
                        "Maximum OTP requests reached. " +
                        "Please try again later.";

            }

            case "ATTEMPT_LIMIT_REACHED" -> {

                status = HttpStatus.TOO_MANY_REQUESTS;

                message =
                        "Maximum verification attempts exceeded. " +
                        "Please try again later.";

            }

            case "REQUEST_IN_PROGRESS" -> {

                status = HttpStatus.CONFLICT;

                message =
                        "A statement request is already in progress.";

            }

            case "SECURITY_SERVICE_BUSY" -> {

                status = HttpStatus.SERVICE_UNAVAILABLE;

                message =
                        "Statement security service is temporarily busy.";

            }

            default -> {

                status = HttpStatus.BAD_REQUEST;

                errorCode =
                        "SECURITY_VERIFICATION_FAILED";

                message =
                        "Statement security verification failed.";

            }

        }

        return errorResponse(

                status,

                errorCode,

                message

        );

    }

    /* ==========================================
       9. INVALID REQUEST HANDLING
    ========================================== */

    @ExceptionHandler({

            MethodArgumentNotValidException.class,

            HttpMessageNotReadableException.class

    })
    public ResponseEntity<SecurityErrorResponse>
    handleInvalidRequest(Exception exception) {

        // Do not log rejected request values.
        // They may contain OTP or PDF passwords.

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "INVALID_REQUEST",

                "Please provide valid statement verification information."

        );

    }

    /* ==========================================
       10. BUSINESS VALIDATION ERRORS
    ========================================== */

    @ExceptionHandler(
            IllegalArgumentException.class
    )
    public ResponseEntity<SecurityErrorResponse>
    handleIllegalArgument(
            IllegalArgumentException exception
    ) {

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "INVALID_SECURITY_REQUEST",

                "Invalid account, statement period, OTP or PDF password."

        );

    }

    /* ==========================================
       11. ACCESS DENIED
    ========================================== */

    @ExceptionHandler(
            AccessDeniedException.class
    )
    public ResponseEntity<SecurityErrorResponse>
    handleAccessDenied(
            AccessDeniedException exception
    ) {

        return errorResponse(

                HttpStatus.FORBIDDEN,

                "ACCESS_DENIED",

                "You are not authorized to perform this request."

        );

    }

    /* ==========================================
       12. DATABASE ERROR HANDLING
    ========================================== */

    @ExceptionHandler(
            DataAccessException.class
    )
    public ResponseEntity<SecurityErrorResponse>
    handleDatabaseError(
            DataAccessException exception
    ) {

        String errorReference =
                UUID.randomUUID().toString();

        LOGGER.error(

                "Statement security database error. " +
                "Reference: {}, Type: {}",

                errorReference,

                exception.getClass().getSimpleName()

        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                "DATABASE_UNAVAILABLE",

                "Statement service is temporarily unavailable. " +
                "Reference: " + errorReference

        );

    }

    /* ==========================================
       13. SECURITY SERVICE FAILURE
    ========================================== */

    @ExceptionHandler(
            IllegalStateException.class
    )
    public ResponseEntity<SecurityErrorResponse>
    handleServiceFailure(
            IllegalStateException exception
    ) {

        String errorReference =
                UUID.randomUUID().toString();

        LOGGER.error(

                "Statement security service failure. " +
                "Reference: {}, Type: {}",

                errorReference,

                exception.getClass().getSimpleName()

        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                "SECURITY_SERVICE_UNAVAILABLE",

                "Unable to complete the statement request. " +
                "Reference: " + errorReference

        );

    }

    /* ==========================================
       14. UNEXPECTED SERVER ERROR
    ========================================== */

    @ExceptionHandler(Exception.class)
    public ResponseEntity<SecurityErrorResponse>
    handleUnexpectedError(Exception exception) {

        String errorReference =
                UUID.randomUUID().toString();

        LOGGER.error(

                "Unexpected statement security error. " +
                "Reference: {}, Type: {}",

                errorReference,

                exception.getClass().getSimpleName()

        );

        return errorResponse(

                HttpStatus.INTERNAL_SERVER_ERROR,

                "INTERNAL_ERROR",

                "An unexpected error occurred. " +
                "Reference: " + errorReference

        );

    }

    /* ==========================================
       15. SECURE HTTP RESPONSE
    ========================================== */

    private <T> ResponseEntity<T> secureResponse(

            HttpStatus status,

            T response

    ) {

        return ResponseEntity.status(status)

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

                .body(response);

    }

    /* ==========================================
       16. COMMON ERROR RESPONSE
    ========================================== */

    private ResponseEntity<SecurityErrorResponse>
    errorResponse(

            HttpStatus status,

            String errorCode,

            String message

    ) {

        SecurityErrorResponse response =
                new SecurityErrorResponse(

                        false,

                        errorCode,

                        message

                );

        return secureResponse(

                status,

                response

        );

    }

    /* ==========================================
       17. REQUEST OTP DTO
    ========================================== */

    public record StatementOtpRequest(

            @NotNull
            @Positive
            Long accountId,

            @NotNull
            LocalDateTime startDate,

            @NotNull
            LocalDateTime endDate

    ) {}

    /* ==========================================
       18. CHALLENGE REQUEST DTO
    ========================================== */

    public record ChallengeRequest(

            @NotBlank
            @Pattern(regexp = CHALLENGE_PATTERN)
            String challengeId

    ) {

        @Override
        public String toString() {

            return "ChallengeRequest[challengeId=REDACTED]";

        }

    }

    /* ==========================================
       19. OTP VERIFICATION REQUEST DTO
    ========================================== */

    public record StatementVerificationRequest(

            @NotBlank
            @Pattern(regexp = CHALLENGE_PATTERN)
            String challengeId,

            @NotBlank
            @Pattern(regexp = "^[0-9]{6}$")
            String otp,

            @NotBlank
            @Size(min = 12, max = 64)
            @Pattern(
                    regexp = "^(?=.*[A-Z])" +
                             "(?=.*[a-z])" +
                             "(?=.*[0-9])" +
                             "(?=.*[^A-Za-z0-9])" +
                             "[\\x21-\\x7E]{12,64}$"
            )
            String pdfPassword

    ) {

        @Override
        public String toString() {

            return "StatementVerificationRequest[" +

                    "challengeId=REDACTED, " +

                    "otp=REDACTED, " +

                    "pdfPassword=REDACTED]";

        }

    }

    /* ==========================================
       20. STATEMENT DELIVERY RESPONSE DTO
    ========================================== */

    public record StatementDeliveryResponse(

            boolean success,

            String errorCode,

            String message,

            String deliveryReference,

            String statementReference,

            String maskedEmail,

            LocalDateTime submittedAt,

            boolean otpConsumed

    ) {}

    /* ==========================================
       21. BASIC RESPONSE DTO
    ========================================== */

    public record BasicResponse(

            boolean success,

            String message

    ) {}

    /* ==========================================
       22. SECURITY ERROR RESPONSE DTO
    ========================================== */

    public record SecurityErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {}

}

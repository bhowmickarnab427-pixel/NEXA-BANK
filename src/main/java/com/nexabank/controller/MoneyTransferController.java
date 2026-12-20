package com.nexabank.controller;

import com.nexabank.service.TransferOtpService;
import com.nexabank.service.MoneyTransferService;

import com.nexabank.service.TransferOtpService.OtpResponse;
import com.nexabank.service.TransferOtpService.CancelResponse;
import com.nexabank.service.TransferOtpService.OtpException;

import jakarta.servlet.http.HttpServletRequest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;

import java.math.BigDecimal;

@RestController
@RequestMapping(
        value = "/api/transfers/otp",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class MoneyTransferController {

    // ==========================================
    // 1. CONFIGURATION
    // ==========================================

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    MoneyTransferController.class
            );

    private static final String UUID_PATTERN =
            "[0-9a-fA-F]{8}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{12}";

    // ==========================================
    // 2. DEPENDENCIES
    // ==========================================

    private final TransferOtpService transferOtpService;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public MoneyTransferController(
            TransferOtpService transferOtpService
    ) {

        this.transferOtpService =
                transferOtpService;
    }

    // ==========================================
    // 4. REQUEST OWN ACCOUNT TRANSFER OTP
    //
    // POST /api/transfers/otp/request-own
    // ==========================================

    @PostMapping(
            value = "/request-own",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpResponse>
            requestOwnAccountOtp(

                    @Valid
                    @RequestBody
                    OwnTransferRequest request,

                    HttpServletRequest servletRequest
            ) {

        OtpResponse response =
                transferOtpService.requestOwnAccountOtp(

                        servletRequest,

                        request.senderAccountId(),

                        request.receiverAccountId(),

                        request.amount(),

                        request.idempotencyKey(),

                        request.description()
                );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(response);
    }

    // ==========================================
    // 5. REQUEST OTHER CUSTOMER TRANSFER OTP
    //
    // POST /api/transfers/otp/request-customer
    // ==========================================

    @PostMapping(
            value = "/request-customer",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpResponse>
            requestCustomerTransferOtp(

                    @Valid
                    @RequestBody
                    CustomerTransferRequest request,

                    HttpServletRequest servletRequest
            ) {

        OtpResponse response =
                transferOtpService
                        .requestCustomerTransferOtp(

                                servletRequest,

                                request.senderAccountId(),

                                request.receiverAccountNumber(),

                                request.ifscCode(),

                                request.amount(),

                                request.idempotencyKey(),

                                request.description()
                        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(response);
    }

    // ==========================================
    // 6. RESEND TRANSFER OTP
    //
    // POST /api/transfers/otp/resend
    // ==========================================

    @PostMapping(
            value = "/resend",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpResponse> resendOtp(

            @Valid
            @RequestBody
            ChallengeRequest request,

            HttpServletRequest servletRequest
    ) {

        OtpResponse response =
                transferOtpService.resendOtp(

                        servletRequest,

                        request.challengeId()
                );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(response);
    }

    // ==========================================
    // 7. VERIFY OTP AND EXECUTE TRANSFER
    //
    // POST /api/transfers/otp/verify
    //
    // No client-supplied amount or receiver
    // is accepted at this stage.
    // ==========================================

    @PostMapping(
            value = "/verify",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<TransferExecutionResponse>
            verifyOtpAndTransfer(

                    @Valid
                    @RequestBody
                    VerifyOtpRequest request,

                    HttpServletRequest servletRequest
            ) {

        MoneyTransferService.TransferResponse transfer =
                transferOtpService.verifyOtpAndTransfer(

                        servletRequest,

                        request.challengeId(),

                        request.otp()
                );

        boolean duplicate =
                transfer.duplicateRequest();

        HttpStatus status =
                duplicate
                        ? HttpStatus.OK
                        : HttpStatus.CREATED;

        String message =
                duplicate

                        ? "Transfer was already completed."

                        : "Money transferred successfully.";

        return ResponseEntity

                .status(status)

                .cacheControl(CacheControl.noStore())

                .body(new TransferExecutionResponse(

                        true,

                        message,

                        transfer
                ));
    }

    // ==========================================
    // 8. CANCEL TRANSFER OTP
    //
    // POST /api/transfers/otp/cancel
    // ==========================================

    @PostMapping(
            value = "/cancel",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<CancelResponse> cancelOtp(

            @Valid
            @RequestBody
            ChallengeRequest request,

            HttpServletRequest servletRequest
    ) {

        CancelResponse response =
                transferOtpService.cancelOtp(

                        servletRequest,

                        request.challengeId()
                );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(response);
    }

    // ==========================================
    // 9. OTP SECURITY ERROR HANDLING
    // ==========================================

    @ExceptionHandler(OtpException.class)
    public ResponseEntity<ErrorResponse>
            handleOtpException(
                    OtpException exception
            ) {

        String errorCode =
                exception.getErrorCode();

        return switch (errorCode) {

            case "INVALID_OTP" ->

                    errorResponse(

                            HttpStatus.BAD_REQUEST,

                            errorCode,

                            exception.getMessage()
                    );

            case "INVALID_CHALLENGE" ->

                    errorResponse(

                            HttpStatus.BAD_REQUEST,

                            errorCode,

                            "OTP challenge unavailable. "
                            + "Check your transfer history "
                            + "before requesting another OTP."
                    );

            case "OTP_EXPIRED" ->

                    errorResponse(

                            HttpStatus.GONE,

                            errorCode,

                            "OTP expired. Request a new OTP."
                    );

            case "OTP_COOLDOWN" ->

                    rateLimitResponse(

                            errorCode,

                            "Please wait before requesting another OTP.",

                            60
                    );

            case "OTP_SEND_LIMIT" ->

                    rateLimitResponse(

                            errorCode,

                            "OTP request limit exceeded. Try again later.",

                            900
                    );

            case "OTP_ATTEMPTS_EXCEEDED" ->

                    rateLimitResponse(

                            errorCode,

                            "Too many failed OTP attempts. Try again later.",

                            900
                    );

            case "OTP_DELIVERY_PENDING" ->

                    errorResponse(

                            HttpStatus.CONFLICT,

                            errorCode,

                            "OTP delivery is currently in progress."
                    );

            case "OTP_DELIVERY_FAILED" ->

                    errorResponse(

                            HttpStatus.SERVICE_UNAVAILABLE,

                            errorCode,

                            "Unable to send transfer OTP."
                    );

            case "OTP_SERVICE_BUSY" ->

                    errorResponse(

                            HttpStatus.SERVICE_UNAVAILABLE,

                            errorCode,

                            "OTP service is temporarily busy."
                    );

            default ->

                    errorResponse(

                            HttpStatus.INTERNAL_SERVER_ERROR,

                            "OTP_SECURITY_ERROR",

                            "Unable to process OTP verification."
                    );
        };
    }

    // ==========================================
    // 10. REQUEST VALIDATION ERROR
    // ==========================================

    @ExceptionHandler(
            MethodArgumentNotValidException.class
    )
    public ResponseEntity<ErrorResponse>
            handleValidationError(
                    MethodArgumentNotValidException exception
            ) {

        String message =
                exception.getBindingResult()

                        .getFieldErrors()

                        .stream()

                        .findFirst()

                        .map(error ->
                                error.getDefaultMessage()
                        )

                        .orElse(
                                "Invalid transfer request."
                        );

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "VALIDATION_FAILED",

                message
        );
    }

    // ==========================================
    // 11. INVALID JSON REQUEST
    // ==========================================

    @ExceptionHandler(
            HttpMessageNotReadableException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidRequest(
                    HttpMessageNotReadableException exception
            ) {

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "INVALID_REQUEST",

                "Invalid transfer request format."
        );
    }

    // ==========================================
    // 12. TRANSFER VALIDATION FAILURE
    // ==========================================

    @ExceptionHandler(
            IllegalArgumentException.class
    )
    public ResponseEntity<ErrorResponse>
            handleTransferValidation(
                    IllegalArgumentException exception
            ) {

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "TRANSFER_VALIDATION_FAILED",

                "Transfer details are invalid or unavailable."
        );
    }

    // ==========================================
    // 13. ACCOUNT STATE FAILURE
    // ==========================================

    @ExceptionHandler(
            IllegalStateException.class
    )
    public ResponseEntity<ErrorResponse>
            handleAccountStateError(
                    IllegalStateException exception
            ) {

        return errorResponse(

                HttpStatus.CONFLICT,

                "TRANSFER_UNAVAILABLE",

                "Unable to complete the transfer. "
                + "Check account status, balance "
                + "and transaction history."
        );
    }

    // ==========================================
    // 14. SECURITY AND AUTHORIZATION ERROR
    // ==========================================

    @ExceptionHandler({
            SecurityException.class,
            org.springframework.security.access
                    .AccessDeniedException.class
    })
    public ResponseEntity<ErrorResponse>
            handleSecurityError(
                    Exception exception
            ) {

        return errorResponse(

                HttpStatus.FORBIDDEN,

                "ACCESS_DENIED",

                "You are not authorized to perform this operation."
        );
    }

    // ==========================================
    // 15. DATABASE AND TRANSACTION ERROR
    // ==========================================

    @ExceptionHandler({

            DataAccessException.class,

            TransactionException.class
    })
    public ResponseEntity<ErrorResponse>
            handleDatabaseError(
                    Exception exception
            ) {

        LOGGER.error(

                "TRANSFER API: Database operation failed. Type: {}",

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                "TRANSFER_STATUS_UNKNOWN",

                "Unable to confirm the transfer result. "
                + "Check transaction history before retrying. "
                + "Do not create a new transfer request "
                + "until the previous result is confirmed."
        );
    }

    // ==========================================
    // 16. GENERAL ERROR HANDLING
    // ==========================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse>
            handleUnexpectedError(
                    Exception exception
            ) {

        LOGGER.error(

                "TRANSFER API: Unexpected failure. Type: {}",

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.INTERNAL_SERVER_ERROR,

                "TRANSFER_PROCESSING_ERROR",

                "Unable to confirm the operation. "
                + "Check transaction history before retrying."
        );
    }

    // ==========================================
    // 17. ERROR RESPONSE BUILDER
    // ==========================================

    private ResponseEntity<ErrorResponse>
            errorResponse(

                    HttpStatus status,

                    String errorCode,

                    String message
            ) {

        return ResponseEntity

                .status(status)

                .cacheControl(CacheControl.noStore())

                .body(new ErrorResponse(

                        false,

                        errorCode,

                        message
                ));
    }

    // ==========================================
    // 18. RATE LIMIT RESPONSE BUILDER
    // ==========================================

    private ResponseEntity<ErrorResponse>
            rateLimitResponse(

                    String errorCode,

                    String message,

                    long retryAfterSeconds
            ) {

        return ResponseEntity

                .status(HttpStatus.TOO_MANY_REQUESTS)

                .cacheControl(CacheControl.noStore())

                .header(

                        "Retry-After",

                        Long.toString(retryAfterSeconds)
                )

                .body(new ErrorResponse(

                        false,

                        errorCode,

                        message
                ));
    }

    // ==========================================
    // 19. OWN ACCOUNT TRANSFER REQUEST DTO
    // ==========================================

    public record OwnTransferRequest(

            @NotNull(
                    message = "Sender account is required."
            )
            @Positive(
                    message = "Invalid sender account."
            )
            Long senderAccountId,

            @NotNull(
                    message = "Receiver account is required."
            )
            @Positive(
                    message = "Invalid receiver account."
            )
            Long receiverAccountId,

            @NotNull(
                    message = "Transfer amount is required."
            )
            @DecimalMin(
                    value = "0.01",
                    message = "Minimum transfer amount is INR 0.01."
            )
            @DecimalMax(
                    value = "1000000.00",
                    message = "Maximum transfer amount is INR 1000000."
            )
            @Digits(
                    integer = 7,
                    fraction = 2,
                    message = "Invalid transfer amount format."
            )
            BigDecimal amount,

            @NotBlank(
                    message = "Idempotency key is required."
            )
            @Pattern(
                    regexp = UUID_PATTERN,
                    message = "Invalid idempotency key."
            )
            String idempotencyKey,

            @Size(
                    max = 255,
                    message = "Description cannot exceed 255 characters."
            )
            String description

    ) {

        @Override
        public String toString() {

            return "OwnTransferRequest[REDACTED]";
        }
    }

    // ==========================================
    // 20. OTHER CUSTOMER TRANSFER REQUEST DTO
    // ==========================================

    public record CustomerTransferRequest(

            @NotNull(
                    message = "Sender account is required."
            )
            @Positive(
                    message = "Invalid sender account."
            )
            Long senderAccountId,

            @NotBlank(
                    message = "Receiver account number is required."
            )
            @Pattern(
                    regexp = "[0-9]{12}",
                    message = "Account number must contain exactly 12 digits."
            )
            String receiverAccountNumber,

            @NotBlank(
                    message = "IFSC code is required."
            )
            @Pattern(
                    regexp = "(?i)NEXA0000001",
                    message = "Only NEXA BANK IFSC is supported."
            )
            String ifscCode,

            @NotNull(
                    message = "Transfer amount is required."
            )
            @DecimalMin(
                    value = "0.01",
                    message = "Minimum transfer amount is INR 0.01."
            )
            @DecimalMax(
                    value = "1000000.00",
                    message = "Maximum transfer amount is INR 1000000."
            )
            @Digits(
                    integer = 7,
                    fraction = 2,
                    message = "Invalid transfer amount format."
            )
            BigDecimal amount,

            @NotBlank(
                    message = "Idempotency key is required."
            )
            @Pattern(
                    regexp = UUID_PATTERN,
                    message = "Invalid idempotency key."
            )
            String idempotencyKey,

            @Size(
                    max = 255,
                    message = "Description cannot exceed 255 characters."
            )
            String description

    ) {

        @Override
        public String toString() {

            return "CustomerTransferRequest[REDACTED]";
        }
    }

    // ==========================================
    // 21. OTP CHALLENGE REQUEST DTO
    // ==========================================

    public record ChallengeRequest(

            @NotBlank(
                    message = "OTP challenge ID is required."
            )
            @Pattern(
                    regexp = UUID_PATTERN,
                    message = "Invalid OTP challenge ID."
            )
            String challengeId

    ) {

        @Override
        public String toString() {

            return "ChallengeRequest[REDACTED]";
        }
    }

    // ==========================================
    // 22. OTP VERIFICATION REQUEST DTO
    // ==========================================

    public record VerifyOtpRequest(

            @NotBlank(
                    message = "OTP challenge ID is required."
            )
            @Pattern(
                    regexp = UUID_PATTERN,
                    message = "Invalid OTP challenge ID."
            )
            String challengeId,

            @NotBlank(
                    message = "Verification OTP is required."
            )
            @Pattern(
                    regexp = "[0-9]{6}",
                    message = "OTP must contain exactly 6 digits."
            )
            String otp

    ) {

        @Override
        public String toString() {

            return "VerifyOtpRequest[REDACTED]";
        }
    }

    // ==========================================
    // 23. TRANSFER EXECUTION RESPONSE DTO
    // ==========================================

    public record TransferExecutionResponse(

            boolean success,

            String message,

            MoneyTransferService.TransferResponse transfer

    ) {
    }

    // ==========================================
    // 24. ERROR RESPONSE DTO
    // ==========================================

    public record ErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {
    }

    // ==========================================
    // END OF MONEY TRANSFER CONTROLLER
    // NEXA BANK
    // ==========================================

}

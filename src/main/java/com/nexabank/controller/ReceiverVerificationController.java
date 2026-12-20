package com.nexabank.controller;

import com.nexabank.service.ReceiverVerificationService;

import com.nexabank.service.ReceiverVerificationService
        .ReceiverVerificationResponse;

import com.nexabank.service.ReceiverVerificationService
        .TransferAccountResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@RestController
@RequestMapping("/api/transfers")
public class ReceiverVerificationController {

    /* ==========================================
       1. CONFIGURATION
    ========================================== */

    private static final int MAX_VERIFICATION_REQUESTS = 10;

    private static final long RATE_LIMIT_WINDOW = 60;

    private static final int MAX_RATE_LIMIT_ENTRIES = 10000;


    /* ==========================================
       2. DEPENDENCIES
    ========================================== */

    private final ReceiverVerificationService
            receiverVerificationService;

    private final ConcurrentHashMap<String, RateLimit>
            verificationLimits = new ConcurrentHashMap<>();


    /* ==========================================
       3. CONSTRUCTOR
    ========================================== */

    public ReceiverVerificationController(
            ReceiverVerificationService
                    receiverVerificationService
    ) {

        this.receiverVerificationService =
                receiverVerificationService;
    }


    /* ==========================================
       4. AVAILABLE SENDER ACCOUNTS

       GET /api/transfers/accounts
    ========================================== */

    @GetMapping("/accounts")
    public ResponseEntity<TransferAccountsResponse>
            getAvailableAccounts() {

        List<TransferAccountResponse> accounts =
                receiverVerificationService
                        .getAvailableSenderAccounts();

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(new TransferAccountsResponse(

                        true,

                        "Transfer accounts loaded successfully.",

                        accounts.size(),

                        accounts
                ));
    }


    /* ==========================================
       5. OWN ACCOUNT TRANSFER DESTINATIONS

       GET /api/transfers/accounts/{senderAccountId}/own
    ========================================== */

    @GetMapping("/accounts/{senderAccountId}/own")
    public ResponseEntity<TransferAccountsResponse>
            getOwnAccounts(

                    @PathVariable Long senderAccountId

            ) {

        List<TransferAccountResponse> accounts =
                receiverVerificationService
                        .getOwnTransferAccounts(
                                senderAccountId
                        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(new TransferAccountsResponse(

                        true,

                        "Own transfer accounts loaded successfully.",

                        accounts.size(),

                        accounts
                ));
    }


    /* ==========================================
       6. VERIFY OTHER CUSTOMER ACCOUNT

       POST /api/transfers/verify-receiver
    ========================================== */

    @PostMapping("/verify-receiver")
    public ResponseEntity<VerificationResponse>
            verifyReceiver(

                    @Valid
                    @RequestBody
                    ReceiverVerificationRequest request,

                    java.security.Principal principal

            ) {

        checkVerificationLimit(principal);

        ReceiverVerificationResponse receiver =
                receiverVerificationService
                        .verifyReceiver(

                                request.senderAccountId(),

                                request.receiverAccountNumber(),

                                request.ifscCode()
                        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(new VerificationResponse(

                        true,

                        "Receiver verified successfully.",

                        receiver
                ));
    }


    /* ==========================================
       7. VERIFY OWN ACCOUNT

       POST /api/transfers/verify-own-account
    ========================================== */

    @PostMapping("/verify-own-account")
    public ResponseEntity<VerificationResponse>
            verifyOwnAccount(

                    @Valid
                    @RequestBody
                    OwnAccountVerificationRequest request,

                    java.security.Principal principal

            ) {

        checkVerificationLimit(principal);

        ReceiverVerificationResponse receiver =
                receiverVerificationService
                        .verifyOwnAccount(

                                request.senderAccountId(),

                                request.receiverAccountId()
                        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(new VerificationResponse(

                        true,

                        "Own account verified successfully.",

                        receiver
                ));
    }


    /* ==========================================
       8. VERIFICATION RATE LIMITING
    ========================================== */

    private synchronized void checkVerificationLimit(
            java.security.Principal principal
    ) {

        if (principal == null
                || principal.getName() == null
                || principal.getName().isBlank()) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        String customerKey = principal
                .getName()
                .trim()
                .toLowerCase(java.util.Locale.ROOT);

        long now = Instant.now().getEpochSecond();

        verificationLimits.entrySet()
                .removeIf(entry ->
                        entry.getValue().expiresAt() <= now
                );

        if (!verificationLimits.containsKey(customerKey)
                && verificationLimits.size()
                    >= MAX_RATE_LIMIT_ENTRIES) {

            throw new VerificationRateLimitException();
        }

        AtomicBoolean allowed =
                new AtomicBoolean(false);

        verificationLimits.compute(
                customerKey,
                (key, current) -> {

                    if (current == null
                            || current.expiresAt() <= now) {

                        allowed.set(true);

                        return new RateLimit(

                                1,

                                now + RATE_LIMIT_WINDOW
                        );
                    }

                    if (current.requests()
                            >= MAX_VERIFICATION_REQUESTS) {

                        return current;
                    }

                    allowed.set(true);

                    return new RateLimit(

                            current.requests() + 1,

                            current.expiresAt()
                    );
                }
        );

        if (!allowed.get()) {

            throw new VerificationRateLimitException();
        }
    }


    /* ==========================================
       9. VALIDATION ERROR HANDLING
    ========================================== */

    @ExceptionHandler(
            MethodArgumentNotValidException.class
    )
    public ResponseEntity<ErrorResponse>
            handleValidationError(
                    MethodArgumentNotValidException exception
            ) {

        String message = exception
                .getBindingResult()
                .getFieldErrors()
                .stream()
                .findFirst()
                .map(error -> error.getDefaultMessage())
                .orElse("Invalid verification request.");

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "VALIDATION_FAILED",

                message
        );
    }


    /* ==========================================
       10. INVALID REQUEST HANDLING
    ========================================== */

    @ExceptionHandler({

            HttpMessageNotReadableException.class,

            MethodArgumentTypeMismatchException.class

    })
    public ResponseEntity<ErrorResponse>
            handleInvalidRequest(Exception exception) {

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "INVALID_REQUEST",

                "Invalid transfer verification request."
        );
    }


    /* ==========================================
       11. ACCOUNT VERIFICATION FAILURE
    ========================================== */

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse>
            handleVerificationFailure(
                    IllegalArgumentException exception
            ) {

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "VERIFICATION_FAILED",

                exception.getMessage()
        );
    }


    /* ==========================================
       12. ACCOUNT STATE ERROR
    ========================================== */

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse>
            handleAccountStateError(
                    IllegalStateException exception
            ) {

        return errorResponse(

                HttpStatus.CONFLICT,

                "ACCOUNT_UNAVAILABLE",

                "Account is currently unavailable for transfer."
        );
    }


    /* ==========================================
       13. AUTHORIZATION ERROR
    ========================================== */

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ErrorResponse>
            handleSecurityError(
                    SecurityException exception
            ) {

        return errorResponse(

                HttpStatus.FORBIDDEN,

                "ACCESS_DENIED",

                "You are not authorized to perform this operation."
        );
    }


    /* ==========================================
       14. RATE LIMIT ERROR
    ========================================== */

    @ExceptionHandler(
            VerificationRateLimitException.class
    )
    public ResponseEntity<ErrorResponse>
            handleRateLimit(
                    VerificationRateLimitException exception
            ) {

        return ResponseEntity

                .status(HttpStatus.TOO_MANY_REQUESTS)

                .cacheControl(CacheControl.noStore())

                .header("Retry-After", "60")

                .body(new ErrorResponse(

                        false,

                        "VERIFICATION_RATE_LIMIT",

                        "Too many verification requests. Please wait 60 seconds."
                ));
    }


    /* ==========================================
       15. ERROR RESPONSE BUILDER
    ========================================== */

    private ResponseEntity<ErrorResponse> errorResponse(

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


    /* ==========================================
       16. RECEIVER VERIFICATION REQUEST DTO
    ========================================== */

    public record ReceiverVerificationRequest(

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
                    regexp = "[A-Za-z]{4}0[A-Za-z0-9]{6}",
                    message = "Invalid IFSC code."
            )
            String ifscCode

    ) {

        @Override
        public String toString() {

            return "ReceiverVerificationRequest[REDACTED]";
        }
    }


    /* ==========================================
       17. OWN ACCOUNT VERIFICATION REQUEST DTO
    ========================================== */

    public record OwnAccountVerificationRequest(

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
            Long receiverAccountId

    ) {
    }


    /* ==========================================
       18. VERIFICATION RESPONSE DTO
    ========================================== */

    public record VerificationResponse(

            boolean success,

            String message,

            ReceiverVerificationResponse receiver

    ) {
    }


    /* ==========================================
       19. TRANSFER ACCOUNTS RESPONSE DTO
    ========================================== */

    public record TransferAccountsResponse(

            boolean success,

            String message,

            int totalAccounts,

            List<TransferAccountResponse> accounts

    ) {
    }


    /* ==========================================
       20. ERROR RESPONSE DTO
    ========================================== */

    public record ErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {
    }


    /* ==========================================
       21. RATE LIMIT RECORD
    ========================================== */

    private record RateLimit(

            int requests,

            long expiresAt

    ) {
    }


    /* ==========================================
       22. RATE LIMIT EXCEPTION
    ========================================== */

    private static class VerificationRateLimitException
            extends RuntimeException {

        public VerificationRateLimitException() {

            super("Verification rate limit exceeded.");
        }
    }


    /* ==========================================
       END OF RECEIVER VERIFICATION CONTROLLER
       NEXA BANK
    ========================================== */

}

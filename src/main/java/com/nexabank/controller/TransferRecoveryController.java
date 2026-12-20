package com.nexabank.controller;

import com.nexabank.service.TransferRecoveryService;

import com.nexabank.service.TransferRecoveryService
        .RecoveryResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;

import org.springframework.web.bind
        .MethodArgumentNotValidException;

import org.springframework.http.converter
        .HttpMessageNotReadableException;

import org.springframework.dao.DataAccessException;

import org.springframework.transaction.TransactionException;

@RestController
@RequestMapping(
        value = "/api/transfers",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class TransferRecoveryController {

    // ==========================================
    // 1. CONFIGURATION
    // ==========================================

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    TransferRecoveryController.class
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

    private final TransferRecoveryService
            transferRecoveryService;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public TransferRecoveryController(
            TransferRecoveryService
                    transferRecoveryService
    ) {

        this.transferRecoveryService =
                transferRecoveryService;
    }

    // ==========================================
    // 4. RECOVER ORIGINAL TRANSFER
    //
    // POST /api/transfers/recover
    //
    // This endpoint never executes a transfer.
    // ==========================================

    @PostMapping(
            value = "/recover",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<RecoveryResponse>
            recoverTransfer(

                    @Valid
                    @RequestBody
                    RecoveryRequest request
            ) {

        RecoveryResponse response =
                transferRecoveryService
                        .recoverTransfer(
                                request.idempotencyKey()
                        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(response);
    }

    // ==========================================
    // 5. REQUEST VALIDATION ERROR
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
                                "Invalid recovery request."
                        );

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "VALIDATION_FAILED",

                message
        );
    }

    // ==========================================
    // 6. INVALID JSON REQUEST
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

                "Invalid transfer recovery request."
        );
    }

    // ==========================================
    // 7. INVALID IDEMPOTENCY KEY
    // ==========================================

    @ExceptionHandler(
            IllegalArgumentException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidKey(
                    IllegalArgumentException exception
            ) {

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "INVALID_RECOVERY_KEY",

                "Invalid transfer recovery key."
        );
    }

    // ==========================================
    // 8. AUTHORIZATION FAILURE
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

                "You are not authorized to recover this transfer."
        );
    }

    // ==========================================
    // 9. RECEIPT VALIDATION FAILURE
    // ==========================================

    @ExceptionHandler(
            IllegalStateException.class
    )
    public ResponseEntity<ErrorResponse>
            handleReceiptError(
                    IllegalStateException exception
            ) {

        LOGGER.error(
                "TRANSFER RECOVERY: Receipt unavailable."
        );

        return errorResponse(

                HttpStatus.CONFLICT,

                "RECEIPT_UNAVAILABLE",

                "Unable to recover the transfer receipt. "
                + "Please check your transaction history."
        );
    }

    // ==========================================
    // 10. DATABASE FAILURE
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

                "TRANSFER RECOVERY: Database failure. Type: {}",

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                "RECOVERY_UNAVAILABLE",

                "Transfer recovery is temporarily unavailable. "
                + "The original transfer status is not confirmed. "
                + "Please check again before retrying."
        );
    }

    // ==========================================
    // 11. UNEXPECTED ERROR
    // ==========================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse>
            handleUnexpectedError(
                    Exception exception
            ) {

        LOGGER.error(

                "TRANSFER RECOVERY: Unexpected failure. Type: {}",

                exception.getClass().getSimpleName()
        );

        return errorResponse(

                HttpStatus.INTERNAL_SERVER_ERROR,

                "RECOVERY_PROCESSING_ERROR",

                "Unable to confirm the transfer status. "
                + "Please check your transaction history."
        );
    }

    // ==========================================
    // 12. ERROR RESPONSE BUILDER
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
    // 13. RECOVERY REQUEST DTO
    // ==========================================

    public record RecoveryRequest(

            @NotBlank(
                    message = "Recovery key is required."
            )
            @Pattern(
                    regexp = UUID_PATTERN,
                    message = "Invalid recovery key."
            )
            String idempotencyKey

    ) {

        @Override
        public String toString() {

            return "RecoveryRequest[REDACTED]";
        }
    }

    // ==========================================
    // 14. ERROR RESPONSE DTO
    // ==========================================

    public record ErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {
    }

    // ==========================================
    // END OF TRANSFER RECOVERY CONTROLLER
    // NEXA BANK
    // ==========================================

}

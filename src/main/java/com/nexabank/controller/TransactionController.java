package com.nexabank.controller;

import com.nexabank.model.Transaction.TransactionType;

import com.nexabank.service.TransactionService;
import com.nexabank.service.TransactionService.TransactionResponse;
import com.nexabank.service.TransactionService.TransactionSummary;
import com.nexabank.service.TransactionService.PeriodSummary;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

import org.springframework.data.domain.Page;

import org.springframework.format.annotation.DateTimeFormat;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.security.access.AccessDeniedException;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private static final Logger logger =
            LoggerFactory.getLogger(
                    TransactionController.class
            );

    private final TransactionService transactionService;

    public TransactionController(
            TransactionService transactionService
    ) {
        this.transactionService = transactionService;
    }

    // ==========================================
    // DEPOSIT MONEY
    // ==========================================

    @PostMapping("/deposit")
    public ResponseEntity<TransactionResult> deposit(
            @Valid @RequestBody TransactionRequest request
    ) {

        TransactionResponse transaction =
                transactionService.deposit(
                        request.accountId(),
                        request.amount(),
                        request.idempotencyKey(),
                        request.description()
                );

        return transactionResult(
                transaction,
                "Deposit completed successfully."
        );
    }

    // ==========================================
    // WITHDRAW MONEY
    // ==========================================

    @PostMapping("/withdraw")
    public ResponseEntity<TransactionResult> withdraw(
            @Valid @RequestBody TransactionRequest request
    ) {

        TransactionResponse transaction =
                transactionService.withdraw(
                        request.accountId(),
                        request.amount(),
                        request.idempotencyKey(),
                        request.description()
                );

        return transactionResult(
                transaction,
                "Withdrawal completed successfully."
        );
    }

    // ==========================================
    // GET ALL USER TRANSACTIONS
    // ==========================================

    @GetMapping
    public ResponseEntity<TransactionListResponse>
    getMyTransactions(

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        Page<TransactionResponse> transactions =
                transactionService.getMyTransactions(
                        page,
                        size
                );

        return paginatedResponse(transactions);
    }

    // ==========================================
    // GET ACCOUNT TRANSACTIONS
    // ==========================================

    @GetMapping("/account/{accountId}")
    public ResponseEntity<TransactionListResponse>
    getAccountTransactions(

            @PathVariable Long accountId,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        Page<TransactionResponse> transactions =
                transactionService.getAccountTransactions(
                        accountId,
                        page,
                        size
                );

        return paginatedResponse(transactions);
    }

    // ==========================================
    // GET TRANSACTION DETAILS
    // ==========================================

    @GetMapping("/{transactionId}")
    public ResponseEntity<TransactionResult>
    getTransactionDetails(

            @PathVariable Long transactionId

    ) {

        TransactionResponse transaction =
                transactionService.getTransactionDetails(
                        transactionId
                );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new TransactionResult(
                        true,
                        "Transaction retrieved successfully.",
                        transaction
                ));
    }

    // ==========================================
    // SEARCH BY REFERENCE NUMBER
    // ==========================================

    @GetMapping("/reference/{reference}")
    public ResponseEntity<TransactionResult>
    getTransactionByReference(

            @PathVariable String reference

    ) {

        TransactionResponse transaction =
                transactionService.getTransactionByReference(
                        reference
                );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new TransactionResult(
                        true,
                        "Transaction retrieved successfully.",
                        transaction
                ));
    }

    // ==========================================
    // FILTER BY TRANSACTION TYPE
    // ==========================================

    @GetMapping("/type/{type}")
    public ResponseEntity<TransactionListResponse>
    getTransactionsByType(

            @PathVariable TransactionType type,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        Page<TransactionResponse> transactions =
                transactionService.getTransactionsByType(
                        type,
                        page,
                        size
                );

        return paginatedResponse(transactions);
    }

    // ==========================================
    // FILTER BY DATE RANGE
    // ==========================================

    @GetMapping("/date-range")
    public ResponseEntity<TransactionListResponse>
    getTransactionsByDate(

            @RequestParam
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime startDate,

            @RequestParam
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime endDate,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        Page<TransactionResponse> transactions =
                transactionService.getTransactionsByDate(
                        startDate,
                        endDate,
                        page,
                        size
                );

        return paginatedResponse(transactions);
    }

    // ==========================================
    // TRANSACTION SUMMARY
    // ==========================================

    @GetMapping("/summary")
    public ResponseEntity<SummaryResponse>
    getTransactionSummary() {

        TransactionSummary summary =
                transactionService.getTransactionSummary();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new SummaryResponse(
                        true,
                        "Transaction summary retrieved.",
                        summary
                ));
    }

    // ==========================================
    // PERIOD BASED ANALYTICS
    // ==========================================

    @GetMapping("/analytics")
    public ResponseEntity<AnalyticsResponse>
    getPeriodAnalytics(

            @RequestParam
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime startDate,

            @RequestParam
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime endDate

    ) {

        PeriodSummary summary =
                transactionService.getPeriodSummary(
                        startDate,
                        endDate
                );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new AnalyticsResponse(
                        true,
                        "Transaction analytics retrieved.",
                        summary
                ));
    }

    // ==========================================
    // TRANSACTION RESPONSE HELPER
    // ==========================================

    private ResponseEntity<TransactionResult>
    transactionResult(
            TransactionResponse transaction,
            String message
    ) {

        boolean duplicate =
                transaction.duplicateRequest();

        HttpStatus status = duplicate
                ? HttpStatus.OK
                : HttpStatus.CREATED;

        String responseMessage = duplicate
                ? "Transaction was already completed."
                : message;

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(new TransactionResult(
                        true,
                        responseMessage,
                        transaction
                ));
    }

    // ==========================================
    // PAGINATION RESPONSE HELPER
    // ==========================================

    private ResponseEntity<TransactionListResponse>
    paginatedResponse(
            Page<TransactionResponse> transactions
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new TransactionListResponse(

                        true,

                        "Transactions retrieved successfully.",

                        transactions.getContent(),

                        transactions.getNumber(),

                        transactions.getSize(),

                        transactions.getTotalElements(),

                        transactions.getTotalPages(),

                        transactions.isFirst(),

                        transactions.isLast()
                ));
    }

    // ==========================================
    // VALIDATION ERROR HANDLER
    // ==========================================

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<ErrorResponse>
    handleValidationError(Exception exception) {

        return error(
                HttpStatus.BAD_REQUEST,
                "INVALID_REQUEST",
                "Please provide valid transaction details."
        );
    }

    // ==========================================
    // INVALID ARGUMENT HANDLER
    // ==========================================

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse>
    handleInvalidArgument(
            IllegalArgumentException exception
    ) {

        String message = exception.getMessage();

        if ("Account not found.".equals(message)) {

            return error(
                    HttpStatus.NOT_FOUND,
                    "ACCOUNT_NOT_FOUND",
                    "Account not found."
            );
        }

        if ("Transaction not found.".equals(message)) {

            return error(
                    HttpStatus.NOT_FOUND,
                    "TRANSACTION_NOT_FOUND",
                    "Transaction not found."
            );
        }

        return error(
                HttpStatus.BAD_REQUEST,
                "INVALID_TRANSACTION",
                "Invalid transaction details or amount."
        );
    }

    // ==========================================
    // FINANCIAL ERROR HANDLER
    // ==========================================

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse>
    handleTransactionError(
            IllegalStateException exception
    ) {

        String message = exception.getMessage();

        if ("Insufficient account balance."
                .equals(message)) {

            return error(
                    HttpStatus.CONFLICT,
                    "INSUFFICIENT_BALANCE",
                    "Insufficient account balance."
            );
        }

        if ("Transactions are not allowed for this account."
                .equals(message)) {

            return error(
                    HttpStatus.CONFLICT,
                    "ACCOUNT_RESTRICTED",
                    "Transactions are not allowed for this account."
            );
        }

        if ("Idempotency key already used for a different transaction."
                .equals(message)) {

            return error(
                    HttpStatus.CONFLICT,
                    "DUPLICATE_REQUEST_CONFLICT",
                    "This request ID belongs to a different transaction."
            );
        }

        logger.warn(
                "Transaction service rejected an operation."
        );

        return error(
                HttpStatus.SERVICE_UNAVAILABLE,
                "TRANSACTION_UNAVAILABLE",
                "Transaction service is temporarily unavailable."
        );
    }

    // ==========================================
    // ACCESS DENIED
    // ==========================================

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse>
    handleAccessDenied(
            AccessDeniedException exception
    ) {

        return error(
                HttpStatus.FORBIDDEN,
                "ACCESS_DENIED",
                "You are not authorized to perform this operation."
        );
    }

    // ==========================================
    // DATABASE CONFLICT
    // ==========================================

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse>
    handleDatabaseConflict(
            DataIntegrityViolationException exception
    ) {

        logger.warn(
                "Transaction database constraint rejected an operation."
        );

        return error(
                HttpStatus.CONFLICT,
                "DATABASE_CONFLICT",
                "Transaction could not be confirmed. Check transaction history before retrying."
        );
    }

    // ==========================================
    // DATABASE ERROR
    // ==========================================

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse>
    handleDatabaseError(
            DataAccessException exception
    ) {

        logger.error(
                "Transaction database operation failed."
        );

        return error(
                HttpStatus.SERVICE_UNAVAILABLE,
                "DATABASE_UNAVAILABLE",
                "Unable to confirm transaction status. Please check transaction history."
        );
    }

    // ==========================================
    // UNEXPECTED ERROR
    // ==========================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse>
    handleUnexpectedError(Exception exception) {

        String errorId = UUID.randomUUID().toString();

        logger.error(
                "Unexpected transaction error. ID: {}, Type: {}",
                errorId,
                exception.getClass().getSimpleName()
        );

        return error(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Unable to confirm transaction status. Reference: "
                        + errorId
        );
    }

    // ==========================================
    // ERROR RESPONSE HELPER
    // ==========================================

    private ResponseEntity<ErrorResponse> error(
            HttpStatus status,
            String errorCode,
            String message
    ) {

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(new ErrorResponse(
                        false,
                        errorCode,
                        message
                ));
    }

    // ==========================================
    // REQUEST DTO
    // ==========================================

    public record TransactionRequest(

            @NotNull
            @Positive
            Long accountId,

            @NotNull
            @DecimalMin("0.01")
            @DecimalMax("1000000.00")
            @Digits(integer = 7, fraction = 2)
            BigDecimal amount,

            @NotBlank
            @Pattern(
                regexp = "^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-"
                       + "[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-"
                       + "[a-fA-F0-9]{12}$"
            )
            String idempotencyKey,

            @Size(max = 255)
            String description

    ) {
    }

    // ==========================================
    // RESPONSE DTOs
    // ==========================================

    public record TransactionResult(

            boolean success,

            String message,

            TransactionResponse transaction

    ) {
    }

    public record TransactionListResponse(

            boolean success,

            String message,

            List<TransactionResponse> transactions,

            int page,

            int size,

            long totalElements,

            int totalPages,

            boolean first,

            boolean last

    ) {
    }

    public record SummaryResponse(

            boolean success,

            String message,

            TransactionSummary summary

    ) {
    }

    public record AnalyticsResponse(

            boolean success,

            String message,

            PeriodSummary analytics

    ) {
    }

    public record ErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {
    }
}

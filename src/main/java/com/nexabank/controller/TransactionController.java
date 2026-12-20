package com.nexabank.controller;

import com.nexabank.model.Transaction.TransactionType;

import com.nexabank.service.TransactionService;
import com.nexabank.service.TransactionService.TransactionResponse;
import com.nexabank.service.TransactionService.TransactionSummary;
import com.nexabank.service.TransactionService.PeriodSummary;
import com.nexabank.service.TransactionService.TransactionHistoryResponse;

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

/* ==========================================
   NEXA BANK - TRANSACTION CONTROLLER
   Advanced Transaction History REST API
========================================== */

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private static final Logger logger =
            LoggerFactory.getLogger(
                    TransactionController.class
            );

    private final TransactionService transactionService;

    /* ==========================================
       1. CONSTRUCTOR
    ========================================== */

    public TransactionController(
            TransactionService transactionService
    ) {

        this.transactionService =
                transactionService;
    }

    /* ==========================================
       2. DEPOSIT MONEY
    ========================================== */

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

    /* ==========================================
       3. WITHDRAW MONEY
    ========================================== */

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

    /* ==========================================
       4. GET ALL USER TRANSACTIONS
    ========================================== */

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

    /* ==========================================
       5. GET ACCOUNT TRANSACTIONS
    ========================================== */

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

    /* ==========================================
       6. GET TRANSACTION DETAILS
    ========================================== */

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

    /* ==========================================
       7. SEARCH BY REFERENCE NUMBER
    ========================================== */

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

    /* ==========================================
       8. FILTER BY TRANSACTION TYPE
    ========================================== */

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

    /* ==========================================
       9. FILTER BY DATE RANGE
    ========================================== */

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

    /* ==========================================
       10. TRANSACTION SUMMARY
    ========================================== */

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

    /* ==========================================
       11. PERIOD BASED ANALYTICS
    ========================================== */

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

    /* ==========================================
       PHASE 25
       ADVANCED TRANSACTION HISTORY APIs
    ========================================== */

    /* ==========================================
       12. COMPLETE TRANSACTION HISTORY
       WITH FINANCIAL SUMMARY
    ========================================== */

    @GetMapping("/history")
    public ResponseEntity<HistoryResponse>
    getTransactionHistory(

            @RequestParam(
                    name = "accountId",
                    required = false
            )
            Long accountId,

            @RequestParam(
                    name = "type",
                    required = false
            )
            TransactionType transactionType,

            @RequestParam(
                    name = "startDate",
                    required = false
            )
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime startDate,

            @RequestParam(
                    name = "endDate",
                    required = false
            )
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime endDate,

            @RequestParam(
                    name = "reference",
                    required = false
            )
            String reference,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        TransactionHistoryResponse history =

                transactionService.getTransactionHistory(
                        accountId,
                        transactionType,
                        startDate,
                        endDate,
                        reference,
                        page,
                        size
                );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(new HistoryResponse(

                        true,

                        "Transaction history retrieved successfully.",

                        history.transactions(),

                        history.summary(),

                        history.page(),

                        history.size(),

                        history.totalElements(),

                        history.totalPages(),

                        history.first(),

                        history.last()
                ));
    }

    /* ==========================================
       13. ADVANCED TRANSACTION FILTER
    ========================================== */

    @GetMapping("/filter")
    public ResponseEntity<TransactionListResponse>
    getFilteredTransactions(

            @RequestParam(
                    name = "accountId",
                    required = false
            )
            Long accountId,

            @RequestParam(
                    name = "type",
                    required = false
            )
            TransactionType transactionType,

            @RequestParam(
                    name = "startDate",
                    required = false
            )
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime startDate,

            @RequestParam(
                    name = "endDate",
                    required = false
            )
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime endDate,

            @RequestParam(
                    name = "reference",
                    required = false
            )
            String reference,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        Page<TransactionResponse> transactions =

                transactionService.getFilteredTransactions(
                        accountId,
                        transactionType,
                        startDate,
                        endDate,
                        reference,
                        page,
                        size
                );

        return paginatedResponse(transactions);
    }

    /* ==========================================
       14. FILTERED FINANCIAL SUMMARY
    ========================================== */

    @GetMapping("/filtered-summary")
    public ResponseEntity<SummaryResponse>
    getFilteredTransactionSummary(

            @RequestParam(
                    name = "accountId",
                    required = false
            )
            Long accountId,

            @RequestParam(
                    name = "type",
                    required = false
            )
            TransactionType transactionType,

            @RequestParam(
                    name = "startDate",
                    required = false
            )
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime startDate,

            @RequestParam(
                    name = "endDate",
                    required = false
            )
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime endDate,

            @RequestParam(
                    name = "reference",
                    required = false
            )
            String reference

    ) {

        TransactionSummary summary =

                transactionService
                        .getFilteredTransactionSummary(
                                accountId,
                                transactionType,
                                startDate,
                                endDate,
                                reference
                        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(new SummaryResponse(
                        true,
                        "Filtered transaction summary retrieved.",
                        summary
                ));
    }

    /* ==========================================
       15. ACCOUNT WISE DATE RANGE HISTORY
    ========================================== */

    @GetMapping("/account/{accountId}/date-range")
    public ResponseEntity<TransactionListResponse>
    getAccountTransactionsByDateRange(

            @PathVariable Long accountId,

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

                transactionService
                        .getAccountTransactionsByDateRange(
                                accountId,
                                startDate,
                                endDate,
                                page,
                                size
                        );

        return paginatedResponse(transactions);
    }

    /* ==========================================
       16. TRANSACTION RESPONSE HELPER
    ========================================== */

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

    /* ==========================================
       17. PAGINATION RESPONSE HELPER
    ========================================== */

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

    /* ==========================================
       18. VALIDATION ERROR HANDLER
    ========================================== */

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
                "Please provide valid transaction details or filters."
        );
    }

    /* ==========================================
       19. INVALID ARGUMENT HANDLER
    ========================================== */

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

        if ("Invalid transaction date range."
                .equals(message)) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DATE_RANGE",
                    "Start date must be before end date."
            );
        }

        if ("Date is outside the supported range."
                .equals(message)) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DATE_RANGE",
                    "Please select a supported date range."
            );
        }

        if ("Invalid page number.".equals(message)) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_PAGINATION",
                    "Invalid page number."
            );
        }

        if ("Page size must be between 1 and 100."
                .equals(message)) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_PAGINATION",
                    "Page size must be between 1 and 100."
            );
        }

        if (
                "Invalid transaction reference."
                        .equals(message)

                ||

                "Enter a valid NEXA transaction reference."
                        .equals(message)
        ) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_REFERENCE",
                    "Please enter a valid NEXA transaction reference."
            );
        }

        if ("Invalid account ID.".equals(message)) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_ACCOUNT",
                    "Please select a valid account."
            );
        }

        if (
                "Unsupported transaction type."
                        .equals(message)

                ||

                "Transaction type is required."
                        .equals(message)
        ) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_TRANSACTION_TYPE",
                    "Please select a valid transaction type."
            );
        }

        return error(
                HttpStatus.BAD_REQUEST,
                "INVALID_TRANSACTION",
                "Invalid transaction details or amount."
        );
    }

    /* ==========================================
       20. FINANCIAL ERROR HANDLER
    ========================================== */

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

        if (

                "Transaction summary is inconsistent."
                        .equals(message)

                ||

                "Transaction history is inconsistent."
                        .equals(message)

                ||

                "Invalid stored financial value."
                        .equals(message)

                ||

                "Invalid stored financial precision."
                        .equals(message)

        ) {

            logger.error(
                    "Transaction history financial validation failed."
            );

            return error(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "HISTORY_UNAVAILABLE",
                    "Transaction history is temporarily unavailable. Please try again later."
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

    /* ==========================================
       21. ACCESS DENIED
    ========================================== */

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

    /* ==========================================
       22. DATABASE CONFLICT
    ========================================== */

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

    /* ==========================================
       23. DATABASE ERROR
    ========================================== */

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
                "Transaction data is temporarily unavailable. If you submitted a transaction, check its history before retrying."
        );
    }

    /* ==========================================
       24. UNEXPECTED ERROR
    ========================================== */

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse>
    handleUnexpectedError(Exception exception) {

        String errorId =
                UUID.randomUUID().toString();

        logger.error(
                "Unexpected transaction error. ID: {}, Type: {}",
                errorId,
                exception.getClass().getSimpleName()
        );

        return error(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Unable to complete the transaction request. Reference: "
                        + errorId
        );
    }

    /* ==========================================
       25. ERROR RESPONSE HELPER
    ========================================== */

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

    /* ==========================================
       REQUEST AND RESPONSE DTOs
    ========================================== */

    /* ==========================================
       26. TRANSACTION REQUEST
    ========================================== */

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

    /* ==========================================
       27. TRANSACTION RESULT
    ========================================== */

    public record TransactionResult(

            boolean success,

            String message,

            TransactionResponse transaction

    ) {
    }

    /* ==========================================
       28. PAGINATED TRANSACTION LIST
    ========================================== */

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

    /* ==========================================
       29. TRANSACTION SUMMARY RESPONSE
    ========================================== */

    public record SummaryResponse(

            boolean success,

            String message,

            TransactionSummary summary

    ) {
    }

    /* ==========================================
       30. ANALYTICS RESPONSE
    ========================================== */

    public record AnalyticsResponse(

            boolean success,

            String message,

            PeriodSummary analytics

    ) {
    }

    /* ==========================================
       31. ADVANCED HISTORY RESPONSE
    ========================================== */

    public record HistoryResponse(

            boolean success,

            String message,

            List<TransactionResponse> transactions,

            TransactionSummary summary,

            int page,

            int size,

            long totalElements,

            int totalPages,

            boolean first,

            boolean last

    ) {
    }

    /* ==========================================
       32. ERROR RESPONSE
    ========================================== */

    public record ErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {
    }
}

/* ==========================================
   END OF NEXA BANK TRANSACTION CONTROLLER
========================================== */

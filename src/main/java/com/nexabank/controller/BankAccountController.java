package com.nexabank.controller;

import com.nexabank.model.BankAccount.AccountType;
import com.nexabank.service.BankAccountService;
import com.nexabank.service.BankAccountService.AccountResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.AccessDeniedException;

import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/accounts")
public class BankAccountController {

    private static final Logger logger =
            LoggerFactory.getLogger(
                    BankAccountController.class
            );

    private final BankAccountService bankAccountService;


    // Constructor

    public BankAccountController(
            BankAccountService bankAccountService
    ) {

        this.bankAccountService = bankAccountService;
    }


    // Create New Bank Account

    @PostMapping("/create")
    public ResponseEntity<?> createAccount(
            @Valid @RequestBody CreateAccountRequest request
    ) {

        AccountResponse account =
                bankAccountService.createAccount(
                        request.accountType()
                );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(new SingleAccountResponse(

                        true,

                        "Bank account created successfully.",

                        account
                ));
    }


    // Get All Accounts of Logged-in User

    @GetMapping
    public ResponseEntity<?> getMyAccounts() {

        List<AccountResponse> accounts =
                bankAccountService.getMyAccounts();

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(new AccountListResponse(

                        true,

                        "Accounts retrieved successfully.",

                        accounts.size(),

                        accounts
                ));
    }


    // Get Individual Account Details

    @GetMapping("/{accountId}")
    public ResponseEntity<?> getAccountDetails(
            @PathVariable Long accountId
    ) {

        AccountResponse account =
                bankAccountService.getAccountDetails(
                        accountId
                );

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(new SingleAccountResponse(

                        true,

                        "Account details retrieved successfully.",

                        account
                ));
    }


    // Get Account Summary

    @GetMapping("/summary")
    public ResponseEntity<?> getAccountSummary() {

        List<AccountResponse> accounts =
                bankAccountService.getMyAccounts();

        BigDecimal totalBalance = accounts.stream()
                .filter(account ->
                    !"CLOSED".equals(account.accountStatus())
                )
                .map(AccountResponse::balance)
                .reduce(
                    new BigDecimal("0.00"),
                    BigDecimal::add
                );

        long activeAccounts = accounts.stream()
                .filter(account ->
                    "ACTIVE".equals(account.accountStatus())
                )
                .count();

        long frozenAccounts = accounts.stream()
                .filter(account ->
                    "FROZEN".equals(account.accountStatus())
                )
                .count();

        long closedAccounts = accounts.stream()
                .filter(account ->
                    "CLOSED".equals(account.accountStatus())
                )
                .count();

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(new AccountSummaryResponse(

                        true,

                        totalBalance,

                        accounts.size(),

                        activeAccounts,

                        frozenAccounts,

                        closedAccounts,

                        "INR"
                ));
    }


    // Invalid Request Handler

    @ExceptionHandler({
        MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class
    })
    public ResponseEntity<ErrorResponse> handleInvalidRequest(
            Exception exception
    ) {

        return error(

                HttpStatus.BAD_REQUEST,

                "INVALID_REQUEST",

                "Please provide valid account details."
        );
    }


    // Illegal Argument Handler

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleInvalidArgument(
            IllegalArgumentException exception
    ) {

        if ("Account not found.".equals(
                exception.getMessage()
        )) {

            return error(

                    HttpStatus.NOT_FOUND,

                    "ACCOUNT_NOT_FOUND",

                    "Account not found."
            );
        }

        return error(

                HttpStatus.BAD_REQUEST,

                "INVALID_ACCOUNT_REQUEST",

                "Invalid account details."
        );
    }


    // Account Creation Conflict Handler

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleAccountConflict(
            IllegalStateException exception
    ) {

        String message = exception.getMessage();

        if ("Maximum account limit reached.".equals(message)
                ||
            "An account of this type already exists.".equals(message)) {

            return error(

                    HttpStatus.CONFLICT,

                    "ACCOUNT_LIMIT_REACHED",

                    message
            );
        }

        logger.warn("Bank account operation unavailable.");

        return error(

                HttpStatus.SERVICE_UNAVAILABLE,

                "ACCOUNT_SERVICE_UNAVAILABLE",

                "Account service is temporarily unavailable."
        );
    }


    // Access Denied Handler

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(
            AccessDeniedException exception
    ) {

        return error(

                HttpStatus.FORBIDDEN,

                "ACCESS_DENIED",

                "You are not authorized to perform this action."
        );
    }


    // Database Constraint Handler

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDatabaseConflict(
            DataIntegrityViolationException exception
    ) {

        logger.warn("Bank account database constraint conflict.");

        return error(

                HttpStatus.CONFLICT,

                "DATABASE_CONFLICT",

                "Unable to create account. Please try again."
        );
    }


    // Database Error Handler

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse> handleDatabaseError(
            DataAccessException exception
    ) {

        logger.error(

                "Bank account database operation failed: {}",

                exception.getClass().getSimpleName()
        );

        return error(

                HttpStatus.SERVICE_UNAVAILABLE,

                "DATABASE_UNAVAILABLE",

                "Banking service is temporarily unavailable."
        );
    }


    // Common Error Response

    private ResponseEntity<ErrorResponse> error(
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


    // Request DTO

    public record CreateAccountRequest(

            @NotNull(message = "Account type is required.")

            AccountType accountType

    ) {
    }


    // Single Account Response DTO

    public record SingleAccountResponse(

            boolean success,

            String message,

            AccountResponse account

    ) {
    }


    // Account List Response DTO

    public record AccountListResponse(

            boolean success,

            String message,

            int totalAccounts,

            List<AccountResponse> accounts

    ) {
    }


    // Account Summary Response DTO

    public record AccountSummaryResponse(

            boolean success,

            BigDecimal totalBalance,

            long totalAccounts,

            long activeAccounts,

            long frozenAccounts,

            long closedAccounts,

            String currency

    ) {
    }


    // Error Response DTO

    public record ErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {
    }
}

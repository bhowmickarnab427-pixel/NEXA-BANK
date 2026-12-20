package com.nexabank.controller;

import com.nexabank.service.StatementService;
import com.nexabank.service.StatementService.StatementPdf;
import com.nexabank.service.TransactionService.StatementData;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.format.annotation.DateTimeFormat;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.AccessDeniedException;

import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.time.LocalDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/transactions/statement")
public class StatementController {

    /* ==========================================
       1. CONFIGURATION
    ========================================== */

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    StatementController.class
            );

    private final StatementService statementService;

    /* ==========================================
       2. CONSTRUCTOR
    ========================================== */

    public StatementController(
            StatementService statementService
    ) {

        this.statementService = statementService;

    }

    /* ==========================================
       3. STATEMENT PREVIEW API
    ========================================== */

    @GetMapping("/preview")
    public ResponseEntity<StatementPreviewResponse>
    getStatementPreview(

            @RequestParam("accountId")
            Long accountId,

            @RequestParam("startDate")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime startDate,

            @RequestParam("endDate")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime endDate

    ) {

        validateRequest(
                accountId,
                startDate,
                endDate
        );

        StatementData statement =
                statementService.getStatementPreview(
                        accountId,
                        startDate,
                        endDate
                );

        StatementPreviewResponse response =
                new StatementPreviewResponse(

                        true,

                        "Bank statement retrieved successfully.",

                        statement

                );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .header("Pragma", "no-cache")

                .header("X-Content-Type-Options", "nosniff")

                .body(response);

    }

    /* ==========================================
       4. STANDARD PDF DOWNLOAD API
    ========================================== */

    @GetMapping("/download")
    public ResponseEntity<byte[]> downloadStatement(

            @RequestParam("accountId")
            Long accountId,

            @RequestParam("startDate")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime startDate,

            @RequestParam("endDate")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            LocalDateTime endDate

    ) {

        validateRequest(
                accountId,
                startDate,
                endDate
        );

        StatementPdf pdf =
                statementService.generateStatementPdf(
                        accountId,
                        startDate,
                        endDate
                );

        return buildPdfResponse(pdf);

    }

    /* ==========================================
       5. PASSWORD PROTECTED PDF DOWNLOAD
    ========================================== */

    @PostMapping(
            value = "/protected-download",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<byte[]>
    downloadProtectedStatement(

            @Valid
            @RequestBody
            ProtectedStatementRequest request

    ) {

        validateRequest(
                request.accountId(),
                request.startDate(),
                request.endDate()
        );

        StatementPdf pdf =
                statementService
                        .generateProtectedStatementPdf(

                                request.accountId(),

                                request.startDate(),

                                request.endDate(),

                                request.password()

                        );

        if (!pdf.passwordProtected()) {

            throw new IllegalStateException(
                    "PDF protection could not be confirmed."
            );

        }

        return buildPdfResponse(pdf);

    }

    /* ==========================================
       6. REQUEST VALIDATION
    ========================================== */

    private void validateRequest(

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        if (accountId == null || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Please select a valid bank account."
            );

        }

        if (startDate == null || endDate == null) {

            throw new IllegalArgumentException(
                    "Statement start date and end date are required."
            );

        }

        if (startDate.getYear() < 1000 ||
                startDate.getYear() > 9999 ||
                endDate.getYear() < 1000 ||
                endDate.getYear() > 9999) {

            throw new IllegalArgumentException(
                    "Invalid statement date."
            );

        }

        if (!startDate.isBefore(endDate)) {

            throw new IllegalArgumentException(
                    "Statement start date must be before end date."
            );

        }

        LocalDateTime now = LocalDateTime.now();

        LocalDateTime tomorrow =
                now.toLocalDate()
                        .plusDays(1)
                        .atStartOfDay();

        if (startDate.isAfter(now)) {

            throw new IllegalArgumentException(
                    "Statement start date cannot be in the future."
            );

        }

        if (endDate.isAfter(tomorrow)) {

            throw new IllegalArgumentException(
                    "Statement end date cannot exceed today."
            );

        }

        if (endDate.isAfter(
                startDate.plusDays(366)
        )) {

            throw new IllegalArgumentException(
                    "Statement period cannot exceed 366 days."
            );

        }

    }

    /* ==========================================
       7. SECURE PDF HTTP RESPONSE
    ========================================== */

    private ResponseEntity<byte[]> buildPdfResponse(
            StatementPdf pdf
    ) {

        if (pdf == null) {

            throw new IllegalStateException(
                    "PDF statement is unavailable."
            );

        }

        byte[] content = pdf.content();

        if (content.length == 0) {

            throw new IllegalStateException(
                    "Generated PDF is empty."
            );

        }

        if (!"application/pdf".equals(
                pdf.contentType()
        )) {

            throw new IllegalStateException(
                    "Invalid statement content type."
            );

        }

        if (pdf.fileName() == null ||
                !pdf.fileName().matches(
                        "^NEXA-BANK-Statement-\\d{4}-\\d{8}-\\d{8}\\.pdf$"
                )) {

            throw new IllegalStateException(
                    "Invalid statement file name."
            );

        }

        if (pdf.statementReference() == null ||
                !pdf.statementReference().matches(
                        "^NEXA-STMT-[A-F0-9]{32}$"
                )) {

            throw new IllegalStateException(
                    "Invalid statement reference."
            );

        }

        HttpHeaders headers = new HttpHeaders();

        headers.setContentType(
                MediaType.APPLICATION_PDF
        );

        headers.setContentLength(
                content.length
        );

        headers.setContentDisposition(

                ContentDisposition.attachment()

                        .filename(pdf.fileName())

                        .build()

        );

        headers.setCacheControl(
                "no-store, no-cache, must-revalidate, private"
        );

        headers.set("Pragma", "no-cache");

        headers.set("Expires", "0");

        headers.set(
                "X-Content-Type-Options",
                "nosniff"
        );

        headers.set(
                "X-Statement-Reference",
                pdf.statementReference()
        );

        headers.set(
                "X-Password-Protected",
                String.valueOf(
                        pdf.passwordProtected()
                )
        );

        return new ResponseEntity<>(

                content,

                headers,

                HttpStatus.OK

        );

    }

    /* ==========================================
       8. INVALID REQUEST HANDLING
    ========================================== */

    @ExceptionHandler({

            MethodArgumentNotValidException.class,

            MissingServletRequestParameterException.class,

            MethodArgumentTypeMismatchException.class,

            HttpMessageNotReadableException.class

    })
    public ResponseEntity<StatementErrorResponse>
    handleInvalidRequest(Exception exception) {

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "INVALID_REQUEST",

                "Please provide valid account, date and password information."

        );

    }

    /* ==========================================
       9. BUSINESS VALIDATION ERRORS
    ========================================== */

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<StatementErrorResponse>
    handleIllegalArgument(
            IllegalArgumentException exception
    ) {

        String message = exception.getMessage();

        if ("Bank account not found.".equals(message) ||
                "Account not found.".equals(message)) {

            return errorResponse(

                    HttpStatus.NOT_FOUND,

                    "ACCOUNT_NOT_FOUND",

                    "The requested bank account is unavailable."

            );

        }

        return errorResponse(

                HttpStatus.BAD_REQUEST,

                "INVALID_STATEMENT_REQUEST",

                "Invalid statement request. Check the account, date range and password."

        );

    }

    /* ==========================================
       10. ACCESS DENIED
    ========================================== */

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<StatementErrorResponse>
    handleAccessDenied(
            AccessDeniedException exception
    ) {

        return errorResponse(

                HttpStatus.FORBIDDEN,

                "ACCESS_DENIED",

                "You are not authorized to access this statement."

        );

    }

    /* ==========================================
       11. DATABASE ERROR
    ========================================== */

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<StatementErrorResponse>
    handleDatabaseError(
            DataAccessException exception
    ) {

        String errorReference =
                UUID.randomUUID().toString();

        LOGGER.error(

                "Statement database error. Reference: {}, Type: {}",

                errorReference,

                exception.getClass().getSimpleName()

        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                "DATABASE_UNAVAILABLE",

                "Statement service is temporarily unavailable. Reference: "
                        + errorReference

        );

    }

    /* ==========================================
       12. STATEMENT GENERATION ERROR
    ========================================== */

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<StatementErrorResponse>
    handleStatementError(
            IllegalStateException exception
    ) {

        String errorReference =
                UUID.randomUUID().toString();

        LOGGER.error(

                "Statement generation failed. Reference: {}, Type: {}",

                errorReference,

                exception.getClass().getSimpleName()

        );

        return errorResponse(

                HttpStatus.SERVICE_UNAVAILABLE,

                "STATEMENT_UNAVAILABLE",

                "Unable to generate the statement. Reference: "
                        + errorReference

        );

    }

    /* ==========================================
       13. UNEXPECTED SERVER ERROR
    ========================================== */

    @ExceptionHandler(Exception.class)
    public ResponseEntity<StatementErrorResponse>
    handleUnexpectedError(Exception exception) {

        String errorReference =
                UUID.randomUUID().toString();

        LOGGER.error(

                "Unexpected statement error. Reference: {}, Type: {}",

                errorReference,

                exception.getClass().getSimpleName()

        );

        return errorResponse(

                HttpStatus.INTERNAL_SERVER_ERROR,

                "INTERNAL_ERROR",

                "An unexpected error occurred. Reference: "
                        + errorReference

        );

    }

    /* ==========================================
       14. COMMON ERROR RESPONSE
    ========================================== */

    private ResponseEntity<StatementErrorResponse>
    errorResponse(

            HttpStatus status,

            String errorCode,

            String message

    ) {

        StatementErrorResponse response =
                new StatementErrorResponse(

                        false,

                        errorCode,

                        message

                );

        return ResponseEntity.status(status)

                .contentType(MediaType.APPLICATION_JSON)

                .cacheControl(CacheControl.noStore())

                .header("Pragma", "no-cache")

                .header("X-Content-Type-Options", "nosniff")

                .body(response);

    }

    /* ==========================================
       15. PROTECTED STATEMENT REQUEST DTO
    ========================================== */

    public record ProtectedStatementRequest(

            @NotNull
            @Positive
            Long accountId,

            @NotNull
            LocalDateTime startDate,

            @NotNull
            LocalDateTime endDate,

            @NotBlank
            @Size(min = 12, max = 64)
            String password

    ) {

        @Override
        public String toString() {

            return "ProtectedStatementRequest[" +

                    "accountId=" + accountId +

                    ", startDate=" + startDate +

                    ", endDate=" + endDate +

                    ", password=[REDACTED]]";

        }

    }

    /* ==========================================
       16. STATEMENT PREVIEW RESPONSE DTO
    ========================================== */

    public record StatementPreviewResponse(

            boolean success,

            String message,

            StatementData statement

    ) {}

    /* ==========================================
       17. ERROR RESPONSE DTO
    ========================================== */

    public record StatementErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {}

}

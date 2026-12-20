package com.nexabank.controller;

import com.nexabank.service.TransferReceiptService;
import com.nexabank.service.TransferReceiptService.TransferReceiptPdf;
import com.nexabank.service.TransferReceiptService.ReceiptNotFoundException;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.AccessDeniedException;

import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;

import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ExceptionHandler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;

/* ==========================================
   NEXA BANK - TRANSFER RECEIPT CONTROLLER
   PHASE 26.12 - SECURE PDF DOWNLOAD
========================================== */

@RestController
@RequestMapping("/api/transfers")
public class TransferReceiptController {

    // ==========================================
    // 1. LOGGER
    // ==========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                    TransferReceiptController.class
            );

    // ==========================================
    // 2. DEPENDENCY
    // ==========================================

    private final TransferReceiptService
            transferReceiptService;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public TransferReceiptController(
            TransferReceiptService transferReceiptService
    ) {

        this.transferReceiptService =
                transferReceiptService;
    }

    // ==========================================
    // 4. SECURE PDF DOWNLOAD API
    // ==========================================

    @GetMapping(
            value = "/receipt/{reference}/download",
            produces = MediaType.APPLICATION_PDF_VALUE
    )
    public ResponseEntity<byte[]> downloadReceipt(

            @PathVariable("reference")
            String reference

    ) {

        TransferReceiptPdf receipt =
                transferReceiptService
                        .generateReceipt(reference);

        byte[] content =
                receipt.content();

        HttpHeaders headers =
                new HttpHeaders();

        headers.setContentType(
                MediaType.APPLICATION_PDF
        );

        headers.setContentDisposition(
                ContentDisposition
                        .attachment()
                        .filename(
                                receipt.fileName(),
                                StandardCharsets.UTF_8
                        )
                        .build()
        );

        headers.setContentLength(
                content.length
        );

        headers.setCacheControl(
                CacheControl.noStore()
        );

        headers.setPragma("no-cache");

        headers.setExpires(0);

        headers.set(
                "X-Content-Type-Options",
                "nosniff"
        );

        headers.set(
                "Referrer-Policy",
                "no-referrer"
        );

        return new ResponseEntity<>(

                content,

                headers,

                HttpStatus.OK
        );
    }

    // ==========================================
    // 5. INVALID TRANSFER REFERENCE
    // ==========================================

    @ExceptionHandler(
            IllegalArgumentException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidReference(
                    IllegalArgumentException exception
            ) {

        return buildError(

                HttpStatus.BAD_REQUEST,

                "INVALID_TRANSFER_REFERENCE",

                "Invalid transfer reference."
        );
    }

    // ==========================================
    // 6. RECEIPT NOT FOUND
    // ==========================================

    @ExceptionHandler(
            ReceiptNotFoundException.class
    )
    public ResponseEntity<ErrorResponse>
            handleReceiptNotFound(
                    ReceiptNotFoundException exception
            ) {

        return buildError(

                HttpStatus.NOT_FOUND,

                "RECEIPT_NOT_FOUND",

                "Transfer receipt not found."
        );
    }

    // ==========================================
    // 7. UNAUTHORIZED CUSTOMER ACCESS
    // ==========================================

    @ExceptionHandler({

            AccessDeniedException.class,

            SecurityException.class

    })
    public ResponseEntity<ErrorResponse>
            handleAccessDenied(
                    RuntimeException exception
            ) {

        return buildError(

                HttpStatus.FORBIDDEN,

                "ACCESS_DENIED",

                "You are not authorized to access this receipt."
        );
    }

    // ==========================================
    // 8. DATABASE OR TRANSACTION ERROR
    // ==========================================

    @ExceptionHandler({

            DataAccessException.class,

            TransactionException.class

    })
    public ResponseEntity<ErrorResponse>
            handleDatabaseError(
                    RuntimeException exception
            ) {

        logger.warn(

                "Transfer receipt database operation failed: {}",

                exception.getClass()
                        .getSimpleName()
        );

        return buildError(

                HttpStatus.SERVICE_UNAVAILABLE,

                "RECEIPT_SERVICE_UNAVAILABLE",

                "Receipt service is temporarily unavailable."
        );
    }

    // ==========================================
    // 9. PDF GENERATION ERROR
    // ==========================================

    @ExceptionHandler(
            IllegalStateException.class
    )
    public ResponseEntity<ErrorResponse>
            handleReceiptGenerationError(
                    IllegalStateException exception
            ) {

        logger.warn(

                "Transfer receipt generation failed: {}",

                exception.getClass()
                        .getSimpleName()
        );

        return buildError(

                HttpStatus.INTERNAL_SERVER_ERROR,

                "RECEIPT_GENERATION_FAILED",

                "Unable to generate transfer receipt."
        );
    }

    // ==========================================
    // 10. UNEXPECTED ERROR
    // ==========================================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse>
            handleUnexpectedError(
                    Exception exception
            ) {

        logger.error(

                "Unexpected transfer receipt error: {}",

                exception.getClass()
                        .getSimpleName()
        );

        return buildError(

                HttpStatus.INTERNAL_SERVER_ERROR,

                "INTERNAL_SERVER_ERROR",

                "Unable to download transfer receipt."
        );
    }

    // ==========================================
    // 11. STANDARD ERROR RESPONSE
    // ==========================================

    private ResponseEntity<ErrorResponse>
            buildError(

                    HttpStatus status,

                    String errorCode,

                    String message

            ) {

        return ResponseEntity

                .status(status)

                .contentType(
                        MediaType.APPLICATION_JSON
                )

                .cacheControl(
                        CacheControl.noStore()
                )

                .header(
                        "X-Content-Type-Options",
                        "nosniff"
                )

                .body(
                        new ErrorResponse(

                                false,

                                errorCode,

                                message
                        )
                );
    }

    // ==========================================
    // 12. IMMUTABLE ERROR RESPONSE
    // ==========================================

    public record ErrorResponse(

            boolean success,

            String errorCode,

            String message

    ) {
    }
}

/* ==========================================
   END OF TRANSFER RECEIPT CONTROLLER
========================================== */

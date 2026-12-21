package com.nexabank.controller;

import com.nexabank.service.UserProfileService;
import com.nexabank.service.UserProfileService.ProfileResponse;
import com.nexabank.service.UserProfileService.ProfileUpdateRequest;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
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
// NEXA BANK - USER PROFILE CONTROLLER
// ============================================

@RestController
@RequestMapping(
    value = "/api/profile",
    produces = MediaType.APPLICATION_JSON_VALUE
)
public class UserProfileController {

    // ========================================
    // 1. LOGGER
    // ========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                UserProfileController.class
            );

    // ========================================
    // 2. DEPENDENCY
    // ========================================

    private final UserProfileService profileService;

    // ========================================
    // 3. CONSTRUCTOR
    // ========================================

    public UserProfileController(
            UserProfileService profileService
    ) {

        this.profileService = profileService;
    }

    // ========================================
    // 4. GET MY PROFILE
    // ========================================

    @GetMapping("/me")
    public ResponseEntity<ProfileResponse>
            getMyProfile() {

        ProfileResponse response =
                profileService.getMyProfile();

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 5. UPDATE MY PROFILE
    // ========================================

    @PutMapping(
        value = "/update",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ProfileResponse>
            updateMyProfile(

        @Valid
        @RequestBody
        ProfileUpdateRequest request

    ) {

        ProfileResponse response =
                profileService.updateMyProfile(
                    request
                );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 6. SECURE HTTP RESPONSE
    // ========================================

    private <T> ResponseEntity<T> secureResponse(
            HttpStatus status,
            T body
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
                )

                .body(body);
    }

    // ========================================
    // 7. INVALID PROFILE INFORMATION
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
                "INVALID_PROFILE_DATA",
                "Please enter valid profile information."
            )
        );
    }

    // ========================================
    // 8. INVALID JSON REQUEST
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
                "Invalid profile request format."
            )
        );
    }

    // ========================================
    // 9. INVALID ARGUMENT
    // ========================================

    @ExceptionHandler(
        IllegalArgumentException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidArgument(
                IllegalArgumentException exception
            ) {

        return secureResponse(

            HttpStatus.BAD_REQUEST,

            new ErrorResponse(
                false,
                "INVALID_PROFILE_INFORMATION",
                "Please check your profile information."
            )
        );
    }

    // ========================================
    // 10. ACCESS DENIED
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
                "You are not authorized to access this profile."
            )
        );
    }

    // ========================================
    // 11. DATABASE ERROR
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
            "Profile database operation failed: {}",
            exception.getClass().getSimpleName()
        );

        return secureResponse(

            HttpStatus.SERVICE_UNAVAILABLE,

            new ErrorResponse(
                false,
                "PROFILE_SERVICE_UNAVAILABLE",
                "Profile service is temporarily unavailable. Please try again."
            )
        );
    }

    // ========================================
    // 12. INVALID PROFILE STATE
    // ========================================

    @ExceptionHandler(
        IllegalStateException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidState(
                IllegalStateException exception
            ) {

        logger.warn(
            "Invalid profile state detected."
        );

        return secureResponse(

            HttpStatus.INTERNAL_SERVER_ERROR,

            new ErrorResponse(
                false,
                "PROFILE_STATE_ERROR",
                "Unable to process profile information."
            )
        );
    }

    // ========================================
    // 13. ERROR RESPONSE DTO
    // ========================================

    public record ErrorResponse(

        boolean success,

        String errorCode,

        String message

    ) {
    }

}

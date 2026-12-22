package com.nexabank.controller;

import com.nexabank.service.SecureProfilePhotoService;
import com.nexabank.service.SecureProfilePhotoService.ProfilePhotoNotFoundException;
import com.nexabank.service.UserProfileService.ProfileResponse;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.TransactionException;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

// ============================================
// NEXA BANK - SECURE PROFILE PHOTO CONTROLLER
// ============================================

@RestController
@RequestMapping("/api/profile/photo")
public class ProfilePhotoController {

    // ========================================
    // 1. DEPENDENCY
    // ========================================

    private final SecureProfilePhotoService
            profilePhotoService;

    // ========================================
    // 2. CONSTRUCTOR
    // ========================================

    public ProfilePhotoController(
            SecureProfilePhotoService profilePhotoService
    ) {

        this.profilePhotoService =
                profilePhotoService;
    }

    // ========================================
    // 3. UPLOAD OR REPLACE PROFILE PHOTO
    // ========================================

    @PostMapping(
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ProfileResponse> uploadPhoto(

            @RequestParam("file")
            MultipartFile file,

            @RequestParam("profileVersion")
            Long profileVersion

    ) {

        validateProfileVersion(profileVersion);

        ProfileResponse response =
                profilePhotoService.uploadPhoto(
                    file,
                    profileVersion
                );

        return secureJsonResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 4. VIEW MY PROFILE PHOTO
    // ========================================

    @GetMapping
    public ResponseEntity<byte[]> getMyPhoto() {

        byte[] photoBytes =
                profilePhotoService.getMyPhoto();

        HttpHeaders headers =
                secureHeaders();

        headers.setContentType(
            MediaType.IMAGE_PNG
        );

        headers.setContentLength(
            photoBytes.length
        );

        headers.set(
            HttpHeaders.CONTENT_DISPOSITION,
            "inline; filename=\"profile-photo.png\""
        );

        return new ResponseEntity<>(
            photoBytes,
            headers,
            HttpStatus.OK
        );
    }

    // ========================================
    // 5. REMOVE PROFILE PHOTO
    // ========================================

    @DeleteMapping(
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ProfileResponse> removePhoto(

            @RequestParam("profileVersion")
            Long profileVersion

    ) {

        validateProfileVersion(profileVersion);

        ProfileResponse response =
                profilePhotoService.removePhoto(
                    profileVersion
                );

        return secureJsonResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 6. PROFILE VERSION VALIDATION
    // ========================================

    private void validateProfileVersion(
            Long profileVersion
    ) {

        if (profileVersion == null ||
            profileVersion < -1) {

            throw new IllegalArgumentException(
                "A valid profile version is required."
            );
        }
    }

    // ========================================
    // 7. SECURE HTTP HEADERS
    // ========================================

    private HttpHeaders secureHeaders() {

        HttpHeaders headers =
                new HttpHeaders();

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

        headers.set(
            "Cross-Origin-Resource-Policy",
            "same-origin"
        );

        return headers;
    }

    // ========================================
    // 8. SECURE JSON RESPONSE
    // ========================================

    private <T> ResponseEntity<T> secureJsonResponse(

            HttpStatus status,

            T response

    ) {

        HttpHeaders headers =
                secureHeaders();

        headers.setContentType(
            MediaType.APPLICATION_JSON
        );

        return new ResponseEntity<>(
            response,
            headers,
            status
        );
    }

    // ========================================
    // 9. PHOTO NOT FOUND
    // ========================================

    @ExceptionHandler(
        ProfilePhotoNotFoundException.class
    )
    public ResponseEntity<ErrorResponse>
            handlePhotoNotFound() {

        return errorResponse(

            HttpStatus.NOT_FOUND,

            "PROFILE_PHOTO_NOT_FOUND",

            "Profile photo is not available."
        );
    }

    // ========================================
    // 10. INVALID PHOTO OR PROFILE VERSION
    // ========================================

    @ExceptionHandler(
        IllegalArgumentException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidPhoto() {

        return errorResponse(

            HttpStatus.BAD_REQUEST,

            "INVALID_PROFILE_PHOTO",

            "Invalid photo or profile version. Check the image and refresh your profile."
        );
    }

    // ========================================
    // 11. FILE SIZE EXCEEDED
    // ========================================

    @ExceptionHandler(
        MaxUploadSizeExceededException.class
    )
    public ResponseEntity<ErrorResponse>
            handleMaximumUploadSize() {

        return errorResponse(

            HttpStatus.PAYLOAD_TOO_LARGE,

            "PROFILE_PHOTO_TOO_LARGE",

            "Profile photo must not exceed 2 MB."
        );
    }

    // ========================================
    // 12. MISSING OR INVALID REQUEST DATA
    // ========================================

    @ExceptionHandler({

        MissingServletRequestPartException.class,

        MissingServletRequestParameterException.class,

        MethodArgumentTypeMismatchException.class

    })
    public ResponseEntity<ErrorResponse>
            handleInvalidRequest() {

        return errorResponse(

            HttpStatus.BAD_REQUEST,

            "INVALID_PROFILE_PHOTO_REQUEST",

            "Required profile photo information is missing or invalid."
        );
    }

    // ========================================
    // 13. ACCESS DENIED
    // ========================================

    @ExceptionHandler({

        AccessDeniedException.class,

        SecurityException.class

    })
    public ResponseEntity<ErrorResponse>
            handleAccessDenied() {

        return errorResponse(

            HttpStatus.FORBIDDEN,

            "ACCESS_DENIED",

            "Authentication expired or access denied. Please login again."
        );
    }

    // ========================================
    // 14. CONCURRENT PROFILE UPDATE
    // ========================================

    @ExceptionHandler(
        OptimisticLockingFailureException.class
    )
    public ResponseEntity<ErrorResponse>
            handleProfileConflict() {

        return errorResponse(

            HttpStatus.CONFLICT,

            "PROFILE_VERSION_CONFLICT",

            "Your profile has changed. Refresh your profile and try again."
        );
    }

    // ========================================
    // 15. DATABASE TRANSACTION FAILURE
    // ========================================

    @ExceptionHandler({

        DataAccessException.class,

        TransactionException.class

    })
    public ResponseEntity<ErrorResponse>
            handleDatabaseFailure() {

        return errorResponse(

            HttpStatus.SERVICE_UNAVAILABLE,

            "PROFILE_PHOTO_SERVICE_UNAVAILABLE",

            "Profile photo service is temporarily unavailable. Refresh your profile before retrying."
        );
    }

    // ========================================
    // 16. INTERNAL STORAGE FAILURE
    // ========================================

    @ExceptionHandler(
        IllegalStateException.class
    )
    public ResponseEntity<ErrorResponse>
            handleStorageFailure() {

        return errorResponse(

            HttpStatus.INTERNAL_SERVER_ERROR,

            "PROFILE_PHOTO_STORAGE_ERROR",

            "Unable to process your profile photo. Please try again later."
        );
    }

    // ========================================
    // 17. STANDARD ERROR RESPONSE
    // ========================================

    private ResponseEntity<ErrorResponse> errorResponse(

            HttpStatus status,

            String errorCode,

            String message

    ) {

        return secureJsonResponse(

            status,

            new ErrorResponse(
                false,
                errorCode,
                message
            )
        );
    }

    // ========================================
    // 18. ERROR RESPONSE DTO
    // ========================================

    public record ErrorResponse(

        boolean success,

        String errorCode,

        String message

    ) {
    }
}

// ============================================
// END OF SECURE PROFILE PHOTO CONTROLLER
// ============================================

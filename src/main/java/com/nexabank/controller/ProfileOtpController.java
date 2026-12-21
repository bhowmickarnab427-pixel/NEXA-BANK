package com.nexabank.controller;

import com.nexabank.service.SecureProfileUpdateService;
import com.nexabank.service.ProfileOtpService.OtpResponse;
import com.nexabank.service.ProfileOtpService.ProfileOtpException;
import com.nexabank.service.UserProfileService.ProfileResponse;
import com.nexabank.service.UserProfileService.ProfileUpdateRequest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;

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
// NEXA BANK - PROFILE OTP CONTROLLER
// EDUCATIONAL BANKING SIMULATION
// ============================================

@RestController
@RequestMapping(
    value = "/api/profile/otp",
    produces = MediaType.APPLICATION_JSON_VALUE
)
public class ProfileOtpController {

    // ========================================
    // 1. LOGGER
    // ========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                ProfileOtpController.class
            );

    // ========================================
    // 2. VALIDATION CONSTANTS
    // ========================================

    private static final String CHALLENGE_PATTERN =
            "^[0-9a-fA-F]{8}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{12}$";

    private static final String OTP_PATTERN =
            "^[0-9]{6}$";

    // ========================================
    // 3. DEPENDENCY
    // ========================================

    private final SecureProfileUpdateService
            secureProfileUpdateService;

    // ========================================
    // 4. CONSTRUCTOR
    // ========================================

    public ProfileOtpController(
            SecureProfileUpdateService
                    secureProfileUpdateService
    ) {

        this.secureProfileUpdateService =
                secureProfileUpdateService;
    }

    // ========================================
    // 5. REQUEST PROFILE UPDATE OTP
    // ========================================

    @PostMapping(
        value = "/request-profile",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpResponse>
            requestProfileUpdateOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        ProfileUpdateRequest request

    ) {

        OtpResponse response =
                secureProfileUpdateService
                    .requestProfileUpdateOtp(
                        servletRequest,
                        request
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 6. REQUEST FULL NAME UPDATE OTP
    // ========================================

    @PostMapping(
        value = "/request-name",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpResponse>
            requestFullNameUpdateOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        FullNameUpdateRequest request

    ) {

        OtpResponse response =
                secureProfileUpdateService
                    .requestFullNameUpdateOtp(
                        servletRequest,
                        request.fullName()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 7. REQUEST MOBILE UPDATE OTP
    // ========================================

    @PostMapping(
        value = "/request-mobile",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpResponse>
            requestMobileUpdateOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        MobileUpdateRequest request

    ) {

        OtpResponse response =
                secureProfileUpdateService
                    .requestMobileUpdateOtp(
                        servletRequest,
                        request.mobile()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 8. RESEND PROFILE OTP
    // ========================================

    @PostMapping(
        value = "/resend",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OtpResponse>
            resendOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        ChallengeRequest request

    ) {

        OtpResponse response =
                secureProfileUpdateService
                    .resendOtp(
                        servletRequest,
                        request.challengeId()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 9. VERIFY OTP AND UPDATE PROFILE
    // ========================================

    @PostMapping(
        value = "/verify",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ProfileResponse>
            verifyOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        VerifyOtpRequest request

    ) {

        ProfileResponse response =
                secureProfileUpdateService
                    .verifyAndUpdate(
                        servletRequest,
                        request.challengeId(),
                        request.otp()
                    );

        return secureResponse(
            HttpStatus.OK,
            response
        );
    }

    // ========================================
    // 10. CANCEL PROFILE OTP
    // ========================================

    @PostMapping(
        value = "/cancel",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ActionResponse>
            cancelOtp(

        HttpServletRequest servletRequest,

        @Valid
        @RequestBody
        ChallengeRequest request

    ) {

        secureProfileUpdateService.cancelOtp(
            servletRequest,
            request.challengeId()
        );

        return secureResponse(

            HttpStatus.OK,

            new ActionResponse(
                true,
                "Profile verification cancelled."
            )
        );
    }

    // ========================================
    // 11. SECURE RESPONSE BUILDER
    // ========================================

    private ResponseEntity.BodyBuilder
            secureHeaders(HttpStatus status) {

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
                );
    }

    private <T> ResponseEntity<T> secureResponse(
            HttpStatus status,
            T body
    ) {

        return secureHeaders(status)
                .body(body);
    }

    // ========================================
    // 12. OTP EXCEPTION HANDLING
    // ========================================

    @ExceptionHandler(ProfileOtpException.class)
    public ResponseEntity<ErrorResponse>
            handleOtpException(
                ProfileOtpException exception
            ) {

        String code = exception.getErrorCode();

        if (code == null) {

            code = "OTP_SERVICE_ERROR";
        }

        HttpStatus status;

        String message;

        long retryAfter = 0;

        switch (code) {

            case "INVALID_OTP" -> {

                status = HttpStatus.BAD_REQUEST;

                message =
                    "Incorrect verification OTP.";
            }

            case "INVALID_CHALLENGE" -> {

                status = HttpStatus.BAD_REQUEST;

                message =
                    "Verification request is unavailable. "
                    + "Please request a new OTP.";
            }

            case "OTP_EXPIRED" -> {

                status = HttpStatus.GONE;

                message =
                    "Verification OTP has expired. "
                    + "Please request a new OTP.";
            }

            case "OTP_DELIVERY_PENDING" -> {

                status = HttpStatus.CONFLICT;

                message =
                    "Please wait for OTP delivery.";
            }

            case "OTP_COOLDOWN" -> {

                status = HttpStatus.TOO_MANY_REQUESTS;

                message =
                    "Please wait before requesting another OTP.";

                retryAfter = 60;
            }

            case "OTP_SEND_LIMIT" -> {

                status = HttpStatus.TOO_MANY_REQUESTS;

                message =
                    "OTP request limit reached. "
                    + "Please try again later.";

                retryAfter = 900;
            }

            case "OTP_ATTEMPTS_EXCEEDED" -> {

                status = HttpStatus.TOO_MANY_REQUESTS;

                message =
                    "Too many incorrect OTP attempts. "
                    + "Please try again later.";

                retryAfter = 900;
            }

            case "OTP_DELIVERY_FAILED" -> {

                status = HttpStatus.SERVICE_UNAVAILABLE;

                message =
                    "Unable to send verification OTP.";
            }

            case "OTP_SERVICE_BUSY" -> {

                status = HttpStatus.SERVICE_UNAVAILABLE;

                message =
                    "Verification service is temporarily busy.";
            }

            default -> {

                status = HttpStatus.INTERNAL_SERVER_ERROR;

                code = "OTP_SERVICE_ERROR";

                message =
                    "Unable to process profile verification.";

                logger.warn(
                    "Unhandled profile OTP error."
                );
            }
        }

        ResponseEntity.BodyBuilder builder =
                secureHeaders(status);

        if (retryAfter > 0) {

            builder.header(
                "Retry-After",
                Long.toString(retryAfter)
            );
        }

        return builder.body(

            new ErrorResponse(
                false,
                code,
                message
            )
        );
    }

    // ========================================
    // 13. REQUEST VALIDATION ERROR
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
                "INVALID_PROFILE_OTP_DATA",
                "Please enter valid verification information."
            )
        );
    }

    // ========================================
    // 14. INVALID JSON REQUEST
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
                "Invalid verification request format."
            )
        );
    }

    // ========================================
    // 15. INVALID PROFILE INFORMATION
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
                "Unable to process the requested profile change. "
                + "Refresh your profile and try again."
            )
        );
    }

    // ========================================
    // 16. ACCESS DENIED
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
                "You are not authorized to perform "
                + "this profile operation."
            )
        );
    }

    // ========================================
    // 17. OPTIMISTIC LOCKING CONFLICT
    // ========================================

    @ExceptionHandler(
        OptimisticLockingFailureException.class
    )
    public ResponseEntity<ErrorResponse>
            handleProfileConflict(
                OptimisticLockingFailureException exception
            ) {

        return secureResponse(

            HttpStatus.CONFLICT,

            new ErrorResponse(
                false,
                "PROFILE_VERSION_CONFLICT",
                "Your profile has changed. "
                + "Refresh your profile and request a new OTP."
            )
        );
    }

    // ========================================
    // 18. DATABASE EXCEPTION HANDLING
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
            "Profile OTP database operation failed: {}",
            exception.getClass().getSimpleName()
        );

        return secureResponse(

            HttpStatus.SERVICE_UNAVAILABLE,

            new ErrorResponse(
                false,
                "PROFILE_SERVICE_UNAVAILABLE",
                "Profile service is temporarily unavailable. "
                + "Refresh your profile before trying again."
            )
        );
    }

    // ========================================
    // 19. INVALID SERVICE STATE
    // ========================================

    @ExceptionHandler(
        IllegalStateException.class
    )
    public ResponseEntity<ErrorResponse>
            handleInvalidState(
                IllegalStateException exception
            ) {

        logger.warn(
            "Invalid profile verification state detected."
        );

        return secureResponse(

            HttpStatus.INTERNAL_SERVER_ERROR,

            new ErrorResponse(
                false,
                "PROFILE_STATE_ERROR",
                "Unable to process profile verification."
            )
        );
    }

    // ========================================
    // 20. FULL NAME REQUEST DTO
    // ========================================

    public record FullNameUpdateRequest(

        @NotBlank
        @Size(min = 2, max = 100)
        String fullName

    ) {

        @Override
        public String toString() {

            return "FullNameUpdateRequest{data=REDACTED}";
        }
    }

    // ========================================
    // 21. MOBILE REQUEST DTO
    // ========================================

    public record MobileUpdateRequest(

        @NotBlank
        @Size(max = 13)
        @Pattern(
            regexp = "^(?:\\+91)?[6-9][0-9]{9}$"
        )
        String mobile

    ) {

        @Override
        public String toString() {

            return "MobileUpdateRequest{data=REDACTED}";
        }
    }

    // ========================================
    // 22. CHALLENGE REQUEST DTO
    // ========================================

    public record ChallengeRequest(

        @NotBlank
        @Size(min = 36, max = 36)
        @Pattern(regexp = CHALLENGE_PATTERN)
        String challengeId

    ) {

        @Override
        public String toString() {

            return "ChallengeRequest{data=REDACTED}";
        }
    }

    // ========================================
    // 23. VERIFY OTP REQUEST DTO
    // ========================================

    public record VerifyOtpRequest(

        @NotBlank
        @Size(min = 36, max = 36)
        @Pattern(regexp = CHALLENGE_PATTERN)
        String challengeId,

        @NotBlank
        @Size(min = 6, max = 6)
        @Pattern(regexp = OTP_PATTERN)
        String otp

    ) {

        @Override
        public String toString() {

            return "VerifyOtpRequest{data=REDACTED}";
        }
    }

    // ========================================
    // 24. ACTION RESPONSE DTO
    // ========================================

    public record ActionResponse(

        boolean success,

        String message

    ) {
    }

    // ========================================
    // 25. ERROR RESPONSE DTO
    // ========================================

    public record ErrorResponse(

        boolean success,

        String errorCode,

        String message

    ) {
    }

}

// ============================================
// END OF NEXA BANK PROFILE OTP CONTROLLER
// ============================================

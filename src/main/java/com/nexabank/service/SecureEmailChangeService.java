package com.nexabank.service;

import com.nexabank.model.User;

import com.nexabank.event.EmailChangedEvent;

import com.nexabank.service.EmailChangeOtpService.OtpResponse;
import com.nexabank.service.EmailChangeOtpService.VerifiedEmailChange;
import com.nexabank.service.SessionIdentityService.SessionIdentity;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Instant;

// ============================================
// NEXA BANK - SECURE EMAIL CHANGE SERVICE
// EDUCATIONAL BANKING SIMULATION
// ============================================

@Service
public class SecureEmailChangeService {

    // ========================================
    // 1. DEPENDENCIES
    // ========================================

    private final EmailChangeOtpService otpService;

    private final EmailReservationService reservationService;

    private final SessionIdentityService identityService;

    private final ApplicationEventPublisher eventPublisher;

    // ========================================
    // 2. CONSTRUCTOR
    // ========================================

    public SecureEmailChangeService(

            EmailChangeOtpService otpService,

            EmailReservationService reservationService,

            SessionIdentityService identityService,

            ApplicationEventPublisher eventPublisher

    ) {

        this.otpService = otpService;

        this.reservationService = reservationService;

        this.identityService = identityService;

        this.eventPublisher = eventPublisher;
    }

    // ========================================
    // 3. REQUEST EMAIL CHANGE
    // ========================================

    public OtpResponse requestEmailChange(
            HttpServletRequest request,
            String newEmail
    ) {

        return otpService.requestEmailChange(
            request,
            newEmail
        );
    }

    // ========================================
    // 4. VERIFY CURRENT EMAIL OTP
    // ========================================

    public OtpResponse verifyCurrentEmailOtp(
            HttpServletRequest request,
            String challengeId,
            String otp
    ) {

        return otpService.verifyCurrentEmailOtp(
            request,
            challengeId,
            otp
        );
    }

    // ========================================
    // 5. REQUEST NEW EMAIL OTP
    // ========================================

    public OtpResponse requestNewEmailOtp(
            HttpServletRequest request,
            String challengeId
    ) {

        return otpService.requestNewEmailOtp(
            request,
            challengeId
        );
    }

    // ========================================
    // 6. RESEND EMAIL OTP
    // ========================================

    public OtpResponse resendOtp(
            HttpServletRequest request,
            String challengeId
    ) {

        return otpService.resendOtp(
            request,
            challengeId
        );
    }

    // ========================================
    // 7. VERIFY NEW EMAIL OTP
    // ========================================

    public OtpResponse verifyNewEmailOtp(
            HttpServletRequest request,
            String challengeId,
            String otp
    ) {

        return otpService.verifyNewEmailOtp(
            request,
            challengeId,
            otp
        );
    }

    // ========================================
    // 8. COMPLETE SECURE EMAIL CHANGE
    // ========================================

    @Transactional(
        isolation = Isolation.READ_COMMITTED,
        rollbackFor = Exception.class
    )
    public EmailChangeResponse completeEmailChange(
            HttpServletRequest request,
            String challengeId
    ) {

        // ====================================
        // 8.1 CAPTURE AUTHENTICATED IDENTITY
        // ====================================

        SessionIdentity identity =
                identityService.getCurrentIdentity();

        // ====================================
        // 8.2 LOCK AUTHENTICATED CUSTOMER
        // ====================================

        User customer =
                identityService
                    .requireLockedAuthenticatedUser();

        identityService.requireSameSession(identity);

        // ====================================
        // 8.3 VALIDATE CUSTOMER ROLE
        // ====================================

        if (customer.getRole() != User.Role.USER

                || !customer.canLogin()

                || !customer.isEmailVerified()) {

            throw new AccessDeniedException(
                "Customer account is unavailable."
            );
        }

        // ====================================
        // 8.4 CONSUME DUAL OTP AUTHORIZATION
        // ====================================

        VerifiedEmailChange verified =
                otpService.consumeVerifiedChange(
                    request,
                    challengeId
                );

        // ====================================
        // 8.5 VALIDATE VERIFIED IDENTITY
        // ====================================

        if (!identity.equals(verified.identity())

                || !identity.customerId().equals(
                    customer.getId()
                )

                || !identity.email().equals(
                    User.normalizeEmail(
                        customer.getEmail()
                    )
                )

                || !customer.matchesSessionVersion(
                    identity.sessionVersion()
                )) {

            throw new AccessDeniedException(
                "Email change authorization is invalid."
            );
        }

        // ====================================
        // 8.6 VALIDATE NEW EMAIL
        // ====================================

        String newEmail =
                User.normalizeEmail(
                    verified.newEmail()
                );

        reservationService.validateNewEmailCandidate(
            identity.email(),
            newEmail
        );

        // ====================================
        // 8.7 FINAL SESSION VALIDATION
        // ====================================

        identityService.requireSameSession(identity);

        // ====================================
        // 8.8 ATOMIC EMAIL REPLACEMENT
        // ====================================

        User updatedCustomer =
                reservationService.replaceVerifiedEmail(

                    identity.customerId(),

                    identity.email(),

                    newEmail,

                    identity.sessionVersion()
                );

        // ====================================
        // 8.9 VERIFY DATABASE UPDATE
        // ====================================

        long expectedVersion =
                Math.incrementExact(
                    identity.sessionVersion()
                );

        if (!identity.customerId().equals(
                    updatedCustomer.getId()
                )

                || !newEmail.equals(
                    updatedCustomer.getEmail()
                )

                || !updatedCustomer.isEmailVerified()

                || !updatedCustomer.canLogin()

                || !updatedCustomer.matchesSessionVersion(
                    expectedVersion
                )) {

            throw new IllegalStateException(
                "Email change verification failed."
            );
        }

        // ====================================
        // 8.10 CREATE IMMUTABLE SECURITY EVENT
        // ====================================

        EmailChangedEvent event =
                new EmailChangedEvent(

                    updatedCustomer.getId(),

                    updatedCustomer.getFullName(),

                    identity.email(),

                    updatedCustomer.getEmail(),

                    identity.sessionVersion(),

                    expectedVersion,

                    Instant.now()
                );

        // ====================================
        // 8.11 PUBLISH EMAIL CHANGE EVENT
        // ====================================

        // The event is published inside the
        // active database transaction.
        //
        // EmailChangeEventListener processes
        // this event only AFTER_COMMIT.
        //
        // If the transaction rolls back,
        // security notifications are not sent.

        eventPublisher.publishEvent(event);

        // ====================================
        // 8.12 RETURN SECURE RESPONSE
        // ====================================

        // Previous session authorization has
        // been revoked through session version
        // increment.
        //
        // HTTP session invalidation will be
        // handled separately after successful
        // transaction completion.

        return new EmailChangeResponse(

            true,

            "Email changed successfully. Please login again.",

            updatedCustomer.getMaskedEmail(),

            updatedCustomer.isEmailVerified(),

            true
        );
    }

    // ========================================
    // 9. CANCEL EMAIL CHANGE
    // ========================================

    public void cancelEmailChange(
            HttpServletRequest request,
            String challengeId
    ) {

        otpService.cancelEmailChange(
            request,
            challengeId
        );
    }

    // ========================================
    // 10. EMAIL CHANGE RESPONSE DTO
    // ========================================

    public record EmailChangeResponse(

        boolean success,

        String message,

        String maskedEmail,

        boolean emailVerified,

        boolean loginRequired

    ) {

        @Override
        public String toString() {

            return "EmailChangeResponse[REDACTED]";
        }
    }
}

// ============================================
// END OF NEXA BANK SECURE EMAIL CHANGE SERVICE
// ============================================

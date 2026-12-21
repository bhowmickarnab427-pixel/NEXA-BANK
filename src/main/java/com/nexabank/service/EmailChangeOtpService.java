package com.nexabank.service;

import com.nexabank.model.User;

import com.nexabank.service.ProfileOtpEmailService
        .VerificationPurpose;

import com.nexabank.service.SessionIdentityService
        .SessionIdentity;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.SecureRandom;

import java.time.Instant;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// ============================================
// NEXA BANK - DUAL EMAIL OTP SECURITY ENGINE
// EDUCATIONAL BANKING SIMULATION
// ============================================

@Service
public class EmailChangeOtpService {

    // ========================================
    // 1. SECURITY CONFIGURATION
    // ========================================

    private static final long OTP_VALIDITY = 300;

    private static final long CHALLENGE_VALIDITY = 900;

    private static final long RESEND_COOLDOWN = 60;

    private static final long RATE_LIMIT_WINDOW = 900;

    private static final int MAX_SENDS_PER_STAGE = 3;

    private static final int MAX_ATTEMPTS = 5;

    private static final int MAX_TRACKED_USERS = 10000;

    // ========================================
    // 2. DEPENDENCIES
    // ========================================

    private final SessionIdentityService identityService;

    private final EmailReservationService reservationService;

    private final ProfileOtpEmailService emailService;

    // ========================================
    // 3. SECURE CHALLENGE STORAGE
    // ========================================

    private final Object securityLock = new Object();

    private final byte[] secretKey = new byte[32];

    private final Map<Long, Challenge> challenges =
            new HashMap<>();

    private final Map<Long, RateLimit> rateLimits =
            new HashMap<>();

    // ========================================
    // 4. CONSTRUCTOR
    // ========================================

    public EmailChangeOtpService(

            SessionIdentityService identityService,

            EmailReservationService reservationService,

            ProfileOtpEmailService emailService

    ) {

        this.identityService = identityService;

        this.reservationService = reservationService;

        this.emailService = emailService;

        new SecureRandom().nextBytes(secretKey);
    }

    // ========================================
    // 5. EMAIL VERIFICATION STAGES
    // ========================================

    public enum Stage {

        CURRENT_EMAIL_OTP_PENDING,

        CURRENT_EMAIL_VERIFIED,

        NEW_EMAIL_OTP_PENDING,

        BOTH_EMAILS_VERIFIED
    }

    // ========================================
    // 6. START EMAIL CHANGE
    // ========================================

    public OtpResponse requestEmailChange(

            HttpServletRequest request,

            String requestedEmail

    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        String newEmail =
                User.normalizeEmail(requestedEmail);

        reservationService.validateNewEmailCandidate(
            customer.identity().email(),
            newEmail
        );

        identityService.requireSameSession(
            customer.identity()
        );

        Challenge challenge;

        Delivery delivery;

        synchronized (securityLock) {

            long time = now();

            cleanup(time);

            Long customerId =
                    customer.identity().customerId();

            Challenge existing =
                    challenges.get(customerId);

            if (existing != null) {

                if (existing.deliveryPending) {

                    throw error(
                        "OTP_DELIVERY_PENDING",
                        "Please wait for OTP delivery."
                    );
                }

                throw error(
                    "EMAIL_CHANGE_IN_PROGRESS",
                    "Complete or cancel the existing email change."
                );
            }

            RateLimit limit =
                    requireRateLimit(customerId);

            challenge = new Challenge(

                UUID.randomUUID().toString(),

                customer,

                newEmail,

                time + CHALLENGE_VALIDITY
            );

            delivery = prepareDelivery(
                challenge,
                limit,
                false
            );

            challenges.put(
                customerId,
                challenge
            );
        }

        return deliverOtp(delivery);
    }

    // ========================================
    // 7. VERIFY CURRENT EMAIL OTP
    // ========================================

    public OtpResponse verifyCurrentEmailOtp(

            HttpServletRequest request,

            String challengeId,

            String otp

    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        synchronized (securityLock) {

            Challenge challenge =
                    requireChallenge(
                        customer,
                        challengeId
                    );

            requireStage(

                challenge,

                Stage.CURRENT_EMAIL_OTP_PENDING
            );

            verifyOtp(challenge, otp);

            clearOtp(challenge);

            challenge.stage =
                    Stage.CURRENT_EMAIL_VERIFIED;

            return buildResponse(
                challenge,
                "Current email verified successfully."
            );
        }
    }

    // ========================================
    // 8. REQUEST NEW EMAIL OTP
    // ========================================

    public OtpResponse requestNewEmailOtp(

            HttpServletRequest request,

            String challengeId

    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        String newEmail;

        synchronized (securityLock) {

            Challenge challenge =
                    requireChallenge(
                        customer,
                        challengeId
                    );

            requireStage(

                challenge,

                Stage.CURRENT_EMAIL_VERIFIED
            );

            newEmail = challenge.newEmail;
        }

        // Recheck availability outside security lock.

        reservationService.validateNewEmailCandidate(

            customer.identity().email(),

            newEmail
        );

        identityService.requireSameSession(
            customer.identity()
        );

        Delivery delivery;

        synchronized (securityLock) {

            Challenge challenge =
                    requireChallenge(
                        customer,
                        challengeId
                    );

            requireStage(

                challenge,

                Stage.CURRENT_EMAIL_VERIFIED
            );

            RateLimit limit =
                    requireRateLimit(
                        customer.identity().customerId()
                    );

            delivery = prepareDelivery(
                challenge,
                limit,
                true
            );
        }

        return deliverOtp(delivery);
    }

    // ========================================
    // 9. RESEND CURRENT OR NEW EMAIL OTP
    // ========================================

    public OtpResponse resendOtp(

            HttpServletRequest request,

            String challengeId

    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        Delivery delivery;

        synchronized (securityLock) {

            Challenge challenge =
                    requireChallenge(
                        customer,
                        challengeId
                    );

            boolean newEmailStage =
                    challenge.stage ==
                    Stage.NEW_EMAIL_OTP_PENDING;

            if (!newEmailStage

                    && challenge.stage !=
                    Stage.CURRENT_EMAIL_OTP_PENDING) {

                throw error(
                    "INVALID_STAGE",
                    "OTP resend is unavailable."
                );
            }

            RateLimit limit =
                    requireRateLimit(
                        customer.identity().customerId()
                    );

            delivery = prepareDelivery(

                challenge,

                limit,

                newEmailStage
            );
        }

        return deliverOtp(delivery);
    }

    // ========================================
    // 10. VERIFY NEW EMAIL OTP
    // ========================================

    public OtpResponse verifyNewEmailOtp(

            HttpServletRequest request,

            String challengeId,

            String otp

    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        synchronized (securityLock) {

            Challenge challenge =
                    requireChallenge(
                        customer,
                        challengeId
                    );

            requireStage(

                challenge,

                Stage.NEW_EMAIL_OTP_PENDING
            );

            verifyOtp(challenge, otp);

            clearOtp(challenge);

            challenge.stage =
                    Stage.BOTH_EMAILS_VERIFIED;

            return buildResponse(

                challenge,

                "Both email addresses verified successfully."
            );
        }
    }

    // ========================================
    // 11. CONSUME VERIFIED EMAIL CHANGE
    // INTERNAL SERVICE USE ONLY
    // ========================================

    VerifiedEmailChange consumeVerifiedChange(

            HttpServletRequest request,

            String challengeId

    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        synchronized (securityLock) {

            Challenge challenge =
                    requireChallenge(
                        customer,
                        challengeId
                    );

            requireStage(

                challenge,

                Stage.BOTH_EMAILS_VERIFIED
            );

            identityService.requireSameSession(
                challenge.customer.identity()
            );

            // Single-use authorization.
            // Remove before returning verified data.

            challenges.remove(
                customer.identity().customerId()
            );

            clearOtp(challenge);

            return new VerifiedEmailChange(

                challenge.customer.identity(),

                challenge.newEmail
            );
        }
    }

    // ========================================
    // 12. CANCEL EMAIL CHANGE
    // ========================================

    public void cancelEmailChange(

            HttpServletRequest request,

            String challengeId

    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        synchronized (securityLock) {

            Challenge challenge =
                    requireChallenge(
                        customer,
                        challengeId
                    );

            clearOtp(challenge);

            challenges.remove(
                customer.identity().customerId()
            );

            // Rate limit history is retained.
        }
    }

    // ========================================
    // 13. PREPARE OTP DELIVERY
    // CALL ONLY UNDER SECURITY LOCK
    // ========================================

    private Delivery prepareDelivery(

            Challenge challenge,

            RateLimit limit,

            boolean newEmailStage

    ) {

        long time = now();

        if (time >= challenge.expiresAt) {

            throw error(
                "OTP_EXPIRED",
                "Email change request has expired."
            );
        }

        if (challenge.deliveryPending) {

            throw error(
                "OTP_DELIVERY_PENDING",
                "Please wait for OTP delivery."
            );
        }

        trimEvents(limit.failures, time);

        if (limit.failures.size() >= MAX_ATTEMPTS) {

            throw error(
                "OTP_ATTEMPTS_EXCEEDED",
                "Too many incorrect OTP attempts."
            );
        }

        Deque<Long> sends = newEmailStage

                ? limit.newEmailSends

                : limit.currentEmailSends;

        trimEvents(sends, time);

        if (sends.size() >= MAX_SENDS_PER_STAGE) {

            throw error(
                "OTP_SEND_LIMIT",
                "OTP request limit reached."
            );
        }

        // Cooldown survives cancellation and restart
        // of an individual email change challenge.

        if (!sends.isEmpty()

                && time <
                    sends.peekLast() + RESEND_COOLDOWN) {

            throw error(
                "OTP_COOLDOWN",
                "Please wait before requesting another OTP."
            );
        }

        String otp = emailService.generateOtp();

        if (otp == null

                || !otp.matches("[0-9]{6}")) {

            throw new IllegalStateException(
                "OTP generation failed."
            );
        }

        Stage targetStage = newEmailStage

                ? Stage.NEW_EMAIL_OTP_PENDING

                : Stage.CURRENT_EMAIL_OTP_PENDING;

        String generationId =
                UUID.randomUUID().toString();

        long otpExpiresAt = Math.min(

            time + OTP_VALIDITY,

            challenge.expiresAt
        );

        byte[] hash = calculateHash(

            challenge,

            targetStage,

            generationId,

            otpExpiresAt,

            otp
        );

        clearOtp(challenge);

        challenge.stage = targetStage;

        challenge.generationId = generationId;

        challenge.otpHash = hash;

        challenge.otpExpiresAt = otpExpiresAt;

        challenge.resendAvailableAt =
                time + RESEND_COOLDOWN;

        challenge.deliveryPending = true;

        sends.addLast(time);

        String recipient = newEmailStage

                ? challenge.newEmail

                : challenge.customer.identity().email();

        VerificationPurpose purpose = newEmailStage

                ? VerificationPurpose.NEW_EMAIL_VERIFICATION

                : VerificationPurpose.CURRENT_EMAIL_VERIFICATION;

        return new Delivery(

            challenge,

            generationId,

            recipient,

            otp,

            purpose
        );
    }

    // ========================================
    // 14. SEND EMAIL OUTSIDE SECURITY LOCK
    // ========================================

    private OtpResponse deliverOtp(Delivery delivery) {

        Challenge challenge = delivery.challenge();

        Long customerId =
                challenge.customer.identity().customerId();

        try {

            identityService.requireSameSession(
                challenge.customer.identity()
            );

            emailService.sendProfileOtp(

                delivery.recipient(),

                challenge.customer.fullName(),

                delivery.otp(),

                delivery.purpose()
            );

            identityService.requireSameSession(
                challenge.customer.identity()
            );

        } catch (RuntimeException exception) {

            synchronized (securityLock) {

                if (isCurrentDelivery(delivery)) {

                    clearOtp(challenge);

                    challenges.remove(customerId);
                }
            }

            if (exception instanceof AccessDeniedException denied) {

                throw denied;
            }

            throw error(
                "OTP_DELIVERY_FAILED",
                "Unable to send verification OTP."
            );
        }

        synchronized (securityLock) {

            if (!isCurrentDelivery(delivery)) {

                throw error(
                    "INVALID_CHALLENGE",
                    "Email verification request is unavailable."
                );
            }

            if (now() >= challenge.expiresAt

                    || now() >= challenge.otpExpiresAt) {

                clearOtp(challenge);

                challenges.remove(customerId);

                throw error(
                    "OTP_EXPIRED",
                    "Verification OTP has expired."
                );
            }

            challenge.deliveryPending = false;

            return buildResponse(

                challenge,

                "Verification OTP sent successfully."
            );
        }
    }

    private boolean isCurrentDelivery(Delivery delivery) {

        Challenge challenge = delivery.challenge();

        return challenges.get(

                    challenge.customer.identity().customerId()

                ) == challenge

                && delivery.generationId().equals(
                    challenge.generationId
                )

                && challenge.deliveryPending;
    }

    // ========================================
    // 15. VERIFY OTP HASH
    // CALL ONLY UNDER SECURITY LOCK
    // ========================================

    private void verifyOtp(

            Challenge challenge,

            String otp

    ) {

        if (challenge.deliveryPending) {

            throw error(
                "OTP_DELIVERY_PENDING",
                "Please wait for OTP delivery."
            );
        }

        long time = now();

        if (challenge.otpHash == null

                || time >= challenge.otpExpiresAt) {

            throw error(
                "OTP_EXPIRED",
                "Verification OTP has expired. Request a new OTP."
            );
        }

        Long customerId =
                challenge.customer.identity().customerId();

        RateLimit limit =
                requireRateLimit(customerId);

        trimEvents(limit.failures, time);

        if (limit.failures.size() >= MAX_ATTEMPTS) {

            clearOtp(challenge);

            challenges.remove(customerId);

            throw error(
                "OTP_ATTEMPTS_EXCEEDED",
                "Too many incorrect OTP attempts."
            );
        }

        boolean valid = false;

        if (otp != null

                && otp.matches("[0-9]{6}")) {

            byte[] submittedHash = calculateHash(

                challenge,

                challenge.stage,

                challenge.generationId,

                challenge.otpExpiresAt,

                otp
            );

            valid = MessageDigest.isEqual(

                challenge.otpHash,

                submittedHash
            );
        }

        if (!valid) {

            limit.failures.addLast(time);

            if (limit.failures.size() >= MAX_ATTEMPTS) {

                clearOtp(challenge);

                challenges.remove(customerId);

                throw error(
                    "OTP_ATTEMPTS_EXCEEDED",
                    "Too many incorrect OTP attempts."
                );
            }

            throw error(
                "INVALID_OTP",
                "Incorrect verification OTP."
            );
        }
    }

    // ========================================
    // 16. AUTHENTICATED CUSTOMER VALIDATION
    // ========================================

    private CustomerContext getAuthenticatedCustomer(

            HttpServletRequest request

    ) {

        if (request == null) {

            throw new AccessDeniedException(
                "Authentication is required."
            );
        }

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            throw new AccessDeniedException(
                "Authentication is required."
            );
        }

        SessionIdentity identity =
                identityService.getCurrentIdentity();

        User user =
                identityService.requireAuthenticatedUser();

        identityService.requireSameSession(identity);

        if (!identity.sessionId().equals(session.getId())

                || !identity.customerId().equals(user.getId())

                || !identity.email().equals(
                    User.normalizeEmail(user.getEmail())
                )

                || !user.matchesSessionVersion(
                    identity.sessionVersion()
                )

                || !user.canLogin()

                || !user.isEmailVerified()

                || user.getRole() != User.Role.USER) {

            throw new AccessDeniedException(
                "Invalid customer session."
            );
        }

        return new CustomerContext(

            identity,

            user.getFullName(),

            user.getMaskedEmail()
        );
    }

    // ========================================
    // 17. CHALLENGE VALIDATION
    // ========================================

    private Challenge requireChallenge(

            CustomerContext customer,

            String challengeId

    ) {

        identityService.requireSameSession(
            customer.identity()
        );

        Long customerId =
                customer.identity().customerId();

        Challenge challenge =
                challenges.get(customerId);

        if (challenge == null

                || challengeId == null

                || !challenge.id.equals(challengeId)

                || !challenge.customer.identity()
                    .equals(customer.identity())) {

            throw error(
                "INVALID_CHALLENGE",
                "Invalid email verification request."
            );
        }

        if (now() >= challenge.expiresAt) {

            clearOtp(challenge);

            challenges.remove(customerId);

            throw error(
                "OTP_EXPIRED",
                "Email change request has expired."
            );
        }

        return challenge;
    }

    private void requireStage(

            Challenge challenge,

            Stage expectedStage

    ) {

        if (challenge.stage != expectedStage) {

            throw error(
                "INVALID_STAGE",
                "Invalid email verification stage."
            );
        }
    }

    // ========================================
    // 18. HMAC-SHA256 SECURITY
    // ========================================

    private byte[] calculateHash(

            Challenge challenge,

            Stage stage,

            String generationId,

            long otpExpiresAt,

            String otp

    ) {

        try {

            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(

                new SecretKeySpec(
                    secretKey,
                    "HmacSHA256"
                )
            );

            SessionIdentity identity =
                    challenge.customer.identity();

            addHashField(
                mac,
                "NEXA_DUAL_EMAIL_OTP_V1"
            );

            addHashField(mac, challenge.id);

            addHashField(mac, generationId);

            addHashField(
                mac,
                identity.customerId().toString()
            );

            addHashField(mac, identity.email());

            addHashField(mac, challenge.newEmail);

            addHashField(mac, identity.sessionId());

            addHashField(

                mac,

                Long.toString(
                    identity.sessionVersion()
                )
            );

            addHashField(mac, stage.name());

            addHashField(

                mac,

                Long.toString(challenge.expiresAt)
            );

            addHashField(

                mac,

                Long.toString(otpExpiresAt)
            );

            addHashField(mac, otp);

            return mac.doFinal();

        } catch (Exception exception) {

            throw new IllegalStateException(
                "OTP security operation failed."
            );
        }
    }

    private void addHashField(

            Mac mac,

            String value

    ) {

        byte[] data =
                value.getBytes(StandardCharsets.UTF_8);

        mac.update(

            ByteBuffer.allocate(4)

                .putInt(data.length)

                .array()
        );

        mac.update(data);
    }

    // ========================================
    // 19. CLEAR CONSUMED OTP
    // ========================================

    private void clearOtp(Challenge challenge) {

        if (challenge.otpHash != null) {

            java.util.Arrays.fill(
                challenge.otpHash,
                (byte) 0
            );
        }

        challenge.otpHash = null;

        challenge.generationId = null;

        challenge.otpExpiresAt = 0;

        challenge.resendAvailableAt = 0;

        challenge.deliveryPending = false;
    }

    // ========================================
    // 20. RATE LIMIT MANAGEMENT
    // ========================================

    private RateLimit requireRateLimit(Long customerId) {

        if (!rateLimits.containsKey(customerId)

                && rateLimits.size() >= MAX_TRACKED_USERS) {

            throw error(
                "OTP_SERVICE_BUSY",
                "Verification service is temporarily busy."
            );
        }

        return rateLimits.computeIfAbsent(

            customerId,

            key -> new RateLimit()
        );
    }

    private void trimEvents(

            Deque<Long> events,

            long time

    ) {

        while (!events.isEmpty()

                && events.peekFirst()
                    <= time - RATE_LIMIT_WINDOW) {

            events.removeFirst();
        }
    }

    private void cleanup(long time) {

        challenges.entrySet().removeIf(entry -> {

            Challenge challenge = entry.getValue();

            if (challenge.expiresAt <= time) {

                clearOtp(challenge);

                return true;
            }

            return false;
        });

        rateLimits.entrySet().removeIf(entry -> {

            RateLimit limit = entry.getValue();

            trimEvents(limit.currentEmailSends, time);

            trimEvents(limit.newEmailSends, time);

            trimEvents(limit.failures, time);

            return limit.currentEmailSends.isEmpty()

                    && limit.newEmailSends.isEmpty()

                    && limit.failures.isEmpty()

                    && !challenges.containsKey(
                        entry.getKey()
                    );
        });
    }

    private long now() {

        return Instant.now().getEpochSecond();
    }

    // ========================================
    // 21. MASK EMAIL ADDRESS
    // ========================================

    private String maskEmail(String email) {

        int separator = email.indexOf('@');

        if (separator <= 0) {

            return "***";
        }

        return email.substring(0, 1)

                + "***"

                + email.substring(separator);
    }

    // ========================================
    // 22. BUILD SAFE API RESPONSE
    // ========================================

    private OtpResponse buildResponse(

            Challenge challenge,

            String message

    ) {

        long time = now();

        return new OtpResponse(

            true,

            message,

            challenge.id,

            challenge.stage.name(),

            challenge.customer.maskedEmail(),

            maskEmail(challenge.newEmail),

            Math.max(
                0,
                challenge.otpExpiresAt - time
            ),

            Math.max(
                0,
                challenge.resendAvailableAt - time
            ),

            Math.max(
                0,
                challenge.expiresAt - time
            )
        );
    }

    // ========================================
    // 23. INTERNAL CUSTOMER CONTEXT
    // ========================================

    private record CustomerContext(

        SessionIdentity identity,

        String fullName,

        String maskedEmail

    ) {

        @Override
        public String toString() {

            return "CustomerContext[REDACTED]";
        }
    }

    // ========================================
    // 24. INTERNAL CHALLENGE
    // ========================================

    private static final class Challenge {

        private final String id;

        private final CustomerContext customer;

        private final String newEmail;

        private final long expiresAt;

        private Stage stage;

        private String generationId;

        private byte[] otpHash;

        private long otpExpiresAt;

        private long resendAvailableAt;

        private boolean deliveryPending;

        private Challenge(

                String id,

                CustomerContext customer,

                String newEmail,

                long expiresAt

        ) {

            this.id = id;

            this.customer = customer;

            this.newEmail = newEmail;

            this.expiresAt = expiresAt;
        }

        @Override
        public String toString() {

            return "Challenge[REDACTED]";
        }
    }

    // ========================================
    // 25. INTERNAL DELIVERY DATA
    // ========================================

    private record Delivery(

        Challenge challenge,

        String generationId,

        String recipient,

        String otp,

        VerificationPurpose purpose

    ) {

        @Override
        public String toString() {

            return "Delivery[REDACTED]";
        }
    }

    // ========================================
    // 26. RATE LIMIT DATA
    // ========================================

    private static final class RateLimit {

        private final Deque<Long> currentEmailSends =
                new ArrayDeque<>();

        private final Deque<Long> newEmailSends =
                new ArrayDeque<>();

        private final Deque<Long> failures =
                new ArrayDeque<>();
    }

    // ========================================
    // 27. OTP RESPONSE DTO
    // ========================================

    public record OtpResponse(

        boolean success,

        String message,

        String challengeId,

        String stage,

        String maskedCurrentEmail,

        String maskedNewEmail,

        long expiresInSeconds,

        long resendAfterSeconds,

        long challengeExpiresInSeconds

    ) {

        @Override
        public String toString() {

            return "OtpResponse[REDACTED]";
        }
    }

    // ========================================
    // 28. VERIFIED EMAIL CHANGE AUTHORIZATION
    // INTERNAL SERVICE USE ONLY
    // ========================================

    static final class VerifiedEmailChange {

        private final SessionIdentity identity;

        private final String newEmail;

        private VerifiedEmailChange(

                SessionIdentity identity,

                String newEmail

        ) {

            this.identity = identity;

            this.newEmail = newEmail;
        }

        SessionIdentity identity() {

            return identity;
        }

        String newEmail() {

            return newEmail;
        }

        @Override
        public String toString() {

            return "VerifiedEmailChange[REDACTED]";
        }
    }

    // ========================================
    // 29. STANDARD OTP EXCEPTION
    // ========================================

    private EmailChangeOtpException error(

            String code,

            String message

    ) {

        return new EmailChangeOtpException(
            code,
            message
        );
    }

    public static class EmailChangeOtpException
            extends RuntimeException {

        private final String errorCode;

        public EmailChangeOtpException(

                String errorCode,

                String message

        ) {

            super(message);

            this.errorCode = errorCode;
        }

        public String getErrorCode() {

            return errorCode;
        }
    }
}

// ============================================
// END OF NEXA BANK DUAL EMAIL OTP SERVICE
// ============================================

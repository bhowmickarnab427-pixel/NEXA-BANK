package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;
import com.nexabank.service.ProfileOtpEmailService.VerificationPurpose;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

// ============================================
// NEXA BANK - PROFILE OTP SECURITY ENGINE
// ============================================

@Service
public class ProfileOtpService {

    // ========================================
    // 1. SECURITY CONSTANTS
    // ========================================

    private static final long OTP_VALIDITY = 300;

    private static final long RESEND_COOLDOWN = 60;

    private static final long RATE_LIMIT_WINDOW = 900;

    private static final int MAX_SENDS = 3;

    private static final int MAX_ATTEMPTS = 5;

    private static final int MAX_TRACKED_USERS = 10000;

    // ========================================
    // 2. DEPENDENCIES
    // ========================================

    private final UserRepository userRepository;

    private final ProfileOtpEmailService emailService;

    // ========================================
    // 3. SECURE OTP STORAGE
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

    public ProfileOtpService(
            UserRepository userRepository,
            ProfileOtpEmailService emailService
    ) {

        this.userRepository = userRepository;

        this.emailService = emailService;

        new SecureRandom().nextBytes(secretKey);
    }

    // ========================================
    // 5. REQUEST PROFILE OTP
    // ========================================

    public OtpResponse requestOtp(
            HttpServletRequest request,
            VerificationPurpose purpose,
            String updatePayload
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        if (purpose == null) {

            throw new IllegalArgumentException(
                "Verification purpose is required."
            );
        }

        if (purpose ==
                VerificationPurpose.NEW_EMAIL_VERIFICATION) {

            throw new IllegalArgumentException(
                "New email verification requires a separate flow."
            );
        }

        validatePayload(updatePayload);

        return createChallenge(
            customer,
            purpose,
            updatePayload,
            null
        );
    }

    // ========================================
    // 6. RESEND PROFILE OTP
    // ========================================

    public OtpResponse resendOtp(
            HttpServletRequest request,
            String challengeId
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        Challenge previous;

        synchronized (securityLock) {

            previous = requireChallenge(
                customer,
                challengeId
            );

            if (previous.deliveryPending) {

                throw new ProfileOtpException(
                    "OTP_DELIVERY_PENDING",
                    "Please wait for OTP delivery."
                );
            }

            if (now() < previous.resendAvailableAt) {

                throw new ProfileOtpException(
                    "OTP_COOLDOWN",
                    "Please wait before requesting another OTP."
                );
            }
        }

        return createChallenge(
            customer,
            previous.purpose,
            previous.updatePayload,
            previous.id
        );
    }

    // ========================================
    // 7. CREATE SECURE OTP CHALLENGE
    // ========================================

    private OtpResponse createChallenge(
            CustomerContext customer,
            VerificationPurpose purpose,
            String updatePayload,
            String expectedChallengeId
    ) {

        String otp;

        Challenge challenge;

        synchronized (securityLock) {

            long currentTime = now();

            cleanup(currentTime);

            Challenge existing =
                    challenges.get(customer.userId());

            if (expectedChallengeId != null
                    && (existing == null
                    || !existing.id.equals(
                        expectedChallengeId
                    ))) {

                throw new ProfileOtpException(
                    "INVALID_CHALLENGE",
                    "Verification request is unavailable."
                );
            }

            if (existing != null) {

                if (existing.deliveryPending) {

                    throw new ProfileOtpException(
                        "OTP_DELIVERY_PENDING",
                        "Please wait for OTP delivery."
                    );
                }

                if (currentTime <
                        existing.resendAvailableAt) {

                    throw new ProfileOtpException(
                        "OTP_COOLDOWN",
                        "Please wait before requesting another OTP."
                    );
                }
            }

            if (!rateLimits.containsKey(customer.userId())
                    && rateLimits.size() >= MAX_TRACKED_USERS) {

                throw new ProfileOtpException(
                    "OTP_SERVICE_BUSY",
                    "Verification service is temporarily busy."
                );
            }

            RateLimit rateLimit =
                    rateLimits.computeIfAbsent(
                        customer.userId(),
                        key -> new RateLimit()
                    );

            trimEvents(rateLimit.sends, currentTime);

            trimEvents(rateLimit.failures, currentTime);

            if (rateLimit.failures.size() >= MAX_ATTEMPTS) {

                throw new ProfileOtpException(
                    "OTP_ATTEMPTS_EXCEEDED",
                    "Too many incorrect OTP attempts."
                );
            }

            if (rateLimit.sends.size() >= MAX_SENDS) {

                throw new ProfileOtpException(
                    "OTP_SEND_LIMIT",
                    "OTP request limit reached. Try again later."
                );
            }

            otp = emailService.generateOtp();

            String challengeId =
                    UUID.randomUUID().toString();

            long expiresAt =
                    currentTime + OTP_VALIDITY;

            byte[] otpHash = calculateHash(
                challengeId,
                customer,
                purpose,
                updatePayload,
                expiresAt,
                otp
            );

            challenge = new Challenge(

                challengeId,

                customer,

                purpose,

                updatePayload,

                otpHash,

                expiresAt,

                currentTime + RESEND_COOLDOWN
            );

            challenges.put(
                customer.userId(),
                challenge
            );

            rateLimit.sends.addLast(currentTime);
        }

        // ====================================
        // SEND EMAIL OUTSIDE SECURITY LOCK
        // ====================================

        try {

            emailService.sendProfileOtp(

                customer.email(),

                customer.fullName(),

                otp,

                purpose
            );

        } catch (RuntimeException exception) {

            synchronized (securityLock) {

                challenges.remove(
                    customer.userId(),
                    challenge
                );
            }

            throw new ProfileOtpException(
                "OTP_DELIVERY_FAILED",
                "Unable to send verification OTP."
            );
        }

        synchronized (securityLock) {

            if (challenges.get(customer.userId())
                    != challenge
                    || now() >= challenge.expiresAt) {

                challenges.remove(
                    customer.userId(),
                    challenge
                );

                throw new ProfileOtpException(
                    "OTP_EXPIRED",
                    "Please request a new verification OTP."
                );
            }

            challenge.deliveryPending = false;

            return new OtpResponse(

                true,

                "Verification OTP sent successfully.",

                challenge.id,

                customer.maskedEmail(),

                Math.max(
                    0,
                    challenge.expiresAt - now()
                ),

                Math.max(
                    0,
                    challenge.resendAvailableAt - now()
                )
            );
        }
    }

    // ========================================
    // 8. VERIFY AND CONSUME OTP
    // ========================================

    public VerifiedProfileChange verifyAndConsumeOtp(
            HttpServletRequest request,
            String challengeId,
            String otp
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        synchronized (securityLock) {

            Challenge challenge = requireChallenge(
                customer,
                challengeId
            );

            long currentTime = now();

            if (challenge.deliveryPending) {

                throw new ProfileOtpException(
                    "OTP_DELIVERY_PENDING",
                    "Please wait for OTP delivery."
                );
            }

            if (currentTime >= challenge.expiresAt) {

                challenges.remove(customer.userId());

                throw new ProfileOtpException(
                    "OTP_EXPIRED",
                    "Verification OTP has expired."
                );
            }

            RateLimit rateLimit =
                    rateLimits.computeIfAbsent(
                        customer.userId(),
                        key -> new RateLimit()
                    );

            trimEvents(
                rateLimit.failures,
                currentTime
            );

            if (rateLimit.failures.size() >= MAX_ATTEMPTS) {

                challenges.remove(customer.userId());

                throw new ProfileOtpException(
                    "OTP_ATTEMPTS_EXCEEDED",
                    "Too many incorrect OTP attempts."
                );
            }

            boolean validOtp = false;

            if (otp != null
                    && otp.matches("[0-9]{6}")) {

                byte[] submittedHash =
                        calculateHash(

                            challenge.id,

                            challenge.customer,

                            challenge.purpose,

                            challenge.updatePayload,

                            challenge.expiresAt,

                            otp
                        );

                validOtp = MessageDigest.isEqual(
                    challenge.otpHash,
                    submittedHash
                );
            }

            if (!validOtp) {

                rateLimit.failures.addLast(
                    currentTime
                );

                if (rateLimit.failures.size()
                        >= MAX_ATTEMPTS) {

                    challenges.remove(
                        customer.userId()
                    );

                    throw new ProfileOtpException(
                        "OTP_ATTEMPTS_EXCEEDED",
                        "Too many incorrect OTP attempts."
                    );
                }

                throw new ProfileOtpException(
                    "INVALID_OTP",
                    "Incorrect verification OTP."
                );
            }

            // Consume OTP before returning.
            // The same OTP cannot be reused.

            challenges.remove(customer.userId());

            return new VerifiedProfileChange(

                customer.userId(),

                customer.email(),

                customer.sessionId(),

                challenge.purpose,

                challenge.updatePayload
            );
        }
    }

    // ========================================
    // 9. CANCEL OTP REQUEST
    // ========================================

    public void cancelOtp(
            HttpServletRequest request,
            String challengeId
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        synchronized (securityLock) {

            requireChallenge(
                customer,
                challengeId
            );

            challenges.remove(customer.userId());
        }
    }

    // ========================================
    // 10. VALIDATE OTP CHALLENGE
    // ========================================

    private Challenge requireChallenge(
            CustomerContext customer,
            String challengeId
    ) {

        Challenge challenge =
                challenges.get(customer.userId());

        if (challengeId == null

                || challenge == null

                || !challenge.id.equals(challengeId)

                || !challenge.customer.sessionId()
                    .equals(customer.sessionId())

                || !challenge.customer.email()
                    .equals(customer.email())) {

            throw new ProfileOtpException(
                "INVALID_CHALLENGE",
                "Invalid verification request."
            );
        }

        if (now() >= challenge.expiresAt) {

            challenges.remove(customer.userId());

            throw new ProfileOtpException(
                "OTP_EXPIRED",
                "Verification OTP has expired."
            );
        }

        return challenge;
    }

    // ========================================
    // 11. AUTHENTICATED CUSTOMER VALIDATION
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

        Authentication authentication =
                SecurityContextHolder
                    .getContext()
                    .getAuthentication();

        if (session == null

                || authentication == null

                || !authentication.isAuthenticated()

                || authentication instanceof
                    AnonymousAuthenticationToken) {

            throw new AccessDeniedException(
                "Authentication is required."
            );
        }

        String email = User.normalizeEmail(
            authentication.getName()
        );

        if (email == null || email.isBlank()) {

            throw new AccessDeniedException(
                "Invalid authenticated customer."
            );
        }

        List<User> users =
                userRepository.findByEmailIgnoreCase(
                    email
                );

        if (users.size() != 1) {

            throw new AccessDeniedException(
                "Customer is unavailable."
            );
        }

        User user = users.get(0);

        if (user.getId() == null

                || user.getId() <= 0

                || !user.canLogin()

                || user.getRole() == null

                || !email.equals(
                    User.normalizeEmail(user.getEmail())
                )) {

            throw new AccessDeniedException(
                "Customer access is unavailable."
            );
        }

        String requiredRole =
                "ROLE_" + user.getRole().name();

        boolean validRole =

                authentication.getAuthorities()
                    .size() == 1

                && authentication.getAuthorities()
                    .stream()
                    .anyMatch(authority ->
                        requiredRole.equals(
                            authority.getAuthority()
                        )
                    );

        if (!validRole) {

            throw new AccessDeniedException(
                "Invalid customer permissions."
            );
        }

        return new CustomerContext(

            user.getId(),

            email,

            user.getFullName(),

            user.getMaskedEmail(),

            session.getId()
        );
    }

    // ========================================
    // 12. VALIDATE UPDATE PAYLOAD
    // ========================================

    private void validatePayload(String payload) {

        if (payload == null

                || payload.isBlank()

                || payload.length() > 4096) {

            throw new IllegalArgumentException(
                "Invalid profile update request."
            );
        }
    }

    // ========================================
    // 13. HMAC-SHA256 OTP PROTECTION
    // ========================================

    private byte[] calculateHash(

            String challengeId,

            CustomerContext customer,

            VerificationPurpose purpose,

            String updatePayload,

            long expiresAt,

            String otp

    ) {

        try {

            Mac mac = Mac.getInstance(
                "HmacSHA256"
            );

            mac.init(

                new SecretKeySpec(
                    secretKey,
                    "HmacSHA256"
                )
            );

            addHashField(
                mac,
                "NEXA_PROFILE_OTP_V1"
            );

            addHashField(mac, challengeId);

            addHashField(
                mac,
                customer.userId().toString()
            );

            addHashField(mac, customer.email());

            addHashField(
                mac,
                customer.sessionId()
            );

            addHashField(mac, purpose.name());

            addHashField(mac, updatePayload);

            addHashField(
                mac,
                Long.toString(expiresAt)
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

        byte[] data = Objects.requireNonNull(value)
                .getBytes(StandardCharsets.UTF_8);

        int length = data.length;

        mac.update((byte) (length >>> 24));

        mac.update((byte) (length >>> 16));

        mac.update((byte) (length >>> 8));

        mac.update((byte) length);

        mac.update(data);
    }

    // ========================================
    // 14. RATE LIMIT CLEANUP
    // ========================================

    private void trimEvents(
            Deque<Long> events,
            long currentTime
    ) {

        while (!events.isEmpty()

                && events.peekFirst()
                    <= currentTime - RATE_LIMIT_WINDOW) {

            events.removeFirst();
        }
    }

    private void cleanup(long currentTime) {

        challenges.entrySet().removeIf(entry ->

            entry.getValue().expiresAt
                <= currentTime
        );

        rateLimits.entrySet().removeIf(entry -> {

            RateLimit rateLimit =
                    entry.getValue();

            trimEvents(
                rateLimit.sends,
                currentTime
            );

            trimEvents(
                rateLimit.failures,
                currentTime
            );

            return rateLimit.sends.isEmpty()

                && rateLimit.failures.isEmpty()

                && !challenges.containsKey(
                    entry.getKey()
                );
        });
    }

    private long now() {

        return Instant.now().getEpochSecond();
    }

    // ========================================
    // 15. INTERNAL CUSTOMER CONTEXT
    // ========================================

    private record CustomerContext(

        Long userId,

        String email,

        String fullName,

        String maskedEmail,

        String sessionId

    ) {

        @Override
        public String toString() {

            return "CustomerContext{data=REDACTED}";
        }
    }

    // ========================================
    // 16. INTERNAL OTP CHALLENGE
    // ========================================

    private static final class Challenge {

        private final String id;

        private final CustomerContext customer;

        private final VerificationPurpose purpose;

        private final String updatePayload;

        private final byte[] otpHash;

        private final long expiresAt;

        private final long resendAvailableAt;

        private boolean deliveryPending = true;

        private Challenge(

                String id,

                CustomerContext customer,

                VerificationPurpose purpose,

                String updatePayload,

                byte[] otpHash,

                long expiresAt,

                long resendAvailableAt

        ) {

            this.id = id;

            this.customer = customer;

            this.purpose = purpose;

            this.updatePayload = updatePayload;

            this.otpHash = otpHash.clone();

            this.expiresAt = expiresAt;

            this.resendAvailableAt =
                    resendAvailableAt;
        }
    }

    // ========================================
    // 17. INTERNAL RATE LIMIT
    // ========================================

    private static final class RateLimit {

        private final Deque<Long> sends =
                new ArrayDeque<>();

        private final Deque<Long> failures =
                new ArrayDeque<>();
    }

    // ========================================
    // 18. OTP RESPONSE DTO
    // ========================================

    public record OtpResponse(

        boolean success,

        String message,

        String challengeId,

        String maskedEmail,

        long expiresInSeconds,

        long resendAfterSeconds

    ) {

        @Override
        public String toString() {

            return "OtpResponse{data=REDACTED}";
        }
    }

    // ========================================
    // 19. VERIFIED PROFILE CHANGE
    // INTERNAL SERVICE USE ONLY
    // ========================================

    public static final class VerifiedProfileChange {

        private final Long userId;

        private final String email;

        private final String sessionId;

        private final VerificationPurpose purpose;

        private final String updatePayload;

        private VerifiedProfileChange(

                Long userId,

                String email,

                String sessionId,

                VerificationPurpose purpose,

                String updatePayload

        ) {

            this.userId = userId;

            this.email = email;

            this.sessionId = sessionId;

            this.purpose = purpose;

            this.updatePayload = updatePayload;
        }

        public Long userId() {

            return userId;
        }

        public String email() {

            return email;
        }

        public String sessionId() {

            return sessionId;
        }

        public VerificationPurpose purpose() {

            return purpose;
        }

        public String updatePayload() {

            return updatePayload;
        }

        @Override
        public String toString() {

            return "VerifiedProfileChange{data=REDACTED}";
        }
    }

    // ========================================
    // 20. PROFILE OTP EXCEPTION
    // ========================================

    public static class ProfileOtpException
            extends RuntimeException {

        private final String errorCode;

        public ProfileOtpException(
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
// END OF NEXA BANK PROFILE OTP SERVICE
// ============================================

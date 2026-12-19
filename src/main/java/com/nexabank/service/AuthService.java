
package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import org.springframework.stereotype.Service;

import org.springframework.security.authentication
        .UsernamePasswordAuthenticationToken;

import org.springframework.security.core.authority
        .SimpleGrantedAuthority;

import org.springframework.security.core.context
        .SecurityContext;

import org.springframework.security.core.context
        .SecurityContextHolder;

import org.springframework.security.web.context
        .HttpSessionSecurityContextRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.time.Instant;
import java.time.Duration;

import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// ==========================================
// NEXA BANK - AUTHENTICATION SERVICE
// ==========================================

@Service
public class AuthService {

    private static final Logger logger =
            LoggerFactory.getLogger(AuthService.class);

    private static final int MAX_OTP_ATTEMPTS = 5;

    private static final int MAX_SMS_REQUESTS = 3;

    private static final long OTP_EXPIRY_MINUTES = 5;

    private static final long RESEND_SECONDS = 60;

    private static final String CHALLENGE_KEY =
            "NEXA_OTP_CHALLENGE";

    private static final String PENDING_USER_KEY =
            "NEXA_PENDING_USER";

    private final UserRepository userRepository;

    private final SmsService smsService;

    private final EmailVerificationService emailService;

    private final HttpSessionSecurityContextRepository
            securityContextRepository =
            new HttpSessionSecurityContextRepository();

    // ======================================
    // CONSTRUCTOR
    // ======================================

    public AuthService(
            UserRepository userRepository,
            SmsService smsService,
            EmailVerificationService emailService
    ) {

        this.userRepository = userRepository;
        this.smsService = smsService;
        this.emailService = emailService;

    }

    // ======================================
    // OTP CHALLENGE MODEL
    // ======================================

    private static class OtpChallenge {

        String challengeId;

        String fullName;

        String email;

        String mobile;

        boolean termsAccepted;

        Instant expiresAt;

        Instant lastSentAt;

        int attempts;

        int smsRequests;

    }

    // ======================================
    // MOBILE REQUEST RATE LIMIT
    // ======================================

    private static class RateLimit {

        Instant windowStart = Instant.now();

        int requests = 0;

        int verificationAttempts = 0;

    }

    private final Map<String, RateLimit> rateLimits =
            new HashMap<>();

    private synchronized RateLimit getRateLimit(
            String mobile
    ) {

        Instant now = Instant.now();

        rateLimits.entrySet().removeIf(
                entry -> !entry.getValue()
                        .windowStart
                        .plus(Duration.ofMinutes(15))
                        .isAfter(now)
        );

        return rateLimits.computeIfAbsent(
                mobile,
                key -> new RateLimit()
        );

    }

    private synchronized void checkSmsRateLimit(
            String mobile
    ) {

        RateLimit limit = getRateLimit(mobile);

        if (limit.requests >= MAX_SMS_REQUESTS) {

            throw new IllegalStateException(
                    "Too many SMS requests. Try again later."
            );

        }

        limit.requests++;

    }

    private synchronized void checkVerificationRateLimit(
            String mobile
    ) {

        RateLimit limit = getRateLimit(mobile);

        if (limit.verificationAttempts >= MAX_OTP_ATTEMPTS) {

            throw new IllegalStateException(
                    "Too many verification attempts."
            );

        }

        limit.verificationAttempts++;

    }

    // ======================================
    // VALIDATE USER DETAILS
    // ======================================

    private void validateUserDetails(
            String fullName,
            String email,
            boolean termsAccepted
    ) {

        if (fullName == null
                || fullName.trim().length() < 2
                || fullName.trim().length() > 100) {

            throw new IllegalArgumentException(
                    "Enter a valid full name."
            );

        }

        if (!emailService.isValidEmail(email)) {

            throw new IllegalArgumentException(
                    "Enter a valid email address."
            );

        }

        if (!termsAccepted) {

            throw new IllegalArgumentException(
                    "You must accept the terms and conditions."
            );

        }

    }

    // ======================================
    // SEND MOBILE OTP
    // ======================================

    public Map<String, Object> sendOtp(
            String fullName,
            String email,
            String mobile,
            boolean termsAccepted,
            HttpServletRequest request
    ) {

        validateUserDetails(
                fullName,
                email,
                termsAccepted
        );

        String validMobile =
                smsService.normalizeMobile(mobile);

        HttpSession session = request.getSession(true);

        synchronized (session) {

            OtpChallenge previous =
                    (OtpChallenge) session.getAttribute(
                            CHALLENGE_KEY
                    );

            if (previous != null
                    && previous.lastSentAt
                    .plusSeconds(RESEND_SECONDS)
                    .isAfter(Instant.now())) {

                throw new IllegalStateException(
                        "Please wait 60 seconds."
                );

            }

            checkSmsRateLimit(validMobile);

            if (!smsService.sendOtp(validMobile)) {

                throw new IllegalStateException(
                        "Unable to send OTP."
                );

            }

            OtpChallenge challenge = new OtpChallenge();

            challenge.challengeId =
                    UUID.randomUUID().toString();

            challenge.fullName = fullName.trim();

            challenge.email = email.trim();

            challenge.mobile = validMobile;

            challenge.termsAccepted = termsAccepted;

            challenge.expiresAt = Instant.now()
                    .plus(Duration.ofMinutes(
                            OTP_EXPIRY_MINUTES
                    ));

            challenge.lastSentAt = Instant.now();

            challenge.attempts = 0;

            challenge.smsRequests = 1;

            session.removeAttribute(PENDING_USER_KEY);

            session.setAttribute(
                    CHALLENGE_KEY,
                    challenge
            );

            return Map.of(
                    "success", true,
                    "message", "OTP requested successfully.",
                    "challengeId", challenge.challengeId,
                    "expiresIn", OTP_EXPIRY_MINUTES * 60,
                    "resendAfter", RESEND_SECONDS
            );

        }

    }

    // ======================================
    // VALIDATE OTP CHALLENGE
    // ======================================

    private OtpChallenge getChallenge(
            String mobile,
            String challengeId,
            HttpSession session
    ) {

        OtpChallenge challenge =
                (OtpChallenge) session.getAttribute(
                        CHALLENGE_KEY
                );

        if (challenge == null) {

            throw new IllegalStateException(
                    "Request a new OTP first."
            );

        }

        String validMobile =
                smsService.normalizeMobile(mobile);

        if (!Objects.equals(
                challenge.challengeId,
                challengeId
        ) || !challenge.mobile.equals(validMobile)) {

            throw new IllegalArgumentException(
                    "Invalid verification challenge."
            );

        }

        if (!challenge.expiresAt.isAfter(Instant.now())) {

            session.removeAttribute(CHALLENGE_KEY);

            throw new IllegalStateException(
                    "OTP expired. Request a new OTP."
            );

        }

        return challenge;

    }

    // ======================================
    // RESEND MOBILE OTP
    // ======================================

    public Map<String, Object> resendOtp(
            String mobile,
            String challengeId,
            HttpServletRequest request
    ) {

        HttpSession session = request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                    "Verification session expired."
            );

        }

        synchronized (session) {

            OtpChallenge challenge = getChallenge(
                    mobile,
                    challengeId,
                    session
            );

            if (challenge.lastSentAt
                    .plusSeconds(RESEND_SECONDS)
                    .isAfter(Instant.now())) {

                throw new IllegalStateException(
                        "Please wait before resending OTP."
                );

            }

            if (challenge.smsRequests >= MAX_SMS_REQUESTS) {

                throw new IllegalStateException(
                        "Maximum resend limit reached."
                );

            }

            checkSmsRateLimit(challenge.mobile);

            if (!smsService.resendOtp(challenge.mobile)) {

                throw new IllegalStateException(
                        "Unable to resend OTP."
                );

            }

            challenge.smsRequests++;

            challenge.lastSentAt = Instant.now();

            return Map.of(
                    "success", true,
                    "message", "OTP requested again.",
                    "challengeId", challenge.challengeId,
                    "resendAfter", RESEND_SECONDS
            );

        }

    }

    // ======================================
    // VERIFY MOBILE OTP
    // ======================================

    public Map<String, Object> verifyOtp(
            String mobile,
            String challengeId,
            String otp,
            HttpServletRequest request,
            HttpServletResponse response
    ) {

        HttpSession session = request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                    "Verification session expired."
            );

        }

        synchronized (session) {

            OtpChallenge challenge = getChallenge(
                    mobile,
                    challengeId,
                    session
            );

            if (!smsService.isValidOtp(otp)) {

                throw new IllegalArgumentException(
                        "Enter a valid 6-digit OTP."
                );

            }

            if (challenge.attempts >= MAX_OTP_ATTEMPTS) {

                session.removeAttribute(CHALLENGE_KEY);

                throw new IllegalStateException(
                        "Maximum OTP attempts reached."
                );

            }

            checkVerificationRateLimit(challenge.mobile);

            challenge.attempts++;

            boolean verified = smsService.verifyOtp(
                    challenge.mobile,
                    otp
            );

            if (!verified) {

                if (challenge.attempts >= MAX_OTP_ATTEMPTS) {

                    session.removeAttribute(CHALLENGE_KEY);

                }

                return Map.of(
                        "success", false,
                        "message", "Invalid or expired OTP.",
                        "attemptsRemaining",
                        MAX_OTP_ATTEMPTS - challenge.attempts
                );

            }

            // OTP successfully verified

            session.removeAttribute(CHALLENGE_KEY);

            User user = userRepository
                    .findByMobile(challenge.mobile)
                    .orElse(null);

            // ==================================
            // AUTOMATIC NEW USER REGISTRATION
            // ==================================

            if (user == null) {

                user = new User(
                        challenge.fullName,
                        challenge.email,
                        challenge.mobile
                );

                user.setMobileVerified(true);

                user.setEmailVerified(false);

                user.setTermsAccepted(
                        challenge.termsAccepted
                );

                user.setRole(User.Role.USER);

                user.setAccountStatus(
                        User.AccountStatus.ACTIVE
                );

                user = userRepository.saveAndFlush(user);

                logger.info(
                        "New user account created."
                );

            } else {

                // Existing account validation

                if (!user.isAccountActive()) {

                    throw new IllegalStateException(
                            "Your account is unavailable."
                    );

                }

                user.setMobileVerified(true);

                user.setTermsAccepted(
                        challenge.termsAccepted
                );

                // Never overwrite existing email,
                // full name or role during OTP login.

                user = userRepository.save(user);

            }

            // Rotate session ID after mobile verification

            request.changeSessionId();

            // ==================================
            // EMAIL VERIFICATION REQUIRED
            // ==================================

            if (!user.isEmailVerified()) {

                session.setAttribute(
                        PENDING_USER_KEY,
                        new PendingUser(
                                user.getId(),
                                Instant.now().plusSeconds(900)
                        )
                );

                boolean emailSent = true;

                try {

                    emailService.sendVerificationEmail(
                            user.getId()
                    );

                } catch (IllegalStateException exception) {

                    emailSent = false;

                }

                return Map.of(
                        "success", true,
                        "authenticated", false,
                        "emailVerificationRequired", true,
                        "emailSent", emailSent,
                        "message",
                        emailSent
                            ? "Verify your email address."
                            : "Please resend verification email."
                );

            }

            // ==================================
            // EXISTING VERIFIED USER LOGIN
            // ==================================

            authenticateUser(
                    user,
                    request,
                    response
            );

            return Map.of(
                    "success", true,
                    "authenticated", true,
                    "emailVerificationRequired", false,
                    "message", "Login successful.",
                    "redirect", "/dashboard.html"
            );

        }

    }

    // ======================================
    // PENDING EMAIL VERIFICATION SESSION
    // ======================================

    private record PendingUser(
            Long userId,
            Instant expiresAt
    ) {}

    private Long getPendingUserId(
            HttpServletRequest request
    ) {

        HttpSession session = request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                    "Session expired. Login again."
            );

        }

        PendingUser pending =
                (PendingUser) session.getAttribute(
                        PENDING_USER_KEY
                );

        if (pending == null
                || !pending.expiresAt()
                .isAfter(Instant.now())) {

            session.removeAttribute(PENDING_USER_KEY);

            throw new IllegalStateException(
                    "Verification session expired."
            );

        }

        return pending.userId();

    }

    // ======================================
    // VERIFY EMAIL LINK
    // ======================================

    public Map<String, Object> verifyEmail(
            Long userId,
            String token
    ) {

        boolean verified = emailService.verifyEmail(
                userId,
                token
        );

        if (!verified) {

            return Map.of(
                    "success", false,
                    "message",
                    "Invalid or expired verification link."
            );

        }

        return Map.of(
                "success", true,
                "message",
                "Email verified. Return to your login session."
        );

    }

    // ======================================
    // RESEND EMAIL VERIFICATION LINK
    // ======================================

    public Map<String, Object> resendVerificationEmail(
            HttpServletRequest request
    ) {

        Long userId = getPendingUserId(request);

        emailService.sendVerificationEmail(userId);

        return Map.of(
                "success", true,
                "message", "Verification email requested."
        );

    }

    // ======================================
    // COMPLETE LOGIN AFTER EMAIL VERIFICATION
    // ======================================

    public Map<String, Object> completeLogin(
            HttpServletRequest request,
            HttpServletResponse response
    ) {

        Long userId = getPendingUserId(request);

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Account unavailable."
                        )
                );

        if (!user.canLogin()) {

            return Map.of(
                    "success", false,
                    "authenticated", false,
                    "message",
                    "Account verification is incomplete."
            );

        }

        authenticateUser(
                user,
                request,
                response
        );

        return Map.of(
                "success", true,
                "authenticated", true,
                "message", "Login successful.",
                "redirect", "/dashboard.html"
        );

    }

    // ======================================
    // CREATE SECURE AUTHENTICATED SESSION
    // ======================================

    private void authenticateUser(
            User user,
            HttpServletRequest request,
            HttpServletResponse response
    ) {

        if (!user.canLogin()) {

            throw new IllegalStateException(
                    "Account verification is incomplete."
            );

        }

        user.updateLastLogin();

        userRepository.save(user);

        HttpSession session = request.getSession(true);

        request.changeSessionId();

        session.removeAttribute(CHALLENGE_KEY);

        session.removeAttribute(PENDING_USER_KEY);

        session.setMaxInactiveInterval(15 * 60);

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        user.getMobile(),
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_" +
                                        user.getRole().name()
                                )
                        )
                );

        SecurityContext context =
                SecurityContextHolder.createEmptyContext();

        context.setAuthentication(authentication);

        SecurityContextHolder.setContext(context);

        securityContextRepository.saveContext(
                context,
                request,
                response
        );

        logger.info(
                "User authentication successful."
        );

    }

}

// ==========================================
// END OF NEXA BANK AUTHENTICATION SERVICE
// ==========================================

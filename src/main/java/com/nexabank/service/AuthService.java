
package com.nexabank.service;

// ==========================================
// NEXA BANK - SECURE AUTHENTICATION SERVICE
// ==========================================

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.dao.DataIntegrityViolationException;

import org.springframework.security.authentication
    .UsernamePasswordAuthenticationToken;

import org.springframework.security.core.authority
    .SimpleGrantedAuthority;

import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.security.web.context
    .HttpSessionSecurityContextRepository;

import org.springframework.security.web.csrf
    .HttpSessionCsrfTokenRepository;

import org.springframework.stereotype.Service;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class AuthService {

    // ======================================
    // SECURITY CONFIGURATION
    // ======================================

    private static final int OTP_EXPIRY_SECONDS = 300;

    private static final int RESEND_COOLDOWN_SECONDS = 60;

    private static final int MAX_OTP_ATTEMPTS = 5;

    private static final int MAX_SMS_REQUESTS = 3;

    private static final int RATE_LIMIT_WINDOW = 900;

    private static final int SESSION_TIMEOUT = 900;

    private static final int PENDING_LOGIN_TIMEOUT = 900;

    private static final int MAX_RATE_LIMIT_ENTRIES = 50000;

    private static final String OTP_SESSION_KEY =
        "NEXA_OTP_CHALLENGE";

    private static final String PENDING_USER_KEY =
        "NEXA_PENDING_USER";

    // ======================================
    // DEPENDENCIES
    // ======================================

    private final UserRepository userRepository;

    private final SmsService smsService;

    private final EmailVerificationService
        emailVerificationService;

    private final TransactionTemplate transactionTemplate;

    private final HttpSessionSecurityContextRepository
        securityContextRepository;

    private final HttpSessionCsrfTokenRepository
        csrfTokenRepository;

    // ======================================
    // IN-MEMORY RATE LIMIT STORAGE
    // ======================================

    private final Map<String, RateLimit> rateLimits =
        new HashMap<>();

    // ======================================
    // CONSTRUCTOR
    // ======================================

    public AuthService(

        UserRepository userRepository,

        SmsService smsService,

        EmailVerificationService emailVerificationService,

        PlatformTransactionManager transactionManager,

        HttpSessionSecurityContextRepository
            securityContextRepository,

        HttpSessionCsrfTokenRepository
            csrfTokenRepository

    ) {

        this.userRepository = userRepository;

        this.smsService = smsService;

        this.emailVerificationService =
            emailVerificationService;

        this.securityContextRepository =
            securityContextRepository;

        this.csrfTokenRepository =
            csrfTokenRepository;

        this.transactionTemplate =
            new TransactionTemplate(transactionManager);

        this.transactionTemplate.setPropagationBehavior(
            TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        this.transactionTemplate.setTimeout(15);

    }

    // ======================================
    // OTP CHALLENGE MODEL
    // ======================================

    private static final class OtpChallenge {

        private final String challengeId;

        private final String fullName;

        private final String email;

        private final String mobile;

        private final boolean termsAccepted;

        private final Instant expiresAt;

        private Instant lastSentAt;

        private int attempts;

        private int smsRequests;

        private OtpChallenge(

            String fullName,

            String email,

            String mobile,

            boolean termsAccepted

        ) {

            Instant now = Instant.now();

            this.challengeId =
                UUID.randomUUID().toString();

            this.fullName = fullName;

            this.email = email;

            this.mobile = mobile;

            this.termsAccepted = termsAccepted;

            this.expiresAt =
                now.plusSeconds(OTP_EXPIRY_SECONDS);

            this.lastSentAt = now;

            this.attempts = 0;

            this.smsRequests = 1;

        }

        private boolean isExpired() {

            return !Instant.now().isBefore(expiresAt);

        }

    }

    // ======================================
    // PENDING EMAIL VERIFICATION SESSION
    // ======================================

    private record PendingUser(

        Long userId,

        String mobile,

        Instant expiresAt

    ) {

        private boolean isExpired() {

            return !Instant.now().isBefore(expiresAt);

        }

    }

    // ======================================
    // RATE LIMIT MODEL
    // ======================================

    private static final class RateLimit {

        private final Instant expiresAt;

        private int smsRequests;

        private int verificationAttempts;

        private RateLimit() {

            this.expiresAt = Instant.now()
                .plusSeconds(RATE_LIMIT_WINDOW);

        }

    }

    // ======================================
    // REMOVE EXPIRED RATE LIMIT RECORDS
    // ======================================

    private void removeExpiredRateLimits() {

        Instant now = Instant.now();

        rateLimits.entrySet().removeIf(entry ->

            !now.isBefore(
                entry.getValue().expiresAt
            )

        );

    }

    // ======================================
    // GET RATE LIMIT RECORD
    // ======================================

    private RateLimit getRateLimit(String key) {

        removeExpiredRateLimits();

        RateLimit existing = rateLimits.get(key);

        if (existing != null) {

            return existing;

        }

        if (rateLimits.size() >= MAX_RATE_LIMIT_ENTRIES) {

            throw new IllegalStateException(
                "Too many requests. Please try again later."
            );

        }

        RateLimit created = new RateLimit();

        rateLimits.put(key, created);

        return created;

    }

    // ======================================
    // SMS RATE LIMIT
    // ======================================

    private synchronized void checkSmsRateLimit(

        String mobile,

        String ipAddress

    ) {

        RateLimit mobileLimit =
            getRateLimit("SMS:MOBILE:" + mobile);

        RateLimit ipLimit =
            getRateLimit("SMS:IP:" + ipAddress);

        if (mobileLimit.smsRequests >= MAX_SMS_REQUESTS) {

            throw new IllegalStateException(
                "Too many OTP requests. Please try again later."
            );

        }

        if (ipLimit.smsRequests >= 15) {

            throw new IllegalStateException(
                "Too many OTP requests. Please try again later."
            );

        }

        mobileLimit.smsRequests++;

        ipLimit.smsRequests++;

    }

    // ======================================
    // OTP VERIFICATION RATE LIMIT
    // ======================================

    private synchronized void checkVerificationRateLimit(

        String mobile,

        String ipAddress

    ) {

        RateLimit mobileLimit =
            getRateLimit("VERIFY:MOBILE:" + mobile);

        RateLimit ipLimit =
            getRateLimit("VERIFY:IP:" + ipAddress);

        if (
            mobileLimit.verificationAttempts
                >= MAX_OTP_ATTEMPTS
        ) {

            throw new IllegalStateException(
                "Too many OTP verification attempts."
            );

        }

        if (ipLimit.verificationAttempts >= 30) {

            throw new IllegalStateException(
                "Too many OTP verification attempts."
            );

        }

        mobileLimit.verificationAttempts++;

        ipLimit.verificationAttempts++;

    }

    // ======================================
    // GET CLIENT IP
    // ======================================

    private String getClientIp(
        HttpServletRequest request
    ) {

        // Do not trust arbitrary forwarded headers.

        return request.getRemoteAddr();

    }

    // ======================================
    // VALIDATE LOGIN DETAILS
    // ======================================

    private void validateLoginDetails(

        String fullName,

        String email,

        String mobile,

        boolean termsAccepted

    ) {

        if (

            fullName == null

            || fullName.trim().length() < 2

            || fullName.trim().length() > 100

        ) {

            throw new IllegalArgumentException(
                "Enter a valid full name."
            );

        }

        if (!emailVerificationService.isValidEmail(email)) {

            throw new IllegalArgumentException(
                "Enter a valid email address."
            );

        }

        if (!smsService.isValidMobile(mobile)) {

            throw new IllegalArgumentException(
                "Enter a valid Indian mobile number."
            );

        }

        if (!termsAccepted) {

            throw new IllegalArgumentException(
                "Terms and conditions must be accepted."
            );

        }

    }

    // ======================================
    // REJECT ALREADY AUTHENTICATED REQUESTS
    // ======================================

    private void ensureUnauthenticated() {

        var authentication =
            SecurityContextHolder.getContext()
                .getAuthentication();

        if (

            authentication != null

            && authentication.isAuthenticated()

            && !(authentication instanceof
                org.springframework.security.authentication
                    .AnonymousAuthenticationToken)

        ) {

            throw new IllegalStateException(
                "Please logout before starting a new login."
            );

        }

    }

    // ======================================
    // SEND REAL MOBILE OTP
    // ======================================

    public Map<String, Object> sendOtp(

        String fullName,

        String email,

        String mobile,

        boolean termsAccepted,

        HttpServletRequest request

    ) {

        ensureUnauthenticated();

        validateLoginDetails(

            fullName,

            email,

            mobile,

            termsAccepted

        );

        String normalizedMobile =
            smsService.normalizeMobile(mobile);

        HttpSession session =
            request.getSession(true);

        synchronized (session) {

            OtpChallenge existing =

                (OtpChallenge) session.getAttribute(
                    OTP_SESSION_KEY
                );

            if (

                existing != null

                && Instant.now().isBefore(

                    existing.lastSentAt.plusSeconds(
                        RESEND_COOLDOWN_SECONDS
                    )

                )

            ) {

                throw new IllegalStateException(
                    "Please wait before requesting another OTP."
                );

            }

            checkSmsRateLimit(

                normalizedMobile,

                getClientIp(request)

            );

            session.removeAttribute(OTP_SESSION_KEY);

            session.removeAttribute(PENDING_USER_KEY);

            boolean sent =
                smsService.sendOtp(normalizedMobile);

            if (!sent) {

                throw new IllegalStateException(
                    "Unable to send OTP. Please try again later."
                );

            }

            OtpChallenge challenge =

                new OtpChallenge(

                    fullName.trim(),

                    email.trim(),

                    normalizedMobile,

                    termsAccepted

                );

            session.setAttribute(

                OTP_SESSION_KEY,

                challenge

            );

            session.setMaxInactiveInterval(
                SESSION_TIMEOUT
            );

            return Map.of(

                "success", true,

                "message",
                "OTP sent to your mobile number.",

                "challengeId",
                challenge.challengeId,

                "expiresIn",
                OTP_EXPIRY_SECONDS,

                "resendAfter",
                RESEND_COOLDOWN_SECONDS

            );

        }

    }

    // ======================================
    // VALIDATE SESSION OTP CHALLENGE
    // ======================================

    private OtpChallenge getValidChallenge(

        HttpSession session,

        String mobile,

        String challengeId

    ) {

        if (session == null) {

            throw new IllegalStateException(
                "OTP session expired. Please request a new OTP."
            );

        }

        OtpChallenge challenge =

            (OtpChallenge) session.getAttribute(
                OTP_SESSION_KEY
            );

        if (

            challenge == null

            || challenge.isExpired()

        ) {

            session.removeAttribute(OTP_SESSION_KEY);

            throw new IllegalStateException(
                "OTP session expired. Please request a new OTP."
            );

        }

        String normalizedMobile =
            smsService.normalizeMobile(mobile);

        if (

            !Objects.equals(
                challenge.challengeId,
                challengeId
            )

            || !Objects.equals(
                challenge.mobile,
                normalizedMobile
            )

        ) {

            throw new IllegalArgumentException(
                "Invalid OTP challenge."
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

        ensureUnauthenticated();

        HttpSession session =
            request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                "OTP session expired."
            );

        }

        synchronized (session) {

            OtpChallenge challenge =

                getValidChallenge(

                    session,

                    mobile,

                    challengeId

                );

            if (

                Instant.now().isBefore(

                    challenge.lastSentAt.plusSeconds(
                        RESEND_COOLDOWN_SECONDS
                    )

                )

            ) {

                throw new IllegalStateException(
                    "Please wait before requesting another OTP."
                );

            }

            if (challenge.smsRequests >= MAX_SMS_REQUESTS) {

                throw new IllegalStateException(
                    "Maximum OTP resend limit reached."
                );

            }

            checkSmsRateLimit(

                challenge.mobile,

                getClientIp(request)

            );

            challenge.smsRequests++;

            challenge.lastSentAt = Instant.now();

            boolean sent =
                smsService.resendOtp(challenge.mobile);

            if (!sent) {

                throw new IllegalStateException(
                    "Unable to resend OTP."
                );

            }

            return Map.of(

                "success", true,

                "message",
                "OTP resent successfully.",

                "challengeId",
                challenge.challengeId,

                "resendAfter",
                RESEND_COOLDOWN_SECONDS

            );

        }

    }

    // ======================================
    // CREATE OR UPDATE VERIFIED USER
    // ======================================

    private User saveVerifiedUser(
        OtpChallenge challenge
    ) {

        try {

            return Objects.requireNonNull(

                transactionTemplate.execute(status -> {

                    User existing = userRepository

                        .findByMobileForUpdate(
                            challenge.mobile
                        )

                        .orElse(null);

                    if (existing != null) {

                        return updateExistingUser(
                            existing,
                            challenge
                        );

                    }

                    User user = new User(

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

                    return userRepository.saveAndFlush(user);

                })

            );

        } catch (DataIntegrityViolationException exception) {

            // The unique mobile constraint protects
            // against concurrent duplicate registration.
            // Retry in a fresh transaction.

            return Objects.requireNonNull(

                transactionTemplate.execute(status -> {

                    User existing = userRepository

                        .findByMobileForUpdate(
                            challenge.mobile
                        )

                        .orElseThrow(() -> exception);

                    return updateExistingUser(

                        existing,

                        challenge

                    );

                })

            );

        }

    }

    // ======================================
    // UPDATE EXISTING USER SAFELY
    // ======================================

    private User updateExistingUser(

        User user,

        OtpChallenge challenge

    ) {

        if (!user.isAccountActive()) {

            throw new IllegalStateException(
                "Account is unavailable."
            );

        }

        user.setMobileVerified(true);

        user.setTermsAccepted(
            challenge.termsAccepted
        );

        // Never overwrite existing role, name
        // or verified email using login form data.

        return userRepository.saveAndFlush(user);

    }

    // ======================================
    // ROTATE SESSION AND CSRF TOKEN
    // ======================================

    private void rotateSessionSecurity(

        HttpServletRequest request,

        HttpServletResponse response

    ) {

        request.getSession(true);

        request.changeSessionId();

        // Invalidate the previous CSRF token.
        // The frontend must fetch a fresh token
        // before its next POST request.

        csrfTokenRepository.saveToken(

            null,

            request,

            response

        );

    }

    // ======================================
    // VERIFY REAL MOBILE OTP
    // ======================================

    public Map<String, Object> verifyOtp(

        String mobile,

        String challengeId,

        String otp,

        HttpServletRequest request,

        HttpServletResponse response

    ) {

        ensureUnauthenticated();

        if (!smsService.isValidOtp(otp)) {

            throw new IllegalArgumentException(
                "Enter a valid 6-digit OTP."
            );

        }

        HttpSession session =
            request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                "OTP session expired."
            );

        }

        synchronized (session) {

            OtpChallenge challenge =

                getValidChallenge(

                    session,

                    mobile,

                    challengeId

                );

            if (challenge.attempts >= MAX_OTP_ATTEMPTS) {

                session.removeAttribute(OTP_SESSION_KEY);

                throw new IllegalStateException(
                    "Maximum OTP verification attempts reached."
                );

            }

            checkVerificationRateLimit(

                challenge.mobile,

                getClientIp(request)

            );

            challenge.attempts++;

            boolean verified = smsService.verifyOtp(

                challenge.mobile,

                otp

            );

            if (!verified) {

                int remaining = Math.max(

                    0,

                    MAX_OTP_ATTEMPTS
                        - challenge.attempts

                );

                if (remaining == 0) {

                    session.removeAttribute(
                        OTP_SESSION_KEY
                    );

                }

                return Map.of(

                    "success", false,

                    "message",
                    "Invalid or expired OTP.",

                    "attemptsRemaining",
                    remaining

                );

            }

            // Reject an OTP challenge that expired
            // while waiting for the SMS provider.

            if (challenge.isExpired()) {

                session.removeAttribute(OTP_SESSION_KEY);

                throw new IllegalStateException(
                    "OTP session expired."
                );

            }

            // Consume the session challenge.

            session.removeAttribute(OTP_SESSION_KEY);

            session.removeAttribute(PENDING_USER_KEY);

            User user =
                saveVerifiedUser(challenge);

            rotateSessionSecurity(

                request,

                response

            );

            // ==================================
            // FIRST-TIME EMAIL VERIFICATION
            // ==================================

            if (!user.isEmailVerified()) {

                PendingUser pendingUser =

                    new PendingUser(

                        user.getId(),

                        user.getMobile(),

                        Instant.now().plusSeconds(
                            PENDING_LOGIN_TIMEOUT
                        )

                    );

                request.getSession().setAttribute(

                    PENDING_USER_KEY,

                    pendingUser

                );

                boolean emailSent = true;

                try {

                    emailVerificationService
                        .sendVerificationEmail(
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

                        ? "Mobile verified. Check your email for the verification link."

                        : "Mobile verified. Please request another verification email."

                );

            }

            // ==================================
            // EXISTING VERIFIED USER LOGIN
            // ==================================

            return authenticateUser(

                user.getId(),

                user.getMobile(),

                request,

                response

            );

        }

    }

    // ======================================
    // GET PENDING LOGIN SESSION
    // ======================================

    private PendingUser getPendingUser(
        HttpSession session
    ) {

        if (session == null) {

            throw new IllegalStateException(
                "Login session expired."
            );

        }

        PendingUser pendingUser =

            (PendingUser) session.getAttribute(
                PENDING_USER_KEY
            );

        if (

            pendingUser == null

            || pendingUser.isExpired()

        ) {

            session.removeAttribute(PENDING_USER_KEY);

            throw new IllegalStateException(
                "Login session expired. Please login again."
            );

        }

        return pendingUser;

    }

    // ======================================
    // VERIFY EMAIL USING DATABASE TOKEN
    // ======================================

    public Map<String, Object> verifyEmail(

        Long userId,

        String token

    ) {

        boolean verified =

            emailVerificationService.verifyEmail(

                userId,

                token

            );

        if (!verified) {

            return Map.of(

                "success", false,

                "message",
                "Verification link is invalid, expired or already used."

            );

        }

        // Email verification alone does not
        // create an authenticated login session.

        return Map.of(

            "success", true,

            "message",
            "Email verified. Return to your login session."

        );

    }

    // ======================================
    // RESEND VERIFICATION EMAIL
    // ======================================

    public Map<String, Object> resendVerificationEmail(

        HttpServletRequest request

    ) {

        ensureUnauthenticated();

        HttpSession session =
            request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                "Login session expired."
            );

        }

        synchronized (session) {

            PendingUser pendingUser =
                getPendingUser(session);

            User user = userRepository

                .findById(pendingUser.userId())

                .orElseThrow(() ->

                    new IllegalStateException(
                        "Account is unavailable."
                    )

                );

            if (

                !user.isAccountActive()

                || !user.isMobileVerified()

                || !Objects.equals(

                    user.getMobile(),

                    pendingUser.mobile()

                )

            ) {

                throw new IllegalStateException(
                    "Account is unavailable."
                );

            }

            if (user.isEmailVerified()) {

                return Map.of(

                    "success", true,

                    "emailVerified", true,

                    "message",
                    "Email is already verified. Complete your login."

                );

            }

            emailVerificationService

                .sendVerificationEmail(
                    pendingUser.userId()
                );

            return Map.of(

                "success", true,

                "message",
                "Verification email sent successfully.",

                "resendAfter",
                RESEND_COOLDOWN_SECONDS

            );

        }

    }

    // ======================================
    // COMPLETE LOGIN AFTER EMAIL VERIFICATION
    // ======================================

    public Map<String, Object> completeLogin(

        HttpServletRequest request,

        HttpServletResponse response

    ) {

        ensureUnauthenticated();

        HttpSession session =
            request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                "Login session expired."
            );

        }

        synchronized (session) {

            PendingUser pendingUser =
                getPendingUser(session);

            User user = userRepository

                .findById(pendingUser.userId())

                .orElseThrow(() ->

                    new IllegalStateException(
                        "Account is unavailable."
                    )

                );

            if (

                !Objects.equals(

                    user.getMobile(),

                    pendingUser.mobile()

                )

                || !user.isAccountActive()

                || !user.isMobileVerified()

                || !user.isTermsAccepted()

            ) {

                session.removeAttribute(
                    PENDING_USER_KEY
                );

                throw new IllegalStateException(
                    "Account is unavailable."
                );

            }

            if (!user.isEmailVerified()) {

                return Map.of(

                    "success", false,

                    "authenticated", false,

                    "emailVerificationRequired", true,

                    "message",
                    "Please verify your email before continuing."

                );

            }

            return authenticateUser(

                user.getId(),

                pendingUser.mobile(),

                request,

                response

            );

        }

    }

    // ======================================
    // AUTHENTICATION SNAPSHOT
    // ======================================

    private record AuthenticatedUser(

        Long userId,

        String mobile,

        User.Role role

    ) {}

    // ======================================
    // SECURE ROLE-BASED AUTHENTICATION
    // ======================================

    private Map<String, Object> authenticateUser(

        Long userId,

        String expectedMobile,

        HttpServletRequest request,

        HttpServletResponse response

    ) {

        AuthenticatedUser authenticatedUser =

            transactionTemplate.execute(status -> {

                User user = userRepository

                    .findByIdForUpdate(userId)

                    .orElseThrow(() ->

                        new IllegalStateException(
                            "Account is unavailable."
                        )

                    );

                if (

                    !user.canLogin()

                    || !Objects.equals(

                        user.getMobile(),

                        expectedMobile

                    )

                ) {

                    throw new IllegalStateException(
                        "Account is unavailable."
                    );

                }

                user.updateLastLogin();

                userRepository.saveAndFlush(user);

                return new AuthenticatedUser(

                    user.getId(),

                    user.getMobile(),

                    user.getRole()

                );

            });

        if (authenticatedUser == null) {

            throw new IllegalStateException(
                "Unable to complete authentication."
            );

        }

        // Protect against session fixation.

        rotateSessionSecurity(

            request,

            response

        );

        HttpSession session =
            request.getSession(true);

        session.removeAttribute(OTP_SESSION_KEY);

        session.removeAttribute(PENDING_USER_KEY);

        session.setMaxInactiveInterval(
            SESSION_TIMEOUT
        );

        // Roles are obtained from the database,
        // never from frontend request data.

        List<SimpleGrantedAuthority> authorities =

            List.of(

                new SimpleGrantedAuthority(

                    "ROLE_"
                    + authenticatedUser.role().name()

                )

            );

        UsernamePasswordAuthenticationToken authentication =

            new UsernamePasswordAuthenticationToken(

                authenticatedUser.mobile(),

                null,

                authorities

            );

        SecurityContext securityContext =

            SecurityContextHolder.createEmptyContext();

        securityContext.setAuthentication(
            authentication
        );

        SecurityContextHolder.setContext(
            securityContext
        );

        // Explicitly persist Spring Security context.

        securityContextRepository.saveContext(

            securityContext,

            request,

            response

        );

        return Map.of(

            "success", true,

            "authenticated", true,

            "emailVerificationRequired", false,

            "message",
            "Login successful. Welcome to NEXA BANK.",

            "redirect",
            "/dashboard.html",

            "role",
            authenticatedUser.role().name()

        );

    }

}

// ==========================================
// END OF NEXA BANK AUTHENTICATION SERVICE
// ==========================================

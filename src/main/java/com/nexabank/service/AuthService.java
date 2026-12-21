
package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

@Service
public class AuthService {

    private static final String OTP_SESSION_KEY =
            "NEXA_EMAIL_LOGIN";

    public static final String SESSION_CUSTOMER_ID =
            "NEXA_AUTH_CUSTOMER_ID";

    public static final String SESSION_SECURITY_VERSION =
            "NEXA_AUTH_SESSION_VERSION";

    private static final int SESSION_TIMEOUT = 900;

    private static final int RATE_LIMIT_WINDOW = 900;

    private static final int MAX_RATE_LIMIT_ENTRIES = 50000;

    private final UserRepository userRepository;

    private final EmailOtpService emailOtpService;

    private final EmailOtpChallengeService challengeService;

    private final TransactionTemplate transactionTemplate;

    private final HttpSessionSecurityContextRepository
            securityContextRepository;

    private final HttpSessionCsrfTokenRepository
            csrfTokenRepository;

    private final Map<String, RateLimit> rateLimits =
            new HashMap<>();

    public AuthService(
            UserRepository userRepository,
            EmailOtpService emailOtpService,
            EmailOtpChallengeService challengeService,
            PlatformTransactionManager transactionManager,
            HttpSessionSecurityContextRepository
                    securityContextRepository,
            HttpSessionCsrfTokenRepository
                    csrfTokenRepository) {

        this.userRepository = userRepository;

        this.emailOtpService = emailOtpService;

        this.challengeService = challengeService;

        this.transactionTemplate =
                new TransactionTemplate(transactionManager);

        this.transactionTemplate.setTimeout(15);

        this.securityContextRepository =
                securityContextRepository;

        this.csrfTokenRepository =
                csrfTokenRepository;
    }

    // ======================================
    // OTP SESSION MODEL
    // ======================================

    private record LoginChallenge(
            String fullName,
            String email,
            String mobile,
            boolean termsAccepted,
            String challengeId,
            Long customerId,
            long sessionVersion
    ) {}

    // ======================================
    // RATE LIMIT MODEL
    // ======================================

    private static class RateLimit {

        private final Instant expiresAt =
                Instant.now().plusSeconds(RATE_LIMIT_WINDOW);

        private int requests;
    }

    private RateLimit getRateLimit(String key) {

        Instant now = Instant.now();

        rateLimits.entrySet().removeIf(entry ->
                !now.isBefore(entry.getValue().expiresAt));

        RateLimit existing = rateLimits.get(key);

        if (existing != null) {
            return existing;
        }

        if (rateLimits.size() >= MAX_RATE_LIMIT_ENTRIES) {

            throw new IllegalStateException(
                    "Too many requests. Try again later."
            );
        }

        RateLimit created = new RateLimit();

        rateLimits.put(key, created);

        return created;
    }

    private synchronized void checkRateLimit(
            String operation,
            String email,
            String ip,
            int emailMaximum,
            int ipMaximum) {

        RateLimit emailLimit = getRateLimit(
                operation + ":EMAIL:" + email
        );

        RateLimit ipLimit = getRateLimit(
                operation + ":IP:" + ip
        );

        if (emailLimit.requests >= emailMaximum
                || ipLimit.requests >= ipMaximum) {

            throw new IllegalStateException(
                    "Too many requests. Try again later."
            );
        }

        emailLimit.requests++;

        ipLimit.requests++;
    }

    // ======================================
    // VALIDATION
    // ======================================

    private String normalizeEmail(String email) {

        if (email == null) {

            throw new IllegalArgumentException(
                    "Email is required."
            );
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeMobile(String mobile) {

        if (mobile == null) {

            throw new IllegalArgumentException(
                    "Mobile number is required."
            );
        }

        String normalized = mobile.trim();

        if (normalized.matches("[6-9][0-9]{9}")) {

            normalized = "+91" + normalized;
        }

        if (!normalized.matches(
                "\\+91[6-9][0-9]{9}")) {

            throw new IllegalArgumentException(
                    "Invalid Indian mobile number."
            );
        }

        return normalized;
    }

    private void validateDetails(
            String fullName,
            String email,
            boolean termsAccepted) {

        if (fullName == null
                || fullName.trim().length() < 2
                || fullName.trim().length() > 100) {

            throw new IllegalArgumentException(
                    "Enter a valid full name."
            );
        }

        if (!emailOtpService.isValidEmail(email)) {

            throw new IllegalArgumentException(
                    "Enter a valid email address."
            );
        }

        if (!termsAccepted) {

            throw new IllegalArgumentException(
                    "Please accept terms and conditions."
            );
        }
    }

    private void ensureUnauthenticated() {

        var authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof
                     AnonymousAuthenticationToken)) {

            throw new IllegalStateException(
                    "Please logout before starting a new login."
            );
        }
    }

    // ======================================
    // SEND REAL EMAIL OTP
    // ======================================

    public Map<String, Object> sendOtp(
            String fullName,
            String email,
            String mobile,
            boolean termsAccepted,
            HttpServletRequest request) {

        ensureUnauthenticated();

        String normalizedEmail = normalizeEmail(email);

        String normalizedMobile = normalizeMobile(mobile);

        validateDetails(
                fullName,
                normalizedEmail,
                termsAccepted
        );

        HttpSession session = request.getSession(true);

        synchronized (session) {

            checkRateLimit(
                    "SEND",
                    normalizedEmail,
                    request.getRemoteAddr(),
                    3,
                    15
            );

            session.removeAttribute(OTP_SESSION_KEY);

            List<User> existingUsers =
                    userRepository.findByEmailIgnoreCase(
                            normalizedEmail
                    );

            if (existingUsers.size() > 1) {
                throw new IllegalStateException(
                        "Unable to complete authentication."
                );
            }

            Long customerId = null;
            long sessionVersion = 0L;

            if (!existingUsers.isEmpty()) {

                User existing = existingUsers.get(0);

                customerId = existing.getId();
                sessionVersion = existing.getSessionVersion();
            }

            String challengeId = challengeService.sendOtp(
                    normalizedEmail,
                    session
            );

            LoginChallenge challenge = new LoginChallenge(
                    fullName.trim(),
                    normalizedEmail,
                    normalizedMobile,
                    termsAccepted,
                    challengeId,
                    customerId,
                    sessionVersion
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
                    "message", "OTP sent to your email address.",
                    "challengeId", challengeId,
                    "expiresIn", 300,
                    "resendAfter", 60
            );
        }
    }

    // ======================================
    // GET LOGIN CHALLENGE
    // ======================================

    private LoginChallenge getChallenge(
            HttpSession session,
            String challengeId) {

        if (session == null) {

            throw new IllegalStateException(
                    "OTP session expired."
            );
        }

        Object value =
                session.getAttribute(OTP_SESSION_KEY);

        if (!(value instanceof LoginChallenge challenge)) {

            throw new IllegalStateException(
                    "OTP session expired."
            );
        }

        if (!challenge.challengeId().equals(challengeId)) {

            throw new IllegalArgumentException(
                    "Invalid OTP challenge."
            );
        }

        return challenge;
    }

    // ======================================
    // RESEND EMAIL OTP
    // ======================================

    public Map<String, Object> resendOtp(
            String mobile,
            String challengeId,
            HttpServletRequest request) {

        ensureUnauthenticated();

        HttpSession session = request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                    "OTP session expired."
            );
        }

        synchronized (session) {

            LoginChallenge challenge =
                    getChallenge(session, challengeId);

            if (!challenge.mobile().equals(
                    normalizeMobile(mobile))) {

                throw new IllegalArgumentException(
                        "Invalid OTP challenge."
                );
            }

            checkRateLimit(
                    "SEND",
                    challenge.email(),
                    request.getRemoteAddr(),
                    3,
                    15
            );

            String newChallengeId =
                    challengeService.resendOtp(
                            challenge.email(),
                            challenge.challengeId(),
                            session
                    );

            LoginChallenge updated = new LoginChallenge(
                    challenge.fullName(),
                    challenge.email(),
                    challenge.mobile(),
                    challenge.termsAccepted(),
                    newChallengeId,
                    challenge.customerId(),
                    challenge.sessionVersion()
            );

            session.setAttribute(
                    OTP_SESSION_KEY,
                    updated
            );

            return Map.of(
                    "success", true,
                    "message", "OTP resent to your email.",
                    "challengeId", newChallengeId,
                    "expiresIn", 300,
                    "resendAfter", 60
            );
        }
    }

    // ======================================
    // VERIFY EMAIL OTP
    // ======================================

    public Map<String, Object> verifyOtp(
            String mobile,
            String challengeId,
            String otp,
            HttpServletRequest request,
            HttpServletResponse response) {

        ensureUnauthenticated();

        HttpSession session = request.getSession(false);

        if (session == null) {

            throw new IllegalStateException(
                    "OTP session expired."
            );
        }

        synchronized (session) {

            LoginChallenge challenge =
                    getChallenge(session, challengeId);

            if (!challenge.mobile().equals(
                    normalizeMobile(mobile))) {

                throw new IllegalArgumentException(
                        "Invalid OTP challenge."
                );
            }

            checkRateLimit(
                    "VERIFY",
                    challenge.email(),
                    request.getRemoteAddr(),
                    5,
                    30
            );

            boolean verified = challengeService.verifyOtp(
                    challenge.email(),
                    challenge.challengeId(),
                    otp,
                    session
            );

            if (!verified) {

                return Map.of(
                        "success", false,
                        "authenticated", false,
                        "message", "Invalid or expired OTP."
                );
            }

            session.removeAttribute(OTP_SESSION_KEY);

            User user = saveVerifiedUser(challenge);

            return authenticateUser(
                    user.getId(),
                    challenge.email(),
                    user.getSessionVersion(),
                    request,
                    response
            );
        }
    }

    // ======================================
    // CREATE OR FIND VERIFIED USER
    // ======================================

    private User saveVerifiedUser(
            LoginChallenge challenge) {

        User result = transactionTemplate.execute(status -> {

            List<User> users =
                    userRepository.findByEmailForUpdate(
                            challenge.email()
                    );

            if (users.size() > 1) {

                throw new IllegalStateException(
                        "Account is unavailable."
                );
            }

            if (challenge.customerId() != null) {

                if (users.size() != 1) {
                    throw new IllegalStateException(
                            "Authentication expired. Request a new OTP."
                    );
                }

                User existing = users.get(0);

                if (!challenge.customerId().equals(existing.getId())

                        || !existing.matchesSessionVersion(
                                challenge.sessionVersion()
                        )

                        || !challenge.email().equals(
                                normalizeEmail(existing.getEmail())
                        )) {

                    throw new IllegalStateException(
                            "Authentication expired. Request a new OTP."
                    );
                }

                if (!existing.isAccountActive()
                        || !existing.isEmailVerified()) {

                    throw new IllegalStateException(
                            "Account requires manual verification."
                    );
                }

                existing.setTermsAccepted(
                        challenge.termsAccepted()
                );

                return userRepository.saveAndFlush(existing);
            }

            // A registration challenge must never
            // authenticate an already existing account.

            if (!users.isEmpty()) {

                throw new IllegalStateException(
                        "Authentication expired. Request a new OTP."
                );
            }

            // Mobile remains unique during migration.
            // Never use it to authenticate an existing user.

            if (userRepository.findByMobileForUpdate(
                    challenge.mobile()).isPresent()) {

                throw new IllegalStateException(
                        "Unable to register with these details."
                );
            }

            User user = new User(
                    challenge.fullName(),
                    challenge.email(),
                    challenge.mobile()
            );

            user.setEmailVerified(true);

            user.setMobileVerified(false);

            user.setTermsAccepted(
                    challenge.termsAccepted()
            );

            user.setRole(User.Role.USER);

            user.setAccountStatus(
                    User.AccountStatus.ACTIVE
            );

            return userRepository.saveAndFlush(user);
        });

        if (result == null) {

            throw new IllegalStateException(
                    "Unable to complete registration."
            );
        }

        return result;
    }

    // ======================================
    // AUTHENTICATED USER SNAPSHOT
    // ======================================

    private record AuthenticatedUser(
            Long id,
            String email,
            User.Role role,
            long sessionVersion
    ) {}

    // ======================================
    // SECURE LOGIN SESSION
    // ======================================

    private Map<String, Object> authenticateUser(
            Long userId,
            String expectedEmail,
            long expectedSessionVersion,
            HttpServletRequest request,
            HttpServletResponse response) {

        AuthenticatedUser user =
                transactionTemplate.execute(status -> {

                    User current = userRepository
                            .findByIdForUpdate(userId)
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Account unavailable."
                                    ));

                    if (!current.canLogin()
                            || !current.matchesSessionVersion(
                                    expectedSessionVersion)
                            || !normalizeEmail(current.getEmail())
                                    .equals(expectedEmail)) {

                        throw new IllegalStateException(
                                "Account unavailable."
                        );
                    }

                    current.updateLastLogin();

                    userRepository.saveAndFlush(current);

                    return new AuthenticatedUser(
                            current.getId(),
                            normalizeEmail(current.getEmail()),
                            current.getRole(),
                            current.getSessionVersion()
                    );
                });

        if (user == null) {

            throw new IllegalStateException(
                    "Authentication failed."
            );
        }

        request.getSession(true);

        request.changeSessionId();

        csrfTokenRepository.saveToken(
                null,
                request,
                response
        );

        HttpSession session = request.getSession(true);

        session.removeAttribute(OTP_SESSION_KEY);

        session.removeAttribute("EMAIL_OTP_CHALLENGE");

        session.removeAttribute("NEXA_OTP_CHALLENGE");

        session.removeAttribute("NEXA_PENDING_USER");

        session.setMaxInactiveInterval(SESSION_TIMEOUT);

        List<SimpleGrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority(
                        "ROLE_" + user.role().name()
                )
        );

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        user.email(),
                        null,
                        authorities
                );

        SecurityContext context =
                SecurityContextHolder.createEmptyContext();

        context.setAuthentication(authentication);

        session.setAttribute(
                SESSION_CUSTOMER_ID,
                user.id()
        );

        session.setAttribute(
                SESSION_SECURITY_VERSION,
                user.sessionVersion()
        );

        SecurityContextHolder.setContext(context);

        securityContextRepository.saveContext(
                context,
                request,
                response
        );

        return Map.of(
                "success", true,
                "authenticated", true,
                "emailVerificationRequired", false,
                "message", "Login successful. Welcome to NEXA BANK.",
                "redirect", "/dashboard.html",
                "role", user.role().name()
        );
    }

    // ======================================
    // LEGACY EMAIL LINK ENDPOINTS
    // ======================================

    public Map<String, Object> verifyEmail(
            Long userId,
            String token) {

        return Map.of(
                "success", false,
                "message", "Please use the new email OTP login."
        );
    }

    public Map<String, Object> resendVerificationEmail(
            HttpServletRequest request) {

        return Map.of(
                "success", false,
                "message", "Please request an email OTP."
        );
    }

    public Map<String, Object> completeLogin(
            HttpServletRequest request,
            HttpServletResponse response) {

        return Map.of(
                "success", false,
                "authenticated", false,
                "message", "Please complete email OTP verification."
        );
    }
}


package com.nexabank.service;

// ==========================================
// NEXA BANK - SECURE EMAIL VERIFICATION
// DATABASE-BASED TOKEN MANAGEMENT
// ==========================================

import com.nexabank.model.User;
import com.nexabank.model.EmailVerificationToken;

import com.nexabank.repository.UserRepository;
import com.nexabank.repository.EmailVerificationTokenRepository;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import org.springframework.beans.factory.annotation.Value;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import org.springframework.stereotype.Service;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import org.springframework.web.util.HtmlUtils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;

import java.nio.charset.StandardCharsets;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class EmailVerificationService {

    // ======================================
    // LOGGER
    // ======================================

    private static final Logger logger =
        LoggerFactory.getLogger(
            EmailVerificationService.class
        );

    // ======================================
    // SECURITY CONFIGURATION
    // ======================================

    private static final int TOKEN_BYTES = 32;

    private static final int TOKEN_LENGTH = 43;

    private static final int RESEND_COOLDOWN_SECONDS = 60;

    private static final int MAX_EMAILS_PER_HOUR = 5;

    private static final int TOKEN_RETENTION_DAYS = 7;

    private static final SecureRandom SECURE_RANDOM =
        new SecureRandom();

    // ======================================
    // DEPENDENCIES
    // ======================================

    private final JavaMailSender mailSender;

    private final UserRepository userRepository;

    private final EmailVerificationTokenRepository
        tokenRepository;

    private final TransactionTemplate transactionTemplate;

    // ======================================
    // APPLICATION CONFIGURATION
    // ======================================

    @Value("${spring.mail.username}")
    private String senderEmail;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    // ======================================
    // CONSTRUCTOR
    // ======================================

    public EmailVerificationService(

        JavaMailSender mailSender,

        UserRepository userRepository,

        EmailVerificationTokenRepository tokenRepository,

        TransactionTemplate transactionTemplate

    ) {

        this.mailSender = mailSender;

        this.userRepository = userRepository;

        this.tokenRepository = tokenRepository;

        this.transactionTemplate =
            new TransactionTemplate(
                Objects.requireNonNull(
                    transactionTemplate.getTransactionManager()
                )
            );

        this.transactionTemplate.setPropagationBehavior(
            TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        this.transactionTemplate.setTimeout(15);

    }

    // ======================================
    // INTERNAL EMAIL DELIVERY DATA
    // ======================================

    private record VerificationEmailData(

        Long userId,

        Long tokenId,

        String fullName,

        String email,

        String rawToken

    ) {

        @Override
        public String toString() {

            return "VerificationEmailData[REDACTED]";

        }

    }

    // ======================================
    // CURRENT UTC TIME
    // ======================================

    private LocalDateTime currentUtcTime() {

        LocalDateTime now =
            LocalDateTime.now(ZoneOffset.UTC);

        return now.withNano(
            (now.getNano() / 1000) * 1000
        );

    }

    // ======================================
    // VALIDATE EMAIL ADDRESS
    // ======================================

    public boolean isValidEmail(String email) {

        if (
            email == null ||
            email.isBlank() ||
            email.length() > 254
        ) {

            return false;

        }

        try {

            InternetAddress address =
                new InternetAddress(email, true);

            address.validate();

            return email.equals(address.getAddress())

                && email.contains("@")

                && !email.contains("\r")

                && !email.contains("\n");

        } catch (Exception exception) {

            return false;

        }

    }

    // ======================================
    // GENERATE SECURE RANDOM TOKEN
    // ======================================

    private String generateSecureToken() {

        byte[] randomBytes =
            new byte[TOKEN_BYTES];

        SECURE_RANDOM.nextBytes(randomBytes);

        return Base64.getUrlEncoder()

            .withoutPadding()

            .encodeToString(randomBytes);

    }

    // ======================================
    // VALIDATE RAW TOKEN FORMAT
    // ======================================

    private boolean isValidTokenFormat(
        String token
    ) {

        return token != null

            && token.length() == TOKEN_LENGTH

            && token.matches(
                "^[A-Za-z0-9_-]{43}$"
            );

    }

    // ======================================
    // SHA-256 TOKEN HASHING
    // ======================================

    private String hashToken(String token) {

        if (!isValidTokenFormat(token)) {

            throw new IllegalArgumentException(
                "Invalid verification token."
            );

        }

        try {

            MessageDigest digest =
                MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(

                token.getBytes(
                    StandardCharsets.UTF_8
                )

            );

            return HexFormat.of()
                .formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                "Token security initialization failed."
            );

        }

    }

    // ======================================
    // CONSTANT-TIME HASH COMPARISON
    // ======================================

    private boolean hashesMatch(

        String storedHash,

        String calculatedHash

    ) {

        if (
            storedHash == null ||
            calculatedHash == null
        ) {

            return false;

        }

        return MessageDigest.isEqual(

            storedHash.getBytes(
                StandardCharsets.US_ASCII
            ),

            calculatedHash.getBytes(
                StandardCharsets.US_ASCII
            )

        );

    }

    // ======================================
    // VALIDATE USER ID
    // ======================================

    private void validateUserId(Long userId) {

        if (
            userId == null ||
            userId <= 0
        ) {

            throw new IllegalArgumentException(
                "Invalid user ID."
            );

        }

    }

    // ======================================
    // CHECK USER ELIGIBILITY
    // ======================================

    private void validateUserForVerification(
        User user
    ) {

        if (!user.isAccountActive()) {

            throw new IllegalStateException(
                "Account is unavailable."
            );

        }

        if (!user.isMobileVerified()) {

            throw new IllegalStateException(
                "Mobile verification is required."
            );

        }

        if (!user.isTermsAccepted()) {

            throw new IllegalStateException(
                "Terms acceptance is required."
            );

        }

        if (user.isEmailVerified()) {

            throw new IllegalStateException(
                "Email is already verified."
            );

        }

        if (!isValidEmail(user.getEmail())) {

            throw new IllegalArgumentException(
                "Invalid email address."
            );

        }

    }

    // ======================================
    // CHECK EMAIL RESEND LIMITS
    // ======================================

    private void checkResendLimits(

        Long userId,

        LocalDateTime now

    ) {

        Optional<EmailVerificationToken> latestToken =

            tokenRepository
                .findFirstByUser_IdOrderByCreatedAtDescIdDesc(
                    userId
                );

        if (latestToken.isPresent()) {

            LocalDateTime nextAllowedTime =

                latestToken.get()

                    .getCreatedAt()

                    .plusSeconds(
                        RESEND_COOLDOWN_SECONDS
                    );

            if (now.isBefore(nextAllowedTime)) {

                throw new IllegalStateException(
                    "Please wait before requesting another verification email."
                );

            }

        }

        long recentRequests =

            tokenRepository
                .countByUser_IdAndCreatedAtGreaterThanEqual(

                    userId,

                    now.minusHours(1)

                );

        if (
            recentRequests >= MAX_EMAILS_PER_HOUR
        ) {

            throw new IllegalStateException(
                "Too many verification email requests. Please try again later."
            );

        }

    }

    // ======================================
    // REVOKE EXISTING UNUSED TOKENS
    // ======================================

    private void revokeExistingTokens(
        Long userId
    ) {

        // Caller must already hold the user row lock.

        List<EmailVerificationToken> tokens =

            tokenRepository
                .findByUser_IdOrderByCreatedAtDesc(
                    userId
                );

        for (EmailVerificationToken token : tokens) {

            if (
                !token.isUsed() &&
                !token.isRevoked()
            ) {

                token.revoke();

            }

        }

        // Managed entities are saved by JPA
        // when the transaction commits.

    }

    // ======================================
    // CREATE AND STORE VERIFICATION TOKEN
    // ======================================

    private VerificationEmailData createVerificationToken(
        Long userId
    ) {

        return transactionTemplate.execute(status -> {

            // Always lock the user row first.

            User user = userRepository

                .findByIdForUpdate(userId)

                .orElseThrow(() ->

                    new IllegalArgumentException(
                        "User account is unavailable."
                    )

                );

            validateUserForVerification(user);

            LocalDateTime now =
                currentUtcTime();

            checkResendLimits(userId, now);

            // Invalidate previously issued tokens.

            revokeExistingTokens(userId);

            // Generate a new original token.

            String rawToken =
                generateSecureToken();

            // Store only its SHA-256 hash.

            String tokenHash =
                hashToken(rawToken);

            EmailVerificationToken token =

                new EmailVerificationToken(

                    user,

                    tokenHash

                );

            EmailVerificationToken savedToken =

                tokenRepository.saveAndFlush(token);

            return new VerificationEmailData(

                user.getId(),

                savedToken.getId(),

                user.getFullName(),

                user.getEmail(),

                rawToken

            );

        });

    }

    // ======================================
    // BUILD SECURE VERIFICATION LINK
    // ======================================

    private String buildVerificationLink(

        Long userId,

        String rawToken

    ) {

        validateUserId(userId);

        if (!isValidTokenFormat(rawToken)) {

            throw new IllegalArgumentException(
                "Invalid verification token."
            );

        }

        URI applicationUri;

        try {

            applicationUri =
                URI.create(baseUrl.trim());

        } catch (Exception exception) {

            throw new IllegalStateException(
                "Invalid application URL configuration."
            );

        }

        String scheme =
            applicationUri.getScheme();

        String host =
            applicationUri.getHost();

        boolean localHost =

            "localhost".equalsIgnoreCase(host)

            || "127.0.0.1".equals(host)

            || "::1".equals(host)

            || "[::1]".equals(host);

        boolean secureUrl =

            "https".equalsIgnoreCase(scheme);

        boolean localDevelopmentUrl =

            localHost

            && "http".equalsIgnoreCase(scheme);

        if (

            host == null

            || applicationUri.getUserInfo() != null

            || applicationUri.getQuery() != null

            || applicationUri.getFragment() != null

            || (

                !secureUrl

                && !localDevelopmentUrl

            )

        ) {

            throw new IllegalStateException(
                "Secure application URL is required."
            );

        }

        String cleanBaseUrl =

            applicationUri.toASCIIString()

                .replaceAll("/+$", "");

        // Fragment is not sent in normal HTTP requests.

        return cleanBaseUrl

            + "/verify-email.html"

            + "#userId=" + userId

            + "&token=" + rawToken;

    }

    // ======================================
    // BUILD PREMIUM HTML EMAIL
    // ======================================

    private String buildEmailContent(

        String fullName,

        String verificationLink

    ) {

        String safeName = HtmlUtils.htmlEscape(

            fullName == null ? "Customer" : fullName

        );

        String safeLink =

            HtmlUtils.htmlEscape(
                verificationLink
            );

        return """
            <!DOCTYPE html>
            <html lang="en">

            <head>
                <meta charset="UTF-8">
                <meta name="viewport"
                      content="width=device-width, initial-scale=1.0">
                <title>NEXA BANK Email Verification</title>
            </head>

            <body style="
                margin:0;
                padding:24px;
                background:#090e1a;
                font-family:Arial,sans-serif;
                color:#f8fafc;
            ">

                <div style="
                    max-width:560px;
                    margin:0 auto;
                    background:#141d30;
                    border:1px solid #334155;
                    border-radius:20px;
                    overflow:hidden;
                ">

                    <div style="
                        padding:35px;
                        text-align:center;
                        background:#31245c;
                    ">

                        <div style="
                            display:inline-block;
                            background:#7c3aed;
                            padding:15px 22px;
                            border-radius:14px;
                            font-size:32px;
                            font-weight:bold;
                        ">
                            N
                        </div>

                        <h1 style="margin-bottom:8px;">
                            NEXA BANK
                        </h1>

                        <p style="
                            color:#c4b5fd;
                            font-size:12px;
                            letter-spacing:2px;
                        ">
                            NEXT GENERATION BANKING
                        </p>

                    </div>

                    <div style="padding:32px;">

                        <h2>
                            Verify Your Email Address
                        </h2>

                        <p>
                            Hello %s,
                        </p>

                        <p style="
                            color:#cbd5e1;
                            line-height:1.8;
                        ">
                            Thank you for using NEXA BANK.
                            Your mobile number has been verified.
                            Please confirm your email address
                            to complete your account verification.
                        </p>

                        <div style="
                            text-align:center;
                            margin:32px 0;
                        ">

                            <a href="%s"
                               style="
                                   display:inline-block;
                                   background:#7c3aed;
                                   color:#ffffff;
                                   padding:16px 28px;
                                   border-radius:10px;
                                   text-decoration:none;
                                   font-weight:bold;
                               ">

                                Verify Email Address

                            </a>

                        </div>

                        <div style="
                            background:#24223e;
                            padding:18px;
                            border-radius:12px;
                            color:#c4b5fd;
                            line-height:1.7;
                        ">

                            <strong>
                                Important Security Information
                            </strong>

                            <p>
                                This verification link is valid
                                for 15 minutes and can be used
                                only once.
                            </p>

                            <p>
                                Never share your verification
                                link or mobile OTP with anyone.
                            </p>

                        </div>

                        <p style="
                            color:#94a3b8;
                            font-size:13px;
                            line-height:1.7;
                        ">

                            If you did not request this email,
                            you can safely ignore it.

                        </p>

                    </div>

                    <div style="
                        padding:24px;
                        text-align:center;
                        border-top:1px solid #334155;
                        color:#94a3b8;
                        font-size:12px;
                    ">

                        <p>
                            NEXA BANK Authentication System
                        </p>

                        <p>
                            Smart. Secure. Seamless.
                        </p>

                        <p>
                            Educational Banking Simulation.
                            Not a real financial institution.
                        </p>

                    </div>

                </div>

            </body>

            </html>
            """.formatted(

                safeName,

                safeLink

            );

    }

    // ======================================
    // SEND REAL EMAIL THROUGH GMAIL SMTP
    // ======================================

    private void deliverVerificationEmail(

        VerificationEmailData data,

        String verificationLink

    ) {

        try {

            MimeMessage message =
                mailSender.createMimeMessage();

            MimeMessageHelper helper =

                new MimeMessageHelper(

                    message,

                    true,

                    StandardCharsets.UTF_8.name()

                );

            helper.setFrom(

                senderEmail,

                "NEXA BANK"

            );

            helper.setTo(data.email());

            helper.setSubject(
                "Verify Your Email Address | NEXA BANK"
            );

            String plainText =

                "Hello " + data.fullName() + ",\n\n"

                + "Verify your NEXA BANK email address:\n"

                + verificationLink + "\n\n"

                + "This link expires in 15 minutes "

                + "and can be used only once.\n\n"

                + "Never share your OTP or verification link.\n\n"

                + "NEXA BANK Authentication System\n"

                + "Educational Banking Simulation.";

            helper.setText(

                plainText,

                buildEmailContent(

                    data.fullName(),

                    verificationLink

                )

            );

            mailSender.send(message);

        } catch (Exception exception) {

            // Never log the raw token, email body,
            // SMTP password or complete verification link.

            logger.warn(
                "Verification email delivery failed."
            );

            throw new IllegalStateException(
                "Unable to send verification email. Please try again later."
            );

        }

    }

    // ======================================
    // REVOKE TOKEN AFTER DELIVERY FAILURE
    // ======================================

    private void revokeFailedDeliveryToken(

        Long userId,

        Long tokenId

    ) {

        transactionTemplate.executeWithoutResult(status -> {

            Optional<User> lockedUser =

                userRepository.findByIdForUpdate(
                    userId
                );

            if (lockedUser.isEmpty()) {

                return;

            }

            tokenRepository

                .findById(tokenId)

                .filter(token ->

                    token.getUser()
                        .getId()
                        .equals(userId)

                )

                .ifPresent(token -> {

                    if (

                        !token.isUsed()

                        && !token.isRevoked()

                    ) {

                        token.revoke();

                    }

                });

        });

    }

    // ======================================
    // PUBLIC SEND VERIFICATION EMAIL METHOD
    // ======================================

    public void sendVerificationEmail(
        Long userId
    ) {

        validateUserId(userId);

        if (!isValidEmail(senderEmail)) {

            throw new IllegalStateException(
                "Email service configuration is invalid."
            );

        }

        // Validate the configured URL before creating
        // a persistent verification token.

        buildVerificationLink(

            userId,

            "A".repeat(TOKEN_LENGTH)

        );

        VerificationEmailData data =

            createVerificationToken(userId);

        if (data == null) {

            throw new IllegalStateException(
                "Unable to create verification token."
            );

        }

        try {

            String verificationLink =

                buildVerificationLink(

                    data.userId(),

                    data.rawToken()

                );

            // SMTP runs after token creation commits.
            // No user row lock is held during delivery.

            deliverVerificationEmail(

                data,

                verificationLink

            );

            logger.info(
                "Verification email accepted by mail service."
            );

        } catch (RuntimeException exception) {

            try {

                revokeFailedDeliveryToken(

                    data.userId(),

                    data.tokenId()

                );

            } catch (RuntimeException cleanupException) {

                logger.warn(
                    "Unable to revoke failed delivery token."
                );

            }

            throw new IllegalStateException(
                "Unable to send verification email. Please try again later."
            );

        }

    }

    // ======================================
    // RESEND VERIFICATION EMAIL
    // ======================================

    public void resendVerificationEmail(
        Long userId
    ) {

        sendVerificationEmail(userId);

    }

    // ======================================
    // VERIFY EMAIL - ONE-TIME TOKEN
    // ======================================

    public boolean verifyEmail(

        Long userId,

        String rawToken

    ) {

        if (

            userId == null

            || userId <= 0

            || !isValidTokenFormat(rawToken)

        ) {

            return false;

        }

        String calculatedHash =
            hashToken(rawToken);

        Boolean verified =

            transactionTemplate.execute(status -> {

                // Lock order:
                // 1. User row
                // 2. Verification token row

                Optional<User> lockedUser =

                    userRepository.findByIdForUpdate(
                        userId
                    );

                if (lockedUser.isEmpty()) {

                    return false;

                }

                User user =
                    lockedUser.get();

                Optional<EmailVerificationToken>
                    lockedToken =

                        tokenRepository.findTokenForUpdate(

                            userId,

                            calculatedHash

                        );

                if (lockedToken.isEmpty()) {

                    return false;

                }

                EmailVerificationToken token =
                    lockedToken.get();

                // Verify the stored hash.

                if (!hashesMatch(

                    token.getTokenHash(),

                    calculatedHash

                )) {

                    return false;

                }

                // Reject inactive or changed accounts.

                if (

                    !user.isAccountActive()

                    || !user.isMobileVerified()

                    || !user.isTermsAccepted()

                    || user.isEmailVerified()

                ) {

                    return false;

                }

                // Check expiry, used status,
                // revoked status and email ownership.

                if (!token.canBeUsed()) {

                    return false;

                }

                // IMPORTANT:
                // Mark token used before changing
                // the user's email verification status.

                token.markAsUsed();

                user.setEmailVerified(true);

                tokenRepository.save(token);

                userRepository.save(user);

                // Revoke any other unused tokens.

                revokeExistingTokens(userId);

                // Both updates commit together.
                // Failure rolls back the transaction.

                tokenRepository.flush();

                return true;

            });

        if (Boolean.TRUE.equals(verified)) {

            logger.info(
                "Email verification completed successfully."
            );

            return true;

        }

        return false;

    }

    // ======================================
    // CHECK EMAIL VERIFICATION STATUS
    // ======================================

    public boolean isEmailVerified(
        Long userId
    ) {

        if (
            userId == null ||
            userId <= 0
        ) {

            return false;

        }

        return userRepository

            .findById(userId)

            .map(User::isEmailVerified)

            .orElse(false);

    }

    // ======================================
    // INVALIDATE USER VERIFICATION TOKENS
    // ======================================

    public void invalidateToken(
        Long userId
    ) {

        validateUserId(userId);

        transactionTemplate.executeWithoutResult(status -> {

            Optional<User> lockedUser =

                userRepository.findByIdForUpdate(
                    userId
                );

            if (lockedUser.isPresent()) {

                revokeExistingTokens(userId);

            }

        });

    }

    // ======================================
    // CHECK ACTIVE VERIFICATION TOKEN
    // ======================================

    public boolean hasActiveVerificationToken(
        Long userId
    ) {

        if (
            userId == null ||
            userId <= 0
        ) {

            return false;

        }

        return tokenRepository

            .existsByUser_IdAndUsedFalseAndRevokedFalseAndExpiresAtAfter(

                userId,

                currentUtcTime()

            );

    }

    // ======================================
    // GET REMAINING RESEND COOLDOWN
    // ======================================

    public long getRemainingCooldownSeconds(
        Long userId
    ) {

        validateUserId(userId);

        return tokenRepository

            .findFirstByUser_IdOrderByCreatedAtDescIdDesc(
                userId
            )

            .map(token -> {

                LocalDateTime nextAllowedTime =

                    token.getCreatedAt()

                        .plusSeconds(
                            RESEND_COOLDOWN_SECONDS
                        );

                long remainingMillis =

                    java.time.Duration.between(

                        currentUtcTime(),

                        nextAllowedTime

                    ).toMillis();

                return Math.max(

                    0L,

                    (remainingMillis + 999L) / 1000L

                );

            })

            .orElse(0L);

    }

    // ======================================
    // CLEANUP OLD VERIFICATION TOKENS
    // ======================================

    public int cleanupExpiredTokens() {

        LocalDateTime cutoffTime =

            currentUtcTime()

                .minusDays(TOKEN_RETENTION_DAYS);

        Integer deletedCount =

            transactionTemplate.execute(status -> {

                int expiredTokens =

                    tokenRepository
                        .deleteExpiredUnusedTokens(
                            cutoffTime
                        );

                int usedTokens =

                    tokenRepository
                        .deleteOldUsedTokens(
                            cutoffTime
                        );

                int revokedTokens =

                    tokenRepository
                        .deleteOldRevokedTokens(
                            cutoffTime
                        );

                return expiredTokens

                    + usedTokens

                    + revokedTokens;

            });

        int totalDeleted =

            deletedCount == null

                ? 0

                : deletedCount;

        logger.info(

            "Old verification tokens removed: {}",

            totalDeleted

        );

        return totalDeleted;

    }

}

// ==========================================
// END OF NEXA BANK EMAIL VERIFICATION SERVICE
// ==========================================

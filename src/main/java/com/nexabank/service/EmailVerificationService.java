
package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.mail.MailException;

import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.InternetAddress;

import java.security.SecureRandom;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.Duration;

import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// ==========================================
// NEXA BANK - EMAIL VERIFICATION SERVICE
// ==========================================

@Service
public class EmailVerificationService {

    private static final Logger logger =
            LoggerFactory.getLogger(
                    EmailVerificationService.class
            );

    private static final SecureRandom RANDOM =
            new SecureRandom();

    private static final long EXPIRY_MINUTES = 15;

    private final JavaMailSender mailSender;

    private final UserRepository userRepository;

    private final TransactionTemplate transactionTemplate;

    // ======================================
    // EMAIL CONFIGURATION
    // ======================================

    @Value("${spring.mail.username}")
    private String senderEmail;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    // ======================================
    // VERIFICATION TOKEN STORAGE
    // ======================================

    private record VerificationToken(
            Long userId,
            String email,
            String tokenHash,
            Instant expiresAt
    ) {}

    private final Map<Long, VerificationToken> tokens =
            new ConcurrentHashMap<>();

    // ======================================
    // CONSTRUCTOR
    // ======================================

    public EmailVerificationService(
            JavaMailSender mailSender,
            UserRepository userRepository,
            TransactionTemplate transactionTemplate
    ) {

        this.mailSender = mailSender;
        this.userRepository = userRepository;
        this.transactionTemplate = transactionTemplate;

    }

    // ======================================
    // VALIDATE EMAIL FORMAT
    // ======================================

    public boolean isValidEmail(String email) {

        if (email == null
                || email.isBlank()
                || email.length() > 254) {

            return false;

        }

        try {

            InternetAddress address =
                    new InternetAddress(email, true);

            address.validate();

            return email.equals(address.getAddress())
                    && email.contains("@");

        } catch (Exception exception) {

            return false;

        }

    }

    // ======================================
    // GENERATE SECURE RANDOM TOKEN
    // ======================================

    private String generateToken() {

        byte[] randomBytes = new byte[32];

        RANDOM.nextBytes(randomBytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(randomBytes);

    }

    // ======================================
    // HASH VERIFICATION TOKEN
    // ======================================

    private String hashToken(String token) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    token.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Token hashing failed.",
                    exception
            );

        }

    }

    // ======================================
    // REMOVE EXPIRED TOKENS
    // ======================================

    private void removeExpiredTokens() {

        Instant now = Instant.now();

        tokens.entrySet().removeIf(
                entry -> !entry.getValue()
                        .expiresAt().isAfter(now)
        );

    }

    // ======================================
    // SEND EMAIL VERIFICATION LINK
    // ======================================

    public synchronized void sendVerificationEmail(
            Long userId
    ) {

        removeExpiredTokens();

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "User not found."
                        )
                );

        if (!user.isMobileVerified()) {

            throw new IllegalStateException(
                    "Verify your mobile number first."
            );

        }

        if (!user.isAccountActive()) {

            throw new IllegalStateException(
                    "Account is unavailable."
            );

        }

        if (user.isEmailVerified()) {

            return;

        }

        if (!isValidEmail(user.getEmail())) {

            throw new IllegalArgumentException(
                    "Enter a valid email address."
            );

        }

        // Prevent rapid resend requests

        VerificationToken previousToken =
                tokens.get(userId);

        if (previousToken != null) {

            Instant nextAllowedRequest =
                    previousToken.expiresAt()
                            .minus(Duration.ofMinutes(
                                    EXPIRY_MINUTES
                            ))
                            .plusSeconds(60);

            if (Instant.now().isBefore(
                    nextAllowedRequest
            )) {

                throw new IllegalStateException(
                        "Please wait before requesting another email."
                );

            }

        }

        String token = generateToken();

        String tokenHash = hashToken(token);

        Instant expiresAt = Instant.now()
                .plus(Duration.ofMinutes(EXPIRY_MINUTES));

        VerificationToken verificationToken =
                new VerificationToken(
                        userId,
                        user.getEmail(),
                        tokenHash,
                        expiresAt
                );

        String verificationLink =
                baseUrl.replaceAll("/+$", "")
                + "/verify-email.html#userId="
                + userId
                + "&token="
                + token;

        tokens.put(userId, verificationToken);

        try {

            sendHtmlEmail(
                    user.getEmail(),
                    user.getFullName(),
                    verificationLink
            );

            logger.info(
                    "Email verification requested."
            );

        } catch (MessagingException | MailException exception) {

            tokens.remove(userId, verificationToken);

            logger.warn(
                    "Unable to send verification email."
            );

            throw new IllegalStateException(
                    "Email could not be sent. Please try again."
            );

        }

    }

    // ======================================
    // SEND HTML EMAIL USING SMTP
    // ======================================

    private void sendHtmlEmail(
            String recipient,
            String fullName,
            String verificationLink
    ) throws MessagingException {

        MimeMessage message =
                mailSender.createMimeMessage();

        MimeMessageHelper helper =
                new MimeMessageHelper(
                        message,
                        false,
                        "UTF-8"
                );

        helper.setFrom(senderEmail);

        helper.setTo(recipient);

        helper.setSubject(
                "NEXA BANK | Verify Your Email Address"
        );

        String safeName = HtmlUtils.htmlEscape(fullName);

        String safeLink =
                HtmlUtils.htmlEscape(verificationLink);

        String emailContent = """
            <!DOCTYPE html>
            <html lang="en">
            <body style="
                margin:0;
                padding:30px;
                background:#090e1a;
                font-family:Arial,sans-serif;
                color:#ffffff;">

                <div style="
                    max-width:520px;
                    margin:auto;
                    background:#141d30;
                    padding:35px;
                    border-radius:20px;">

                    <h1 style="color:#a78bfa;">
                        NEXA BANK
                    </h1>

                    <p style="color:#94a3b8;">
                        NEXT GENERATION BANKING
                    </p>

                    <hr style="border:1px solid #29344a;">

                    <h2>Verify Your Email Address</h2>

                    <p>Hello %s,</p>

                    <p>
                        Thank you for joining NEXA BANK.
                        Please verify your email address
                        to complete your account setup.
                    </p>

                    <div style="
                        text-align:center;
                        margin:30px 0;">

                        <a href="%s"
                           style="
                           background:#7c3aed;
                           color:white;
                           padding:15px 25px;
                           border-radius:10px;
                           text-decoration:none;
                           display:inline-block;">

                           Verify Email Address

                        </a>

                    </div>

                    <p style="color:#94a3b8;">
                        This verification link expires
                        in 15 minutes.
                    </p>

                    <p style="color:#94a3b8;">
                        If you did not request this email,
                        you can safely ignore it.
                    </p>

                    <hr style="border:1px solid #29344a;">

                    <p style="color:#a78bfa;">
                        NEXA BANK Security Team
                    </p>

                    <p style="
                        color:#64748b;
                        font-size:12px;">

                        Educational Banking Simulation.
                        Not a real financial institution.

                    </p>

                </div>

            </body>
            </html>
            """.formatted(safeName, safeLink);

        helper.setText(emailContent, true);

        mailSender.send(message);

    }

    // ======================================
    // VERIFY EMAIL TOKEN
    // ======================================

    public synchronized boolean verifyEmail(
            Long userId,
            String token
    ) {

        removeExpiredTokens();

        if (userId == null
                || token == null
                || !token.matches("^[A-Za-z0-9_-]{43}$")) {

            return false;

        }

        VerificationToken storedToken =
                tokens.get(userId);

        if (storedToken == null) {

            return false;

        }

        if (!storedToken.expiresAt()
                .isAfter(Instant.now())) {

            tokens.remove(userId, storedToken);

            return false;

        }

        String receivedHash = hashToken(token);

        boolean validToken = MessageDigest.isEqual(
                storedToken.tokenHash()
                        .getBytes(StandardCharsets.UTF_8),
                receivedHash
                        .getBytes(StandardCharsets.UTF_8)
        );

        if (!validToken) {

            return false;

        }

        Boolean verified = transactionTemplate.execute(
                status -> {

                    User user = userRepository
                            .findById(userId)
                            .orElse(null);

                    if (user == null
                            || !user.isMobileVerified()
                            || !user.isAccountActive()
                            || !storedToken.email().equals(
                                    user.getEmail()
                            )) {

                        return false;

                    }

                    user.setEmailVerified(true);

                    userRepository.save(user);

                    return true;

                }
        );

        if (Boolean.TRUE.equals(verified)) {

            // Consume token after successful commit

            tokens.remove(userId, storedToken);

            logger.info(
                    "Email verification successful."
            );

            return true;

        }

        return false;

    }

    // ======================================
    // CHECK EMAIL VERIFICATION STATUS
    // ======================================

    public boolean isEmailVerified(Long userId) {

        return userRepository.findById(userId)
                .map(User::isEmailVerified)
                .orElse(false);

    }

    // ======================================
    // INVALIDATE VERIFICATION TOKEN
    // ======================================

    public synchronized void invalidateToken(
            Long userId
    ) {

        if (userId != null) {

            tokens.remove(userId);

        }

    }

}

// ==========================================
// END OF EMAIL VERIFICATION SERVICE
// ==========================================

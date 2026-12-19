
package com.nexabank.service;

import jakarta.servlet.http.HttpSession;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class EmailOtpChallengeService {

    private static final String SESSION_KEY =
            "EMAIL_OTP_CHALLENGE";

    private static final int OTP_EXPIRY_SECONDS = 300;

    private static final int RESEND_COOLDOWN_SECONDS = 60;

    private static final int MAX_ATTEMPTS = 5;

    private static final int MAX_SENDS = 3;

    private final EmailOtpService emailOtpService;

    private final byte[] secretKey = new byte[32];

    public EmailOtpChallengeService(
            EmailOtpService emailOtpService) {

        this.emailOtpService = emailOtpService;

        new SecureRandom().nextBytes(secretKey);
    }

    // Normalize email

    private String normalizeEmail(String email) {

        if (email == null) {
            throw new IllegalArgumentException(
                    "Email is required."
            );
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }

    // Secure OTP hashing

    private byte[] hashOtp(
            String email,
            String challengeId,
            String otp) {

        try {

            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(new SecretKeySpec(
                    secretKey,
                    "HmacSHA256"
            ));

            String value =
                    email + "|" + challengeId + "|" + otp;

            return mac.doFinal(
                    value.getBytes(StandardCharsets.UTF_8)
            );

        } catch (Exception e) {

            throw new IllegalStateException(
                    "Unable to process OTP.", e
            );
        }
    }

    // Generate and send OTP

    public String sendOtp(
            String email,
            HttpSession session) {

        String normalizedEmail = normalizeEmail(email);

        if (!emailOtpService.isValidEmail(normalizedEmail)) {

            throw new IllegalArgumentException(
                    "Invalid email address."
            );
        }

        synchronized (session) {

            Challenge previous = getChallenge(session);

            Instant now = Instant.now();

            int sends = 0;
            int attempts = 0;

            if (previous != null) {

                if (now.isBefore(
                        previous.sentAt.plusSeconds(
                                RESEND_COOLDOWN_SECONDS))) {

                    throw new IllegalStateException(
                            "Please wait 60 seconds."
                    );
                }

                if (now.isBefore(previous.windowEndsAt)) {

                    sends = previous.sends;
                    attempts = previous.attempts;

                    if (sends >= MAX_SENDS) {

                        throw new IllegalStateException(
                                "OTP send limit reached."
                        );
                    }

                    if (attempts >= MAX_ATTEMPTS) {

                        throw new IllegalStateException(
                                "OTP attempt limit reached."
                        );
                    }
                }
            }

            String otp = emailOtpService.generateOtp();

            String challengeId =
                    UUID.randomUUID().toString();

            Challenge challenge = new Challenge();

            challenge.email = normalizedEmail;

            challenge.challengeId = challengeId;

            challenge.otpHash = hashOtp(
                    normalizedEmail,
                    challengeId,
                    otp
            );

            challenge.sentAt = now;

            challenge.expiresAt =
                    now.plusSeconds(OTP_EXPIRY_SECONDS);

            challenge.windowEndsAt =
                    previous != null
                    && now.isBefore(previous.windowEndsAt)
                    ? previous.windowEndsAt
                    : now.plusSeconds(900);

            challenge.sends = sends + 1;

            challenge.attempts = attempts;

            session.setAttribute(
                    SESSION_KEY,
                    challenge
            );

            try {

                emailOtpService.sendOtp(
                        normalizedEmail,
                        otp
                );

            } catch (RuntimeException e) {

                challenge.consumed = true;

                throw new IllegalStateException(
                        "Unable to send email OTP."
                );
            }

            return challengeId;
        }
    }

    // Resend OTP

    public String resendOtp(
            String email,
            String challengeId,
            HttpSession session) {

        synchronized (session) {

            Challenge challenge = getChallenge(session);

            if (challenge == null
                    || challenge.consumed
                    || !challenge.email.equals(
                            normalizeEmail(email))
                    || !challenge.challengeId.equals(
                            challengeId)) {

                throw new IllegalStateException(
                        "Invalid OTP challenge."
                );
            }

            return sendOtp(email, session);
        }
    }

    // Verify OTP

    public boolean verifyOtp(
            String email,
            String challengeId,
            String otp,
            HttpSession session) {

        synchronized (session) {

            Challenge challenge = getChallenge(session);

            if (challenge == null
                    || challenge.consumed) {

                return false;
            }

            if (Instant.now().compareTo(
                    challenge.expiresAt) >= 0) {

                return false;
            }

            if (challenge.attempts >= MAX_ATTEMPTS) {

                return false;
            }

            challenge.attempts++;

            if (email == null
                    || !challenge.email.equals(
                            normalizeEmail(email))
                    || !challenge.challengeId.equals(
                            challengeId)) {

                return false;
            }

            if (otp == null
                    || !otp.matches("[0-9]{6}")) {

                return false;
            }

            byte[] submittedHash = hashOtp(
                    challenge.email,
                    challengeId,
                    otp
            );

            boolean verified = MessageDigest.isEqual(
                    challenge.otpHash,
                    submittedHash
            );

            if (verified) {

                challenge.consumed = true;

                challenge.otpHash = null;

                return true;
            }

            return false;
        }
    }

    // Get OTP expiry time

    public long getRemainingSeconds(
            HttpSession session) {

        synchronized (session) {

            Challenge challenge = getChallenge(session);

            if (challenge == null
                    || challenge.consumed) {

                return 0;
            }

            return Math.max(
                    0,
                    challenge.expiresAt.getEpochSecond()
                    - Instant.now().getEpochSecond()
            );
        }
    }

    // Retrieve challenge from session

    private Challenge getChallenge(
            HttpSession session) {

        Object value = session.getAttribute(SESSION_KEY);

        if (value instanceof Challenge challenge) {

            return challenge;
        }

        return null;
    }

    // OTP challenge model

    private static class Challenge {

        private String email;

        private String challengeId;

        private byte[] otpHash;

        private Instant sentAt;

        private Instant expiresAt;

        private Instant windowEndsAt;

        private int attempts;

        private int sends;

        private boolean consumed;
    }
}

package com.nexabank.service;

import java.security.SecureRandom;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailOtpService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(EmailOtpService.class);

    private final SecureRandom secureRandom =
            new SecureRandom();

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String senderEmail;

    public EmailOtpService(JavaMailSender mailSender) {

        this.mailSender = mailSender;

    }

    /* ==========================================
       1. GENERATE SECURE SIX DIGIT OTP
       ========================================== */

    public String generateOtp() {

        int number = secureRandom.nextInt(1000000);

        return String.format(
                Locale.ROOT,
                "%06d",
                number
        );

    }

    /* ==========================================
       2. EMAIL VALIDATION
       ========================================== */

    public boolean isValidEmail(String email) {

        return email != null
                && email.length() <= 254
                && email.matches(
                    "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                );

    }

    /* ==========================================
       3. SEND LOGIN AND REGISTRATION OTP
       ========================================== */

    public void sendOtp(String email, String otp) {

        if (!isValidEmail(email)) {

            throw new IllegalArgumentException(
                    "Invalid email address."
            );

        }

        if (otp == null || !otp.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                    "Invalid OTP format."
            );

        }

        if (!isValidEmail(senderEmail)) {

            LOGGER.error(
                    "EMAIL OTP: Invalid SMTP configuration."
            );

            throw new IllegalStateException(
                    "Email service unavailable."
            );

        }

        try {

            SimpleMailMessage message =
                    new SimpleMailMessage();

            message.setFrom(senderEmail.trim());

            message.setTo(email.trim());

            message.setSubject(
                    "NEXA BANK - Login Verification OTP"
            );

            message.setText(
                    """
                    NEXA BANK
                    DIGITAL BANKING SIMULATION

                    Your verification OTP is:

                    %s

                    This OTP is valid for 5 minutes.

                    Never share your OTP with anyone.

                    If you did not request this OTP,
                    please ignore this email.

                    Regards,
                    NEXA BANK Security Team

                    Educational Banking Simulation.
                    No real money is involved.
                    """.formatted(otp)
            );

            mailSender.send(message);

            LOGGER.info(
                    "EMAIL OTP: SMTP delivery accepted."
            );

        } catch (MailException exception) {

            LOGGER.error(
                    "EMAIL OTP: Delivery failed. Type: {}",
                    exception.getClass().getSimpleName()
            );

            throw new IllegalStateException(
                    "Unable to send verification OTP."
            );

        }

    }

}

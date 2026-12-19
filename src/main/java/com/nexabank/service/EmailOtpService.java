package com.nexabank.service;

import java.security.SecureRandom;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;

import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;

import org.springframework.mail.javamail.JavaMailSender;

import org.springframework.stereotype.Service;

@Service
public class EmailOtpService {

    private static final Logger logger =
            LoggerFactory.getLogger(EmailOtpService.class);

    private final JavaMailSender mailSender;

    private final SecureRandom secureRandom =
            new SecureRandom();

    @Value("${spring.mail.username}")
    private String senderEmail;

    public EmailOtpService(JavaMailSender mailSender) {

        this.mailSender = mailSender;
    }

    // Generate secure 6-digit OTP

    public String generateOtp() {

        int number = secureRandom.nextInt(1000000);

        return String.format(
                Locale.ROOT,
                "%06d",
                number
        );
    }

    // Validate email address

    public boolean isValidEmail(String email) {

        return email != null
                && email.length() <= 254
                && email.matches(
                    "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                );
    }

    // Send real Email OTP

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

            logger.error(
                    "EMAIL OTP FAILED: Invalid SMTP sender configuration."
            );

            throw new IllegalStateException(
                    "Unable to send email OTP."
            );
        }

        SimpleMailMessage message =
                new SimpleMailMessage();

        message.setFrom(senderEmail.trim());

        message.setTo(email.trim());

        message.setSubject(
                "NEXA BANK - Login Verification OTP"
        );

        message.setText(
                "Welcome to NEXA BANK!\n\n"
                + "Your verification OTP is: "
                + otp + "\n\n"
                + "This OTP is valid for 5 minutes.\n"
                + "Do not share this OTP with anyone.\n\n"
                + "If you did not request this OTP, "
                + "please ignore this email.\n\n"
                + "Regards,\n"
                + "NEXA BANK Security Team\n\n"
                + "Educational Banking Simulation"
        );

        try {

            logger.info(
                    "EMAIL OTP: Attempting SMTP delivery."
            );

            mailSender.send(message);

            logger.info(
                    "EMAIL OTP: SMTP delivery accepted successfully."
            );

        } catch (MailAuthenticationException exception) {

            logger.error(
                    "EMAIL OTP FAILED: Gmail SMTP authentication failed."
            );

            logger.error(
                    "Check Gmail address and 16-character App Password."
            );

            throw new IllegalStateException(
                    "Unable to send email OTP."
            );

        } catch (MailSendException exception) {

            logger.error(
                    "EMAIL OTP FAILED: SMTP connection or message delivery failed."
            );

            logExceptionTypes(exception);

            throw new IllegalStateException(
                    "Unable to send email OTP."
            );

        } catch (MailException exception) {

            logger.error(
                    "EMAIL OTP FAILED: Unexpected mail service error."
            );

            logExceptionTypes(exception);

            throw new IllegalStateException(
                    "Unable to send email OTP."
            );

        } catch (RuntimeException exception) {

            logger.error(
                    "EMAIL OTP FAILED: Unexpected application error."
            );

            logExceptionTypes(exception);

            throw new IllegalStateException(
                    "Unable to send email OTP."
            );
        }
    }

    // Log error types without exposing passwords or OTP

    private void logExceptionTypes(Throwable exception) {

        Throwable cause = exception;

        int depth = 0;

        while (cause != null && depth < 10) {

            logger.error(
                    "EMAIL OTP ERROR TYPE: {}",
                    cause.getClass().getName()
            );

            cause = cause.getCause();

            depth++;
        }
    }
}

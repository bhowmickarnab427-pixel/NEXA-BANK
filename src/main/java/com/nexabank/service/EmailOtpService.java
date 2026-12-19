
package com.nexabank.service;

import java.security.SecureRandom;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailOtpService {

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

        return String.format(Locale.ROOT, "%06d", number);
    }

    // Validate email address

    public boolean isValidEmail(String email) {

        return email != null
                && email.length() <= 254
                && email.matches(
                    "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                );
    }

    // Send OTP to email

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

        SimpleMailMessage message =
                new SimpleMailMessage();

        message.setFrom(senderEmail);
        message.setTo(email);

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

        mailSender.send(message);
    }
}

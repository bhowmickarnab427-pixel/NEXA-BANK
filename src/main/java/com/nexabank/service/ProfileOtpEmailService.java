package com.nexabank.service;

import jakarta.mail.internet.MimeMessage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

// ============================================
// NEXA BANK - PROFILE OTP EMAIL SERVICE
// ============================================

@Service
public class ProfileOtpEmailService {

    // ========================================
    // 1. LOGGER
    // ========================================

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                ProfileOtpEmailService.class
            );

    // ========================================
    // 2. DEPENDENCIES
    // ========================================

    private final JavaMailSender mailSender;

    private final EmailOtpService emailOtpService;

    @Value("${spring.mail.username}")
    private String senderEmail;

    // ========================================
    // 3. CONSTRUCTOR
    // ========================================

    public ProfileOtpEmailService(
            JavaMailSender mailSender,
            EmailOtpService emailOtpService
    ) {

        this.mailSender = mailSender;
        this.emailOtpService = emailOtpService;
    }

    // ========================================
    // 4. PROFILE VERIFICATION PURPOSE
    // ========================================

    public enum VerificationPurpose {

        PERSONAL_INFORMATION_UPDATE(
            "Personal Information Update"
        ),

        ADDRESS_UPDATE(
            "Address Update"
        ),

        FULL_NAME_UPDATE(
            "Full Name Update"
        ),

        MOBILE_NUMBER_UPDATE(
            "Mobile Number Update"
        ),

        CURRENT_EMAIL_VERIFICATION(
            "Current Email Verification"
        ),

        NEW_EMAIL_VERIFICATION(
            "New Email Verification"
        );

        private final String displayName;

        VerificationPurpose(String displayName) {

            this.displayName = displayName;
        }

        public String getDisplayName() {

            return displayName;
        }
    }

    // ========================================
    // 5. GENERATE SECURE OTP
    // ========================================

    public String generateOtp() {

        return emailOtpService.generateOtp();
    }

    // ========================================
    // 6. SEND PROFILE VERIFICATION OTP
    // ========================================

    public void sendProfileOtp(

            String email,

            String fullName,

            String otp,

            VerificationPurpose purpose

    ) {

        // ====================================
        // VALIDATE EMAIL
        // ====================================

        if (!emailOtpService.isValidEmail(email)) {

            throw new IllegalArgumentException(
                "Invalid customer email address."
            );
        }

        // ====================================
        // VALIDATE OTP
        // ====================================

        if (otp == null
                || !otp.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                "Invalid OTP format."
            );
        }

        // ====================================
        // VALIDATE PURPOSE
        // ====================================

        if (purpose == null) {

            throw new IllegalArgumentException(
                "Verification purpose is required."
            );
        }

        // ====================================
        // VALIDATE SMTP CONFIGURATION
        // ====================================

        if (!emailOtpService.isValidEmail(
                senderEmail
        )) {

            LOGGER.error(
                "PROFILE OTP: Invalid SMTP configuration."
            );

            throw new IllegalStateException(
                "Email service unavailable."
            );
        }

        String customerName =
                fullName == null
                || fullName.isBlank()
                ? "Customer"
                : fullName.trim();

        if (customerName.length() > 100) {

            throw new IllegalArgumentException(
                "Invalid customer name."
            );
        }

        try {

            MimeMessage message =
                    mailSender.createMimeMessage();

            MimeMessageHelper helper =
                    new MimeMessageHelper(

                        message,

                        false,

                        StandardCharsets.UTF_8.name()
                    );

            helper.setFrom(
                senderEmail.trim(),
                "NEXA BANK"
            );

            helper.setTo(email.trim());

            helper.setSubject(
                "NEXA BANK - "
                + purpose.getDisplayName()
                + " OTP"
            );

            helper.setText(

                buildEmailTemplate(
                    customerName,
                    otp,
                    purpose
                ),

                true
            );

            mailSender.send(message);

            LOGGER.info(
                "PROFILE OTP: SMTP delivery accepted."
            );

        } catch (Exception exception) {

            LOGGER.warn(

                "PROFILE OTP: Delivery failed. Type: {}",

                exception.getClass().getSimpleName()
            );

            throw new IllegalStateException(
                "Unable to send profile verification OTP."
            );
        }
    }

    // ========================================
    // 7. PROFESSIONAL HTML EMAIL TEMPLATE
    // ========================================

    private String buildEmailTemplate(

            String fullName,

            String otp,

            VerificationPurpose purpose

    ) {

        return """

        <!DOCTYPE html>

        <html lang="en">

        <head>

            <meta charset="UTF-8">

            <meta name="viewport"
                  content="width=device-width,
                  initial-scale=1.0">

        </head>

        <body style="
            margin:0;
            padding:20px;
            background:#f3f4f6;
            font-family:Arial,sans-serif;
            color:#1f2937;
        ">

        <div style="
            max-width:600px;
            margin:auto;
            background:#ffffff;
            border-radius:16px;
            overflow:hidden;
            border:1px solid #e5e7eb;
        ">

            <!-- BANK HEADER -->

            <div style="
                background:#2d1c56;
                padding:32px 20px;
                text-align:center;
                color:#ffffff;
            ">

                <h1 style="
                    margin:0;
                    font-size:30px;
                    letter-spacing:2px;
                ">
                    NEXA BANK
                </h1>

                <p style="
                    margin:10px 0 0;
                    color:#ddd6fe;
                    font-size:13px;
                ">
                    DIGITAL BANKING SIMULATION
                </p>

            </div>

            <!-- EMAIL CONTENT -->

            <div style="padding:30px;">

                <h2 style="
                    margin-top:0;
                    color:#2d1c56;
                ">
                    Profile Security Verification
                </h2>

                <p>
                    Dear <strong>%s</strong>,
                </p>

                <p style="line-height:1.7;">

                    We received a request to update
                    information associated with your
                    NEXA BANK profile.

                </p>

                <!-- VERIFICATION PURPOSE -->

                <div style="
                    background:#f5f3ff;
                    padding:18px;
                    border-radius:10px;
                    margin:24px 0;
                ">

                    <p style="
                        margin:0;
                        color:#6b7280;
                        font-size:13px;
                    ">
                        Verification Purpose
                    </p>

                    <p style="
                        margin:8px 0 0;
                        color:#4c1d95;
                        font-size:17px;
                        font-weight:bold;
                    ">
                        %s
                    </p>

                </div>

                <p style="text-align:center;">

                    Your One-Time Password is

                </p>

                <!-- OTP BOX -->

                <div style="
                    background:#ede9fe;
                    border:2px dashed #7c3aed;
                    border-radius:12px;
                    padding:24px 10px;
                    text-align:center;
                    margin:20px 0;
                ">

                    <span style="
                        font-size:36px;
                        font-weight:bold;
                        letter-spacing:8px;
                        color:#4c1d95;
                    ">
                        %s
                    </span>

                </div>

                <p style="
                    text-align:center;
                    color:#6b7280;
                    font-size:14px;
                ">

                    This OTP is valid for
                    <strong>5 minutes.</strong>

                </p>

                <!-- SECURITY WARNING -->

                <div style="
                    background:#fff7ed;
                    border-left:4px solid #ea580c;
                    padding:18px;
                    margin-top:25px;
                    border-radius:6px;
                ">

                    <strong style="color:#9a3412;">
                        Important Security Notice
                    </strong>

                    <ul style="
                        padding-left:20px;
                        line-height:1.8;
                        font-size:14px;
                    ">

                        <li>
                            Never share your OTP
                            with anyone.
                        </li>

                        <li>
                            NEXA BANK will never ask
                            for your OTP.
                        </li>

                        <li>
                            If you did not request
                            this change, do not use
                            this OTP.
                        </li>

                    </ul>

                </div>

                <p style="
                    margin-top:28px;
                    line-height:1.7;
                ">

                    Regards,<br>

                    <strong>
                        NEXA BANK Security Team
                    </strong>

                </p>

            </div>

            <!-- FOOTER -->

            <div style="
                background:#f9fafb;
                padding:24px;
                text-align:center;
                border-top:1px solid #e5e7eb;
            ">

                <p style="
                    color:#6b7280;
                    font-size:12px;
                    line-height:1.7;
                ">

                    This is an automated security email.
                    Please do not reply.

                </p>

                <p style="
                    color:#6b7280;
                    font-size:12px;
                ">

                    Educational Banking Simulation.
                    No real money is involved.

                </p>

                <strong style="
                    color:#4c1d95;
                    font-size:13px;
                ">

                    NEXA BANK

                </strong>

            </div>

        </div>

        </body>

        </html>

        """.formatted(

            escapeHtml(fullName),

            escapeHtml(purpose.getDisplayName()),

            escapeHtml(otp)
        );
    }

    // ========================================
    // 8. HTML INJECTION PROTECTION
    // ========================================

    private String escapeHtml(String value) {

        if (value == null) {
            return "";
        }

        return value

                .replace("&", "&amp;")

                .replace("<", "&lt;")

                .replace(">", "&gt;")

                .replace("\"", "&quot;")

                .replace("'", "&#39;");
    }

}

// ============================================
// END OF PROFILE OTP EMAIL SERVICE
// ============================================

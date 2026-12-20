package com.nexabank.service;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;

import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

@Service
public class StatementOtpService {

    /* ==========================================
       1. CONFIGURATION
    ========================================== */

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    StatementOtpService.class
            );

    private static final String BANK_NAME =
            "NEXA BANK";

    private static final String EMAIL_SUBJECT =
            "NEXA BANK - Bank Statement Security OTP";

    private static final int OTP_VALIDITY_MINUTES = 5;

    private final JavaMailSender mailSender;

    private final EmailOtpService emailOtpService;

    @Value("${spring.mail.username}")
    private String senderEmail;

    /* ==========================================
       2. CONSTRUCTOR
    ========================================== */

    public StatementOtpService(

            JavaMailSender mailSender,

            EmailOtpService emailOtpService

    ) {

        this.mailSender = mailSender;

        this.emailOtpService = emailOtpService;

    }

    /* ==========================================
       3. GENERATE SECURE STATEMENT OTP
    ========================================== */

    String generateOtp() {

        return emailOtpService.generateOtp();

    }

    /* ==========================================
       4. SEND STATEMENT VERIFICATION OTP

       Package-private method.

       Must only be called by the statement
       security service after authentication,
       account ownership and rate-limit checks.

    ========================================== */

    void sendStatementOtp(

            String customerEmail,

            String customerName,

            String maskedAccountNumber,

            String otp

    ) {

        validateRequest(

                customerEmail,

                customerName,

                maskedAccountNumber,

                otp

        );

        try {

            MimeMessage message =
                    mailSender.createMimeMessage();

            MimeMessageHelper helper =
                    new MimeMessageHelper(

                            message,

                            MimeMessageHelper
                                    .MULTIPART_MODE_MIXED_RELATED,

                            StandardCharsets.UTF_8.name()

                    );

            helper.setFrom(
                    senderEmail.trim(),
                    BANK_NAME
            );

            helper.setTo(
                    customerEmail.trim()
            );

            helper.setSubject(
                    EMAIL_SUBJECT
            );

            String plainText =
                    buildPlainText(

                            customerName,

                            maskedAccountNumber,

                            otp

                    );

            String html =
                    buildHtmlEmail(

                            customerName,

                            maskedAccountNumber,

                            otp

                    );

            helper.setText(
                    plainText,
                    html
            );

            LOGGER.info(
                    "STATEMENT OTP: Attempting SMTP delivery."
            );

            mailSender.send(message);

            LOGGER.info(
                    "STATEMENT OTP: SMTP delivery accepted."
            );

        } catch (MailAuthenticationException exception) {

            LOGGER.error(
                    "STATEMENT OTP: SMTP authentication failed."
            );

            throw new IllegalStateException(
                    "Unable to send statement verification OTP."
            );

        } catch (MailException exception) {

            LOGGER.error(

                    "STATEMENT OTP: Mail service failed. Type: {}",

                    exception.getClass().getSimpleName()

            );

            throw new IllegalStateException(
                    "Unable to send statement verification OTP."
            );

        } catch (MessagingException |
                 java.io.UnsupportedEncodingException exception) {

            LOGGER.error(

                    "STATEMENT OTP: Email preparation failed. Type: {}",

                    exception.getClass().getSimpleName()

            );

            throw new IllegalStateException(
                    "Unable to prepare statement verification email."
            );

        } catch (RuntimeException exception) {

            LOGGER.error(

                    "STATEMENT OTP: Unexpected error. Type: {}",

                    exception.getClass().getSimpleName()

            );

            throw new IllegalStateException(
                    "Unable to send statement verification OTP."
            );

        }

    }

    /* ==========================================
       5. REQUEST VALIDATION
    ========================================== */

    private void validateRequest(

            String customerEmail,

            String customerName,

            String maskedAccountNumber,

            String otp

    ) {

        if (!emailOtpService.isValidEmail(
                customerEmail
        )) {

            throw new IllegalArgumentException(
                    "Invalid customer email address."
            );

        }

        if (customerName == null ||
                customerName.isBlank() ||
                customerName.length() > 255) {

            throw new IllegalArgumentException(
                    "Invalid customer name."
            );

        }

        if (customerName.codePoints().anyMatch(
                Character::isISOControl
        )) {

            throw new IllegalArgumentException(
                    "Invalid customer name."
            );

        }

        if (maskedAccountNumber == null ||
                !maskedAccountNumber.matches(
                        "^XXXX XXXX \\d{4}$"
                )) {

            throw new IllegalArgumentException(
                    "Invalid masked account number."
            );

        }

        if (otp == null ||
                !otp.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                    "Invalid statement OTP format."
            );

        }

        if (!emailOtpService.isValidEmail(
                senderEmail
        )) {

            LOGGER.error(
                    "STATEMENT OTP: Invalid SMTP configuration."
            );

            throw new IllegalStateException(
                    "Statement email service unavailable."
            );

        }

    }

    /* ==========================================
       6. PLAIN TEXT EMAIL
    ========================================== */

    private String buildPlainText(

            String customerName,

            String maskedAccountNumber,

            String otp

    ) {

        return """
                NEXA BANK
                DIGITAL BANKING SIMULATION

                Dear %s,

                We received a request to send your
                bank account statement by email.

                Account Number: %s

                Your Bank Statement Verification OTP is:

                %s

                This OTP is valid for %d minutes.

                This OTP is only for bank statement
                email authorization.

                It cannot be used for login,
                money transfers or other transactions.

                Never share your OTP with anyone.

                NEXA BANK will never ask you to disclose
                your OTP over a phone call or email.

                If you did not request this statement,
                do not enter this OTP.

                Review your account activity and
                contact support if necessary.

                Regards,
                NEXA BANK Security Team

                This is an automated security email.

                Educational Banking Simulation.
                No real money is involved.
                """.formatted(

                customerName,

                maskedAccountNumber,

                otp,

                OTP_VALIDITY_MINUTES

        );

    }

    /* ==========================================
       7. PREMIUM HTML EMAIL
    ========================================== */

    private String buildHtmlEmail(

            String customerName,

            String maskedAccountNumber,

            String otp

    ) {

        String safeName =
                escapeHtml(customerName);

        String safeAccount =
                escapeHtml(maskedAccountNumber);

        String safeOtp =
                escapeHtml(otp);

        return """
                <!DOCTYPE html>
                <html lang="en">

                <head>

                    <meta charset="UTF-8">

                    <meta name="viewport"
                          content="width=device-width,
                          initial-scale=1.0">

                    <title>
                        NEXA BANK Security Verification
                    </title>

                </head>

                <body style="
                    margin:0;
                    padding:0;
                    background:#eef2f7;
                    font-family:Arial,Helvetica,sans-serif;
                    color:#1e293b;
                ">

                    <table role="presentation"
                           width="100%%"
                           cellspacing="0"
                           cellpadding="0">

                        <tr>

                            <td align="center"
                                style="padding:25px 10px;">

                                <table role="presentation"
                                       width="100%%"
                                       cellspacing="0"
                                       cellpadding="0"
                                       style="
                                           max-width:600px;
                                           background:#ffffff;
                                           border-radius:16px;
                                           overflow:hidden;
                                       ">

                                    <tr>

                                        <td style="
                                            background:#2d1c56;
                                            padding:30px;
                                            color:#ffffff;
                                        ">

                                            <div style="
                                                font-size:28px;
                                                font-weight:bold;
                                                letter-spacing:1px;
                                            ">

                                                NEXA BANK

                                            </div>

                                            <div style="
                                                font-size:11px;
                                                margin-top:8px;
                                                color:#ddd6fe;
                                            ">

                                                DIGITAL BANKING SIMULATION

                                            </div>

                                        </td>

                                    </tr>

                                    <tr>

                                        <td style="padding:30px;">

                                            <div style="
                                                display:inline-block;
                                                background:#ede9fe;
                                                color:#6d28d9;
                                                padding:8px 12px;
                                                border-radius:20px;
                                                font-size:12px;
                                                font-weight:bold;
                                            ">

                                                SECURITY VERIFICATION

                                            </div>

                                            <h1 style="
                                                color:#2d1c56;
                                                font-size:24px;
                                                margin-top:20px;
                                            ">

                                                Bank Statement Verification

                                            </h1>

                                            <p style="
                                                font-size:15px;
                                                line-height:1.7;
                                            ">

                                                Dear <strong>%s</strong>,

                                            </p>

                                            <p style="
                                                font-size:14px;
                                                line-height:1.8;
                                                color:#475569;
                                            ">

                                                We received a request to
                                                send your bank statement
                                                to your registered email.

                                                Please verify this request
                                                using the OTP below.

                                            </p>

                                            <div style="
                                                padding:16px;
                                                background:#f8fafc;
                                                border:1px solid #e2e8f0;
                                                border-radius:10px;
                                                margin-top:20px;
                                            ">

                                                <div style="
                                                    font-size:12px;
                                                    color:#64748b;
                                                ">

                                                    Account Number

                                                </div>

                                                <div style="
                                                    margin-top:8px;
                                                    font-size:17px;
                                                    font-weight:bold;
                                                ">

                                                    %s

                                                </div>

                                            </div>

                                            <div style="
                                                margin-top:24px;
                                                padding:25px 12px;
                                                text-align:center;
                                                background:#f3e8ff;
                                                border:1px solid #ddd6fe;
                                                border-radius:12px;
                                            ">

                                                <div style="
                                                    font-size:12px;
                                                    color:#6d28d9;
                                                    font-weight:bold;
                                                ">

                                                    YOUR VERIFICATION OTP

                                                </div>

                                                <div style="
                                                    font-size:36px;
                                                    font-weight:bold;
                                                    letter-spacing:8px;
                                                    color:#2d1c56;
                                                    margin:20px 0;
                                                ">

                                                    %s

                                                </div>

                                                <div style="
                                                    font-size:13px;
                                                    color:#64748b;
                                                ">

                                                    Valid for %d minutes

                                                </div>

                                            </div>

                                            <div style="
                                                margin-top:24px;
                                                padding:18px;
                                                background:#fffbeb;
                                                border:1px solid #fde68a;
                                                border-radius:10px;
                                            ">

                                                <strong style="
                                                    color:#92400e;
                                                ">

                                                    Important Security Notice

                                                </strong>

                                                <p style="
                                                    font-size:13px;
                                                    color:#78350f;
                                                    line-height:1.8;
                                                ">

                                                    This OTP is only for
                                                    bank statement email
                                                    authorization.

                                                    <br><br>

                                                    Never share your OTP
                                                    with anyone.

                                                    <br><br>

                                                    If you did not request
                                                    this statement, do not
                                                    enter this OTP.

                                                </p>

                                            </div>

                                            <p style="
                                                margin-top:25px;
                                                font-size:14px;
                                                line-height:1.8;
                                            ">

                                                Regards,

                                                <br>

                                                <strong>

                                                    NEXA BANK Security Team

                                                </strong>

                                            </p>

                                        </td>

                                    </tr>

                                    <tr>

                                        <td style="
                                            background:#f1f5f9;
                                            padding:22px;
                                            text-align:center;
                                            font-size:11px;
                                            color:#64748b;
                                            line-height:1.8;
                                        ">

                                            This is an automated
                                            security email.

                                            <br>

                                            Educational Banking Simulation.

                                            <br>

                                            No real money is involved.

                                        </td>

                                    </tr>

                                </table>

                            </td>

                        </tr>

                    </table>

                </body>

                </html>
                """.formatted(

                safeName,

                safeAccount,

                safeOtp,

                OTP_VALIDITY_MINUTES

        );

    }

    /* ==========================================
       8. HTML INJECTION PREVENTION
    ========================================== */

    private String escapeHtml(String value) {

        return HtmlUtils.htmlEscape(

                value == null ? "" : value,

                StandardCharsets.UTF_8.name()

        );

    }

}

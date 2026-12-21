package com.nexabank.service;

import com.nexabank.event.EmailChangedEvent;

import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.InternetAddress;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

// ============================================
// NEXA BANK - EMAIL CHANGE NOTIFICATION SERVICE
// EDUCATIONAL BANKING SIMULATION
// ============================================

@Service
public class EmailChangeNotificationService {

    // ========================================
    // 1. CONFIGURATION
    // ========================================

    private static final ZoneId IST =
            ZoneId.of("Asia/Kolkata");

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(
                "dd MMM yyyy, hh:mm:ss a",
                Locale.ENGLISH
            ).withZone(IST);

    // ========================================
    // 2. DEPENDENCIES
    // ========================================

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    // ========================================
    // 3. CONSTRUCTOR
    // ========================================

    public EmailChangeNotificationService(
            JavaMailSender mailSender
    ) {

        this.mailSender = mailSender;
    }

    // ========================================
    // 4. SEND OLD EMAIL SECURITY ALERT
    // ========================================

    public void sendOldEmailAlert(
            EmailChangedEvent event
    ) throws Exception {

        Objects.requireNonNull(event);

        sendNotification(

            event,

            event.oldEmail(),

            true
        );
    }

    // ========================================
    // 5. SEND NEW EMAIL CONFIRMATION
    // ========================================

    public void sendNewEmailConfirmation(
            EmailChangedEvent event
    ) throws Exception {

        Objects.requireNonNull(event);

        sendNotification(

            event,

            event.newEmail(),

            false
        );
    }

    // ========================================
    // 6. SECURE EMAIL DELIVERY
    // ========================================

    private void sendNotification(

            EmailChangedEvent event,

            String recipientEmail,

            boolean oldEmailAlert

    ) throws Exception {

        if (fromEmail == null
                || fromEmail.isBlank()) {

            throw new IllegalStateException(
                "Email service is unavailable."
            );
        }

        InternetAddress sender =
                new InternetAddress(
                    fromEmail.trim(),
                    true
                );

        sender.validate();

        InternetAddress recipient =
                new InternetAddress(
                    recipientEmail,
                    true
                );

        recipient.validate();

        MimeMessage message =
                mailSender.createMimeMessage();

        MimeMessageHelper helper =
                new MimeMessageHelper(

                    message,

                    false,

                    "UTF-8"
                );

        helper.setFrom(

            sender.getAddress(),

            "NEXA BANK"
        );

        helper.setTo(recipient);

        helper.setSubject(

            oldEmailAlert

                ? "NEXA BANK - Important Email Change Security Alert"

                : "NEXA BANK - Email Change Successful"
        );

        helper.setText(

            buildEmailTemplate(
                event,
                oldEmailAlert
            ),

            true
        );

        mailSender.send(message);
    }

    // ========================================
    // 7. PROFESSIONAL HTML EMAIL TEMPLATE
    // ========================================

    private String buildEmailTemplate(

            EmailChangedEvent event,

            boolean oldEmailAlert

    ) {

        String heading = oldEmailAlert

                ? "Registered Email Changed"

                : "Email Change Successful";

        String statusColor = oldEmailAlert

                ? "#b45309"

                : "#15803d";

        String statusBackground = oldEmailAlert

                ? "#fff7ed"

                : "#f0fdf4";

        String status = oldEmailAlert

                ? "SECURITY ALERT"

                : "VERIFIED SUCCESSFULLY";

        String description = oldEmailAlert

                ? """
                  Your registered NEXA BANK email address
                  has been changed after successful
                  verification of both email addresses.
                  """

                : """
                  Your new email address has been
                  successfully verified and registered
                  with your NEXA BANK customer account.
                  """;

        String securityMessage = oldEmailAlert

                ? """
                  Your previous email address has been
                  permanently retired and can no longer
                  be used to access or register a NEXA BANK
                  account.
                  """

                : """
                  Please login again using your new
                  registered email address. Your previous
                  login sessions are no longer authorized.
                  """;

        String dateTime =
                DATE_FORMAT.format(
                    event.changedAt()
                ) + " IST";

        // Avoid disclosing the customer's name
        // to a retired email address.

        String customerName = oldEmailAlert

                ? "Customer"

                : escapeHtml(event.fullName());

        return """

        <!DOCTYPE html>

        <html lang="en">

        <head>

            <meta charset="UTF-8">

            <meta name="viewport"
                  content="width=device-width,
                  initial-scale=1.0">

            <title>NEXA BANK Security Notification</title>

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
            border:1px solid #e5e7eb;
            border-radius:16px;
            overflow:hidden;
        ">

            <!-- NEXA BANK HEADER -->

            <div style="
                background:#2d1c56;
                padding:35px 20px;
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
                    margin:12px 0 0;
                    color:#ddd6fe;
                    font-size:13px;
                    letter-spacing:1px;
                ">
                    DIGITAL BANKING SIMULATION
                </p>

            </div>

            <!-- MAIN CONTENT -->

            <div style="padding:30px;">

                <h2 style="
                    color:#2d1c56;
                    margin-top:0;
                ">
                    %s
                </h2>

                <p>
                    Dear <strong>%s</strong>,
                </p>

                <p style="line-height:1.8;">
                    %s
                </p>

                <!-- SECURITY STATUS -->

                <div style="
                    background:%s;
                    border:1px solid %s;
                    border-radius:12px;
                    padding:24px;
                    margin:25px 0;
                    text-align:center;
                ">

                    <p style="
                        margin:0;
                        font-size:13px;
                        color:#6b7280;
                    ">
                        Email Change Status
                    </p>

                    <h2 style="
                        color:%s;
                        margin:12px 0;
                        font-size:22px;
                    ">
                        %s
                    </h2>

                    <p style="
                        color:#374151;
                        margin-bottom:0;
                        font-size:14px;
                    ">
                        Both email addresses verified
                    </p>

                </div>

                <!-- EMAIL CHANGE DETAILS -->

                <h3 style="color:#2d1c56;">
                    Security Event Details
                </h3>

                <table style="
                    width:100%%;
                    border-collapse:collapse;
                    font-size:14px;
                ">

                    %s

                </table>

                <!-- ACCOUNT SECURITY -->

                <div style="
                    background:#f5f3ff;
                    border-left:4px solid #7c3aed;
                    border-radius:8px;
                    padding:18px;
                    margin-top:25px;
                ">

                    <strong style="color:#4c1d95;">
                        Account Security Update
                    </strong>

                    <p style="
                        line-height:1.7;
                        font-size:14px;
                    ">
                        %s
                    </p>

                    <ul style="
                        padding-left:20px;
                        line-height:1.8;
                        font-size:14px;
                    ">

                        <li>
                            Previous login authorizations
                            have been revoked.
                        </li>

                        <li>
                            Fresh login is required.
                        </li>

                        <li>
                            Your banking accounts and
                            transaction history remain
                            unchanged by this email update.
                        </li>

                    </ul>

                </div>

                <!-- IMPORTANT WARNING -->

                <div style="
                    background:#fff7ed;
                    border-left:4px solid #ea580c;
                    border-radius:8px;
                    padding:18px;
                    margin-top:25px;
                ">

                    <strong style="color:#9a3412;">
                        Important Security Notice
                    </strong>

                    <p style="
                        font-size:14px;
                        line-height:1.7;
                    ">

                        If you did not authorize this
                        email change, contact the
                        application administrator
                        immediately.

                    </p>

                    <p style="
                        font-size:14px;
                        line-height:1.7;
                        margin-bottom:0;
                    ">

                        Never share your OTP, password,
                        or account credentials with anyone.

                    </p>

                </div>

                <p style="
                    margin-top:30px;
                    line-height:1.7;
                ">

                    Regards,<br>

                    <strong>
                        NEXA BANK Security Team
                    </strong>

                </p>

            </div>

            <!-- EMAIL FOOTER -->

            <div style="
                background:#2d1c56;
                padding:25px;
                text-align:center;
                color:#ddd6fe;
                font-size:12px;
                line-height:1.8;
            ">

                <p style="margin-top:0;">

                    This is an automated security
                    notification.<br>

                    Please do not reply to this email.

                </p>

                <p>

                    NEXA BANK is an educational
                    banking simulation.<br>

                    No real money is involved.

                </p>

                <strong style="
                    color:#ffffff;
                    letter-spacing:1px;
                ">
                    NEXA BANK
                </strong>

            </div>

        </div>

        </body>

        </html>

        """.formatted(

            heading,

            customerName,

            description,

            statusBackground,

            statusColor,

            statusColor,

            status,

            buildDetails(event),

            securityMessage
        );
    }

    // ========================================
    // 8. BUILD EMAIL CHANGE DETAILS
    // ========================================

    private String buildDetails(
            EmailChangedEvent event
    ) {

        String dateTime =
                DATE_FORMAT.format(
                    event.changedAt()
                ) + " IST";

        return detailRow(

                    "Security Event",

                    "Registered Email Change"
                )

                + detailRow(

                    "Previous Email",

                    event.maskedOldEmail()
                )

                + detailRow(

                    "New Email",

                    event.maskedNewEmail()
                )

                + detailRow(

                    "Previous Email Status",

                    "PERMANENTLY RETIRED"
                )

                + detailRow(

                    "New Email Status",

                    "ACTIVE AND VERIFIED"
                )

                + detailRow(

                    "Verification Method",

                    "Dual Email OTP"
                )

                + detailRow(

                    "Date & Time",

                    dateTime
                )

                + detailRow(

                    "Previous Sessions",

                    "AUTHORIZATION REVOKED"
                )

                + detailRow(

                    "Status",

                    "COMPLETED"
                );
    }

    // ========================================
    // 9. EMAIL DETAILS TABLE ROW
    // ========================================

    private String detailRow(

            String label,

            String value

    ) {

        return """

            <tr>

                <td style="
                    padding:13px 5px;
                    color:#6b7280;
                    border-bottom:1px solid #e5e7eb;
                    vertical-align:top;
                ">
                    %s
                </td>

                <td style="
                    padding:13px 5px;
                    color:#1f2937;
                    font-weight:bold;
                    text-align:right;
                    border-bottom:1px solid #e5e7eb;
                    overflow-wrap:anywhere;
                    word-break:break-word;
                ">
                    %s
                </td>

            </tr>

            """.formatted(

                escapeHtml(label),

                escapeHtml(value)
            );
    }

    // ========================================
    // 10. HTML INJECTION PROTECTION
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
// END OF NEXA BANK EMAIL CHANGE NOTIFICATION
// ============================================

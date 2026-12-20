package com.nexabank.service;

import com.nexabank.event.TransferCompletedEvent;
import com.nexabank.event.TransferCompletedEvent.Party;

import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.InternetAddress;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.ZoneOffset;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

@Service
public class TransferNotificationEmailService {

    // ==========================================
    // 1. DEPENDENCIES
    // ==========================================

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    public TransferNotificationEmailService(
            JavaMailSender mailSender
    ) {
        this.mailSender = mailSender;
    }

    // ==========================================
    // 2. SENDER DEBIT EMAIL
    // ==========================================

    public void sendDebitEmail(
            TransferCompletedEvent event
    ) throws Exception {

        Objects.requireNonNull(event);

        sendNotification(
                event,
                event.sender(),
                true
        );
    }

    // ==========================================
    // 3. RECEIVER CREDIT EMAIL
    // ==========================================

    public void sendCreditEmail(
            TransferCompletedEvent event
    ) throws Exception {

        Objects.requireNonNull(event);

        sendNotification(
                event,
                event.receiver(),
                false
        );
    }

    // ==========================================
    // 4. SEND SECURE HTML EMAIL
    // ==========================================

    private void sendNotification(
            TransferCompletedEvent event,
            Party party,
            boolean debit
    ) throws Exception {

        InternetAddress recipient =
                new InternetAddress(party.email(), true);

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
                fromEmail,
                "NEXA BANK"
        );

        helper.setTo(recipient);

        helper.setSubject(
                debit
                        ? "NEXA BANK - Money Debited Successfully"
                        : "NEXA BANK - Money Credited Successfully"
        );

        helper.setText(
                buildEmail(event, party, debit),
                true
        );

        mailSender.send(message);
    }

    // ==========================================
    // 5. PROFESSIONAL EMAIL TEMPLATE
    // ==========================================

    private String buildEmail(
            TransferCompletedEvent event,
            Party party,
            boolean debit
    ) {

        String heading = debit
                ? "Money Debited"
                : "Money Credited";

        String color = debit
                ? "#dc2626"
                : "#16a34a";

        String amount = (debit ? "-" : "+")
                + formatMoney(event.amount());

        String customerName =
                escapeHtml(party.fullName());

        String accountNumber =
                escapeHtml(party.maskedAccountNumber());

        String accountType =
                escapeHtml(party.accountType());

        String transferType =
                "OWN_ACCOUNT".equals(event.transferType())
                        ? "Own Account Transfer"
                        : "Customer Transfer";

        String previousBalance =
                formatMoney(party.previousBalance());

        String updatedBalance =
                formatMoney(party.updatedBalance());

        String transferReference =
                escapeHtml(event.transferReference());

        String transactionReference =
                escapeHtml(party.transactionReference());

        String dateTime =
                event.createdAt()
                        .atOffset(ZoneOffset.UTC)
                        .atZoneSameInstant(
                                ZoneId.of("Asia/Kolkata")
                        )
                        .format(
                                DateTimeFormatter.ofPattern(
                                        "dd MMM yyyy, hh:mm a",
                                        Locale.ENGLISH
                                )
                        ) + " IST";

        String notificationText = debit
                ? "Your account has been successfully debited."
                : "Your account has been successfully credited.";

        return """
                <!DOCTYPE html>
                <html lang="en">

                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport"
                          content="width=device-width, initial-scale=1">
                    <title>NEXA BANK Notification</title>
                </head>

                <body style="
                    margin:0;
                    padding:20px;
                    background:#f1f5f9;
                    font-family:Arial,sans-serif;
                    color:#1e293b;
                ">

                <div style="
                    max-width:600px;
                    margin:auto;
                    background:#ffffff;
                    border-radius:16px;
                    overflow:hidden;
                    border:1px solid #e2e8f0;
                ">

                    <div style="
                        background:#111b35;
                        color:#ffffff;
                        padding:30px;
                        text-align:center;
                    ">

                        <h1 style="margin:0;">
                            NEXA BANK
                        </h1>

                        <p style="
                            color:#c4b5fd;
                            margin-bottom:0;
                        ">
                            Secure Digital Banking
                        </p>

                    </div>

                    <div style="padding:30px;">

                        <p>Dear %s,</p>

                        <p>%s</p>

                        <div style="
                            background:#f8fafc;
                            padding:25px;
                            border-radius:12px;
                            text-align:center;
                            border:1px solid #e2e8f0;
                        ">

                            <p style="
                                color:#64748b;
                                font-size:15px;
                            ">
                                %s
                            </p>

                            <h1 style="
                                color:%s;
                                margin:12px 0;
                            ">
                                %s
                            </h1>

                            <p style="
                                color:#16a34a;
                                font-weight:bold;
                            ">
                                Transaction Successful
                            </p>

                        </div>

                        <h3>Transaction Details</h3>

                        <table style="
                            width:100%%;
                            border-collapse:collapse;
                            font-size:14px;
                        ">

                            %s

                        </table>

                        <div style="
                            margin-top:25px;
                            padding:16px;
                            background:#fff7ed;
                            border-left:4px solid #f59e0b;
                            border-radius:6px;
                        ">

                            <strong>Security Reminder</strong>

                            <p style="
                                font-size:13px;
                                line-height:1.6;
                            ">
                                Never share your OTP, password
                                or account credentials with anyone.
                                If you do not recognize this
                                transaction, contact the application
                                administrator.
                            </p>

                        </div>

                        <p style="
                            margin-top:25px;
                            line-height:1.6;
                        ">
                            Thank you for using NEXA BANK.
                            <br>
                            NEXA BANK Digital Banking Team
                        </p>

                    </div>

                    <div style="
                        background:#111b35;
                        color:#cbd5e1;
                        padding:22px;
                        text-align:center;
                        font-size:12px;
                        line-height:1.7;
                    ">

                        This is an automated notification.
                        <br>
                        Please do not reply to this email.
                        <br><br>

                        NEXA BANK is an educational banking
                        simulation. No real money is transferred.

                    </div>

                </div>

                </body>
                </html>
                """.formatted(

                customerName,
                notificationText,
                heading,
                color,
                amount,

                detailRow("Account Number", accountNumber)

                + detailRow("Account Type", accountType)

                + detailRow("Transfer Type", transferType)

                + detailRow("Transfer Amount",
                            formatMoney(event.amount()))

                + detailRow("Previous Balance",
                            previousBalance)

                + detailRow("Updated Balance",
                            updatedBalance)

                + detailRow("Transfer Reference",
                            transferReference)

                + detailRow("Transaction Reference",
                            transactionReference)

                + detailRow("Date & Time",
                            escapeHtml(dateTime))

                + detailRow("Currency", "INR")

                + detailRow("Status", "COMPLETED")
        );
    }

    // ==========================================
    // 6. EMAIL TABLE ROW
    // ==========================================

    private String detailRow(
            String label,
            String value
    ) {

        return """
                <tr>
                    <td style="
                        padding:12px 5px;
                        color:#64748b;
                        border-bottom:1px solid #e2e8f0;
                        vertical-align:top;
                    ">
                        %s
                    </td>

                    <td style="
                        padding:12px 5px;
                        color:#1e293b;
                        font-weight:bold;
                        text-align:right;
                        border-bottom:1px solid #e2e8f0;
                        overflow-wrap:anywhere;
                        word-break:break-word;
                    ">
                        %s
                    </td>
                </tr>
                """.formatted(label, value);
    }

    // ==========================================
    // 7. INDIAN CURRENCY FORMAT
    // ==========================================

    private String formatMoney(
            BigDecimal amount
    ) {

        NumberFormat formatter =
                NumberFormat.getCurrencyInstance(
                        Locale.forLanguageTag("en-IN")
                );

        formatter.setMinimumFractionDigits(2);
        formatter.setMaximumFractionDigits(2);

        return formatter.format(amount);
    }

    // ==========================================
    // 8. HTML INJECTION PROTECTION
    // ==========================================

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

    // ==========================================
    // END OF TRANSFER EMAIL SERVICE
    // ==========================================
}

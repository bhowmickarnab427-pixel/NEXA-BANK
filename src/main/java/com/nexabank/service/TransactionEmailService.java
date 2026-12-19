package com.nexabank.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;

import java.text.NumberFormat;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import java.util.Locale;


/* ==========================================
   NEXA BANK - TRANSACTION EMAIL SERVICE
========================================== */

@Service
public class TransactionEmailService {

    private static final Logger logger =
            LoggerFactory.getLogger(
                    TransactionEmailService.class
            );

    private final JavaMailSender mailSender;

    private final String senderEmail;

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd MMM yyyy, hh:mm a",
                    Locale.ENGLISH
            );


    /* ==========================================
       CONSTRUCTOR
    ========================================== */

    public TransactionEmailService(

            JavaMailSender mailSender,

            @Value("${spring.mail.username}")
            String senderEmail

    ) {

        this.mailSender = mailSender;

        this.senderEmail = senderEmail;

    }


    /* ==========================================
       SEND DEPOSIT EMAIL
    ========================================== */

    public boolean sendDepositEmail(

            String customerEmail,

            String customerName,

            String maskedAccountNumber,

            String accountType,

            BigDecimal amount,

            BigDecimal updatedBalance,

            String transactionReference,

            LocalDateTime transactionDate

    ) {

        return sendTransactionEmail(

                customerEmail,

                customerName,

                maskedAccountNumber,

                accountType,

                amount,

                updatedBalance,

                transactionReference,

                transactionDate,

                "DEPOSIT"

        );

    }


    /* ==========================================
       SEND WITHDRAWAL EMAIL
    ========================================== */

    public boolean sendWithdrawalEmail(

            String customerEmail,

            String customerName,

            String maskedAccountNumber,

            String accountType,

            BigDecimal amount,

            BigDecimal updatedBalance,

            String transactionReference,

            LocalDateTime transactionDate

    ) {

        return sendTransactionEmail(

                customerEmail,

                customerName,

                maskedAccountNumber,

                accountType,

                amount,

                updatedBalance,

                transactionReference,

                transactionDate,

                "WITHDRAWAL"

        );

    }


    /* ==========================================
       MAIN TRANSACTION EMAIL METHOD
    ========================================== */

    private boolean sendTransactionEmail(

            String customerEmail,

            String customerName,

            String maskedAccountNumber,

            String accountType,

            BigDecimal amount,

            BigDecimal updatedBalance,

            String transactionReference,

            LocalDateTime transactionDate,

            String transactionType

    ) {

        try {

            validateEmailData(

                    customerEmail,

                    customerName,

                    maskedAccountNumber,

                    accountType,

                    amount,

                    updatedBalance,

                    transactionReference,

                    transactionDate,

                    transactionType

            );

            boolean isDeposit =
                    "DEPOSIT".equals(transactionType);

            String subject = isDeposit

                    ? "NEXA BANK - Deposit Successful"

                    : "NEXA BANK - Withdrawal Successful";


            String plainText = buildPlainText(

                    customerName,

                    maskedAccountNumber,

                    accountType,

                    amount,

                    updatedBalance,

                    transactionReference,

                    transactionDate,

                    isDeposit

            );


            String htmlContent = buildEmailTemplate(

                    customerName,

                    maskedAccountNumber,

                    accountType,

                    amount,

                    updatedBalance,

                    transactionReference,

                    transactionDate,

                    isDeposit

            );


            MimeMessage message =
                    mailSender.createMimeMessage();

            MimeMessageHelper helper =
                    new MimeMessageHelper(

                            message,

                            true,

                            "UTF-8"

                    );

            helper.setFrom(senderEmail);

            helper.setTo(customerEmail);

            helper.setSubject(subject);

            helper.setText(
                    plainText,
                    htmlContent
            );

            mailSender.send(message);

            logger.info(

                    "Transaction email accepted by mail server. Type: {}",

                    transactionType

            );

            return true;

        } catch (MessagingException | RuntimeException exception) {

            /*
             * Email failure must not reverse
             * a completed financial transaction.
             *
             * Do not log customer email,
             * account number, OTP or credentials.
             */

            logger.error(

                    "Transaction email failed. Type: {}, Error: {}",

                    transactionType,

                    exception.getClass().getSimpleName()

            );

            return false;

        }

    }


    /* ==========================================
       VALIDATE EMAIL DATA
    ========================================== */

    private void validateEmailData(

            String customerEmail,

            String customerName,

            String maskedAccountNumber,

            String accountType,

            BigDecimal amount,

            BigDecimal updatedBalance,

            String transactionReference,

            LocalDateTime transactionDate,

            String transactionType

    ) {

        if (!isValidEmail(senderEmail)) {

            throw new IllegalArgumentException(
                    "Invalid sender email."
            );

        }

        if (!isValidEmail(customerEmail)) {

            throw new IllegalArgumentException(
                    "Invalid customer email."
            );

        }

        if (

                customerName == null ||

                customerName.isBlank() ||

                customerName.length() > 100

        ) {

            throw new IllegalArgumentException(
                    "Invalid customer name."
            );

        }

        if (

                maskedAccountNumber == null ||

                !maskedAccountNumber.matches(
                        "^XXXX XXXX [0-9]{4}$"
                )

        ) {

            throw new IllegalArgumentException(
                    "Invalid masked account number."
            );

        }

        if (

                !"SAVINGS".equals(accountType) &&

                !"CURRENT".equals(accountType)

        ) {

            throw new IllegalArgumentException(
                    "Invalid account type."
            );

        }

        if (

                amount == null ||

                amount.compareTo(BigDecimal.ZERO) <= 0 ||

                amount.scale() > 2 ||

                amount.compareTo(
                        new BigDecimal("1000000.00")
                ) > 0

        ) {

            throw new IllegalArgumentException(
                    "Invalid transaction amount."
            );

        }

        if (

                updatedBalance == null ||

                updatedBalance.compareTo(
                        BigDecimal.ZERO
                ) < 0 ||

                updatedBalance.scale() > 2 ||

                updatedBalance.precision() > 19

        ) {

            throw new IllegalArgumentException(
                    "Invalid updated balance."
            );

        }

        if (

                transactionReference == null ||

                !transactionReference.matches(
                        "^NEXA-[A-F0-9]{32}$"
                )

        ) {

            throw new IllegalArgumentException(
                    "Invalid transaction reference."
            );

        }

        if (transactionDate == null) {

            throw new IllegalArgumentException(
                    "Transaction date is required."
            );

        }

        if (

                !"DEPOSIT".equals(transactionType) &&

                !"WITHDRAWAL".equals(transactionType)

        ) {

            throw new IllegalArgumentException(
                    "Invalid transaction type."
            );

        }

    }


    /* ==========================================
       EMAIL ADDRESS VALIDATION
    ========================================== */

    private boolean isValidEmail(String email) {

        return email != null &&

                email.length() <= 254 &&

                email.matches(
                        "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                );

    }


    /* ==========================================
       MONEY FORMAT
    ========================================== */

    private String formatMoney(BigDecimal amount) {

        NumberFormat formatter =
                NumberFormat.getNumberInstance(

                        Locale.forLanguageTag("en-IN")

                );

        formatter.setMinimumFractionDigits(2);

        formatter.setMaximumFractionDigits(2);

        return "₹" + formatter.format(amount);

    }


    /* ==========================================
       ACCOUNT TYPE FORMAT
    ========================================== */

    private String formatAccountType(String type) {

        return "SAVINGS".equals(type)

                ? "Savings Account"

                : "Current Account";

    }


    /* ==========================================
       HTML ESCAPING
    ========================================== */

    private String escape(String value) {

        return HtmlUtils.htmlEscape(
                value,
                "UTF-8"
        );

    }


    /* ==========================================
       PLAIN TEXT EMAIL
    ========================================== */

    private String buildPlainText(

            String customerName,

            String maskedAccountNumber,

            String accountType,

            BigDecimal amount,

            BigDecimal updatedBalance,

            String transactionReference,

            LocalDateTime transactionDate,

            boolean isDeposit

    ) {

        String transactionName = isDeposit

                ? "Deposit"

                : "Withdrawal";

        String action = isDeposit

                ? "credited to"

                : "debited from";

        return """
                NEXA BANK
                Digital Banking Transaction Alert

                Dear %s,

                Your simulated %s has been completed successfully.

                An amount of %s has been %s your account.

                Transaction Details
                ----------------------------
                Transaction Type: %s
                Account: %s
                Account Type: %s
                Amount: %s
                Balance After Transaction: %s
                Reference: %s
                Date and Time: %s
                Status: COMPLETED

                If you did not initiate this transaction,
                review your account activity and secure your account.

                Never share your login OTP or personal credentials.

                Thank you for using NEXA BANK.

                This is an automated email.

                Educational Banking Simulation.
                No real money is involved.
                """.formatted(

                customerName,

                transactionName.toLowerCase(Locale.ROOT),

                formatMoney(amount),

                action,

                transactionName,

                maskedAccountNumber,

                formatAccountType(accountType),

                formatMoney(amount),

                formatMoney(updatedBalance),

                transactionReference,

                transactionDate.format(DATE_FORMAT)

        );

    }


    /* ==========================================
       PREMIUM HTML EMAIL TEMPLATE
    ========================================== */

    private String buildEmailTemplate(

            String customerName,

            String maskedAccountNumber,

            String accountType,

            BigDecimal amount,

            BigDecimal updatedBalance,

            String transactionReference,

            LocalDateTime transactionDate,

            boolean isDeposit

    ) {

        String transactionName = isDeposit

                ? "Deposit"

                : "Withdrawal";

        String action = isDeposit

                ? "credited to"

                : "debited from";

        String amountColor = isDeposit

                ? "#4ade80"

                : "#fb7185";

        String signedAmount =

                (isDeposit ? "+" : "-") +

                formatMoney(amount);


        return """
                <!DOCTYPE html>
                <html lang="en">

                <head>

                    <meta charset="UTF-8">

                    <meta name="viewport"
                          content="width=device-width, initial-scale=1.0">

                    <title>NEXA BANK Transaction Alert</title>

                </head>

                <body style="
                    margin:0;
                    padding:20px;
                    background:#090e1a;
                    font-family:Arial,sans-serif;
                    color:#f8fafc;
                ">

                    <div style="
                        max-width:600px;
                        margin:auto;
                        background:#141c2e;
                        border:1px solid #263147;
                        border-radius:18px;
                        overflow:hidden;
                    ">

                        <!-- BANK HEADER -->

                        <div style="
                            background:#6d28d9;
                            padding:30px 20px;
                            text-align:center;
                        ">

                            <h1 style="
                                margin:0;
                                color:#ffffff;
                                letter-spacing:3px;
                                font-size:28px;
                            ">
                                NEXA BANK
                            </h1>

                            <p style="
                                color:#ddd6fe;
                                margin:10px 0 0;
                                font-size:13px;
                            ">
                                Digital Banking Transaction Alert
                            </p>

                        </div>


                        <!-- EMAIL BODY -->

                        <div style="padding:28px 22px;">

                            <h2 style="
                                color:#f8fafc;
                                font-size:22px;
                            ">
                                %s Successful!
                            </h2>

                            <p style="
                                color:#cbd5e1;
                                line-height:1.7;
                            ">
                                Dear <strong>%s</strong>,
                            </p>

                            <p style="
                                color:#cbd5e1;
                                line-height:1.7;
                            ">
                                An amount of <strong>%s</strong>
                                has been %s your simulated bank account.
                            </p>


                            <!-- TRANSACTION AMOUNT -->

                            <div style="
                                background:#0d1423;
                                border:1px solid #263147;
                                border-radius:14px;
                                padding:25px 15px;
                                text-align:center;
                                margin:25px 0;
                            ">

                                <p style="
                                    margin:0;
                                    color:#94a3b8;
                                    font-size:13px;
                                ">
                                    Transaction Amount
                                </p>

                                <h1 style="
                                    margin:12px 0;
                                    color:%s;
                                    font-size:34px;
                                ">
                                    %s
                                </h1>

                                <span style="
                                    color:#86efac;
                                    background:#123326;
                                    padding:7px 15px;
                                    border-radius:20px;
                                    font-size:12px;
                                ">
                                    COMPLETED
                                </span>

                            </div>


                            <!-- TRANSACTION DETAILS -->

                            <h3 style="color:#f8fafc;">

                                Transaction Details

                            </h3>

                            <table style="
                                width:100%%;
                                border-collapse:collapse;
                                font-size:13px;
                            ">

                                %s

                                %s

                                %s

                                %s

                                %s

                                %s

                            </table>


                            <!-- UPDATED BALANCE -->

                            <div style="
                                background:#102b24;
                                border:1px solid #166534;
                                border-radius:12px;
                                padding:20px;
                                margin-top:25px;
                                text-align:center;
                            ">

                                <p style="
                                    color:#86efac;
                                    margin:0;
                                    font-size:13px;
                                ">
                                    Balance After Transaction
                                </p>

                                <h2 style="
                                    color:#4ade80;
                                    margin:10px 0 0;
                                    font-size:27px;
                                ">
                                    %s
                                </h2>

                            </div>


                            <!-- SECURITY ALERT -->

                            <div style="
                                background:#302719;
                                border:1px solid #854d0e;
                                border-radius:10px;
                                padding:15px;
                                margin-top:25px;
                            ">

                                <strong style="color:#fcd34d;">

                                    Security Reminder

                                </strong>

                                <p style="
                                    color:#fde68a;
                                    font-size:12px;
                                    line-height:1.7;
                                    margin-bottom:0;
                                ">

                                    If you did not initiate this
                                    transaction, review your account
                                    activity and secure your account.

                                    Never share your login OTP
                                    or personal credentials.

                                </p>

                            </div>


                            <p style="
                                color:#cbd5e1;
                                margin-top:25px;
                                line-height:1.7;
                            ">

                                Thank you for using NEXA BANK.

                            </p>

                        </div>


                        <!-- FOOTER -->

                        <div style="
                            background:#0d1423;
                            border-top:1px solid #263147;
                            padding:22px;
                            text-align:center;
                        ">

                            <p style="
                                color:#94a3b8;
                                font-size:12px;
                                line-height:1.7;
                            ">

                                This is an automated email.

                            </p>

                            <p style="
                                color:#94a3b8;
                                font-size:11px;
                                line-height:1.7;
                            ">

                                NEXA BANK |
                                Educational Banking Simulation

                                <br>

                                No real money or payment processing
                                is involved.

                            </p>

                        </div>

                    </div>

                </body>

                </html>
                """.formatted(

                escape(transactionName),

                escape(customerName),

                escape(formatMoney(amount)),

                escape(action),

                amountColor,

                escape(signedAmount),

                buildDetailRow(
                        "Transaction Type",
                        transactionName
                ),

                buildDetailRow(
                        "Account Number",
                        maskedAccountNumber
                ),

                buildDetailRow(
                        "Account Type",
                        formatAccountType(accountType)
                ),

                buildDetailRow(
                        "Transaction Reference",
                        transactionReference
                ),

                buildDetailRow(
                        "Date & Time",
                        transactionDate.format(DATE_FORMAT)
                ),

                buildDetailRow(
                        "Transaction Status",
                        "COMPLETED"
                ),

                escape(formatMoney(updatedBalance))

        );

    }


    /* ==========================================
       EMAIL TRANSACTION DETAILS ROW
    ========================================== */

    private String buildDetailRow(

            String label,

            String value

    ) {

        return """
                <tr>

                    <td style="
                        padding:13px 5px;
                        color:#94a3b8;
                        border-bottom:1px solid #263147;
                        vertical-align:top;
                    ">

                        %s

                    </td>

                    <td style="
                        padding:13px 5px;
                        color:#f8fafc;
                        font-weight:bold;
                        text-align:right;
                        border-bottom:1px solid #263147;
                        overflow-wrap:anywhere;
                        word-break:break-word;
                    ">

                        %s

                    </td>

                </tr>
                """.formatted(

                escape(label),

                escape(value)

        );

    }

}

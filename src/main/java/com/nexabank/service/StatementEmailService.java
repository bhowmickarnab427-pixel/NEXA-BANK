package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import com.nexabank.service.StatementService.StatementPdf;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;

import org.springframework.core.io.ByteArrayResource;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.stereotype.Service;

import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class StatementEmailService {

    /* ==========================================
       1. CONFIGURATION
    ========================================== */

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    StatementEmailService.class
            );

    private static final String BANK_NAME =
            "NEXA BANK";

    private static final String EMAIL_SUBJECT =
            "NEXA BANK - Your Requested Account Statement";

    private static final int MAX_ATTACHMENT_SIZE =
            15 * 1024 * 1024;

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd MMM yyyy HH:mm",
                    Locale.ENGLISH
            );

    private final JavaMailSender mailSender;

    private final UserRepository userRepository;

    private final StatementService statementService;

    @Value("${spring.mail.username}")
    private String senderEmail;

    /* ==========================================
       2. CONSTRUCTOR
    ========================================== */

    public StatementEmailService(

            JavaMailSender mailSender,

            UserRepository userRepository,

            StatementService statementService

    ) {

        this.mailSender = mailSender;

        this.userRepository = userRepository;

        this.statementService = statementService;

    }

    /* ==========================================
       3. STATEMENT EMAIL DELIVERY

       Package-private method.

       Must only be called by the statement
       security verification service after
       successful step-up authentication.

       Do not expose this method directly
       through a REST controller.
    ========================================== */

    StatementEmailResult sendStatementEmail(

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate,

            String pdfPassword

    ) {

        validateRequest(

                accountId,

                startDate,

                endDate,

                pdfPassword

        );

        User customer = getAuthenticatedCustomer();

        StatementPdf pdf =
                statementService
                        .generateProtectedStatementPdf(

                                accountId,

                                startDate,

                                endDate,

                                pdfPassword

                        );

        validateAttachment(pdf);

        // Recheck customer status before sending.

        User verifiedCustomer =
                getAuthenticatedCustomer();

        if (!customer.getId().equals(
                verifiedCustomer.getId()
        )) {

            throw new AccessDeniedException(
                    "Customer session changed."
            );

        }

        if (!customer.getEmail().equalsIgnoreCase(
                verifiedCustomer.getEmail()
        )) {

            throw new AccessDeniedException(
                    "Customer email changed."
            );

        }

        return deliverEmail(

                verifiedCustomer,

                pdf,

                startDate,

                endDate

        );

    }

    /* ==========================================
       4. AUTHENTICATED CUSTOMER VALIDATION
    ========================================== */

    private User getAuthenticatedCustomer() {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null ||
                !authentication.isAuthenticated()) {

            throw new AccessDeniedException(
                    "Authentication required."
            );

        }

        String principal =
                authentication.getName();

        if (principal == null ||
                principal.isBlank() ||
                !principal.contains("@") ||
                principal.length() > 254) {

            throw new AccessDeniedException(
                    "Invalid customer session."
            );

        }

        String email =
                principal.trim()
                        .toLowerCase(Locale.ROOT);

        List<User> customers =
                userRepository
                        .findByEmailIgnoreCase(email);

        if (customers.size() != 1) {

            throw new AccessDeniedException(
                    "Customer account unavailable."
            );

        }

        User customer = customers.get(0);

        if (!customer.canLogin() ||
                !customer.isEmailVerified()) {

            throw new AccessDeniedException(
                    "Verified customer account required."
            );

        }

        if (customer.getRole() == null) {

            throw new AccessDeniedException(
                    "Invalid customer role."
            );

        }

        String role =
                customer.getRole().name();

        if (!"USER".equals(role) &&
                !"ADMIN".equals(role)) {

            throw new AccessDeniedException(
                    "Invalid customer role."
            );

        }

        String expectedAuthority =
                "ROLE_" + role;

        boolean validAuthority =
                authentication.getAuthorities()
                        .size() == 1 &&

                authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->

                                expectedAuthority.equals(
                                        authority.getAuthority()
                                )

                        );

        if (!validAuthority) {

            throw new AccessDeniedException(
                    "Customer authorization failed."
            );

        }

        validateEmail(customer.getEmail());

        if (customer.getFullName() == null ||
                customer.getFullName().isBlank()) {

            throw new IllegalStateException(
                    "Customer information unavailable."
            );

        }

        return customer;

    }

    /* ==========================================
       5. REQUEST VALIDATION
    ========================================== */

    private void validateRequest(

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate,

            String pdfPassword

    ) {

        if (accountId == null || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid bank account."
            );

        }

        if (startDate == null ||
                endDate == null ||
                !startDate.isBefore(endDate)) {

            throw new IllegalArgumentException(
                    "Invalid statement period."
            );

        }

        if (endDate.isAfter(
                startDate.plusDays(366)
        )) {

            throw new IllegalArgumentException(
                    "Statement period cannot exceed 366 days."
            );

        }

        if (pdfPassword == null ||
                pdfPassword.length() < 12 ||
                pdfPassword.length() > 64) {

            throw new IllegalArgumentException(
                    "Invalid PDF password."
            );

        }

        // Complete password and date validation
        // is performed by StatementService.

    }

    /* ==========================================
       6. EMAIL ADDRESS VALIDATION
    ========================================== */

    private void validateEmail(String email) {

        if (email == null ||
                email.isBlank() ||
                email.length() > 254 ||
                !email.matches(
                        "^[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+$"
                )) {

            throw new IllegalArgumentException(
                    "Invalid email address."
            );

        }

    }

    /* ==========================================
       7. PDF ATTACHMENT VALIDATION
    ========================================== */

    private void validateAttachment(
            StatementPdf pdf
    ) {

        if (pdf == null) {

            throw new IllegalStateException(
                    "Statement PDF unavailable."
            );

        }

        if (!pdf.passwordProtected()) {

            throw new IllegalStateException(
                    "Only password-protected statements can be emailed."
            );

        }

        if (!"application/pdf".equals(
                pdf.contentType()
        )) {

            throw new IllegalStateException(
                    "Invalid attachment content type."
            );

        }

        if (pdf.fileName() == null ||
                !pdf.fileName().matches(
                        "^NEXA-BANK-Statement-\\d{4}-\\d{8}-\\d{8}\\.pdf$"
                )) {

            throw new IllegalStateException(
                    "Invalid statement file name."
            );

        }

        if (pdf.statementReference() == null ||
                !pdf.statementReference().matches(
                        "^NEXA-STMT-[A-F0-9]{32}$"
                )) {

            throw new IllegalStateException(
                    "Invalid statement reference."
            );

        }

        byte[] content = pdf.content();

        if (content.length < 5 ||
                content.length > MAX_ATTACHMENT_SIZE) {

            throw new IllegalStateException(
                    "Invalid statement attachment size."
            );

        }

        if (content[0] != '%' ||
                content[1] != 'P' ||
                content[2] != 'D' ||
                content[3] != 'F' ||
                content[4] != '-') {

            throw new IllegalStateException(
                    "Invalid PDF attachment."
            );

        }

        if (pdf.generatedAt() == null) {

            throw new IllegalStateException(
                    "Invalid statement generation time."
            );

        }

    }

    /* ==========================================
       8. SEND EMAIL WITH PDF ATTACHMENT
    ========================================== */

    private StatementEmailResult deliverEmail(

            User customer,

            StatementPdf pdf,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        String deliveryReference =
                "NEXA-MAIL-" +

                UUID.randomUUID()
                        .toString()
                        .replace("-", "")
                        .toUpperCase(Locale.ROOT);

        try {

            validateEmail(senderEmail);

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
                    senderEmail,
                    BANK_NAME
            );

            // Recipient is obtained from the
            // authenticated database customer.
            // No external recipient is accepted.

            helper.setTo(customer.getEmail());

            helper.setSubject(EMAIL_SUBJECT);

            String plainText =
                    buildPlainText(

                            customer.getFullName(),

                            pdf,

                            startDate,

                            endDate

                    );

            String html =
                    buildHtmlEmail(

                            customer.getFullName(),

                            pdf,

                            startDate,

                            endDate

                    );

            helper.setText(
                    plainText,
                    html
            );

            helper.addAttachment(

                    pdf.fileName(),

                    new ByteArrayResource(
                            pdf.content()
                    ),

                    "application/pdf"

            );

            mailSender.send(message);

            LOGGER.info(

                    "Statement email accepted by mail server. Delivery reference: {}",

                    deliveryReference

            );

            return new StatementEmailResult(

                    true,

                    "Statement email submitted successfully.",

                    deliveryReference,

                    pdf.statementReference(),

                    maskEmail(customer.getEmail()),

                    LocalDateTime.now()

            );

        } catch (MessagingException |
                 java.io.UnsupportedEncodingException |
                 RuntimeException exception) {

            LOGGER.warn(

                    "Statement email submission could not be confirmed. " +
                    "Delivery reference: {}, Error type: {}",

                    deliveryReference,

                    exception.getClass().getSimpleName()

            );

            return new StatementEmailResult(

                    false,

                    "Statement email delivery could not be confirmed.",

                    deliveryReference,

                    pdf.statementReference(),

                    maskEmail(customer.getEmail()),

                    null

            );

        }

    }

    /* ==========================================
       9. PLAIN TEXT EMAIL
    ========================================== */

    private String buildPlainText(

            String customerName,

            StatementPdf pdf,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        return """
                NEXA BANK
                DIGITAL BANKING SIMULATION

                Dear %s,

                Your requested account statement has been generated.

                Statement Reference: %s

                Statement Period:
                From: %s
                Until: %s (exclusive)

                Generated At: %s

                Your password-protected PDF statement is attached.

                To open the PDF, enter the password you selected
                while requesting the statement.

                For your security, the password is not included
                in this email.

                Never share your PDF password or OTP with anyone.

                If you did not request this statement, review your
                account activity and contact support.

                Regards,
                NEXA BANK

                This is an automated email.

                Educational banking simulation.
                Not an official bank statement.
                No real money is involved.
                """.formatted(

                customerName,

                pdf.statementReference(),

                startDate.format(DATE_FORMAT),

                endDate.format(DATE_FORMAT),

                pdf.generatedAt().format(DATE_FORMAT)

        );

    }

    /* ==========================================
       10. PREMIUM HTML EMAIL
    ========================================== */

    private String buildHtmlEmail(

            String customerName,

            StatementPdf pdf,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        String safeName =
                escapeHtml(customerName);

        String safeReference =
                escapeHtml(pdf.statementReference());

        String safeFileName =
                escapeHtml(pdf.fileName());

        String safeStart =
                escapeHtml(
                        startDate.format(DATE_FORMAT)
                );

        String safeEnd =
                escapeHtml(
                        endDate.format(DATE_FORMAT)
                );

        String safeGenerated =
                escapeHtml(
                        pdf.generatedAt()
                                .format(DATE_FORMAT)
                );

        return """
                <!DOCTYPE html>
                <html lang="en">

                <head>

                    <meta charset="UTF-8">

                    <meta name="viewport"
                          content="width=device-width, initial-scale=1.0">

                    <title>NEXA BANK Statement</title>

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
                                           max-width:620px;
                                           background:#ffffff;
                                           border-radius:16px;
                                           overflow:hidden;
                                       ">

                                    <tr>

                                        <td style="
                                            padding:32px;
                                            background:#2d1c56;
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
                                                color:#ddd6fe;
                                                margin-top:8px;
                                            ">

                                                DIGITAL BANKING SIMULATION

                                            </div>

                                        </td>

                                    </tr>

                                    <tr>

                                        <td style="padding:30px;">

                                            <div style="
                                                display:inline-block;
                                                padding:8px 12px;
                                                border-radius:20px;
                                                background:#dcfce7;
                                                color:#15803d;
                                                font-size:12px;
                                                font-weight:bold;
                                            ">

                                                STATEMENT GENERATED

                                            </div>

                                            <h1 style="
                                                font-size:24px;
                                                color:#2d1c56;
                                                margin:20px 0;
                                            ">

                                                Your Account Statement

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

                                                Your requested bank statement
                                                has been generated and attached
                                                to this email as a
                                                password-protected PDF.

                                            </p>

                                            <table role="presentation"
                                                   width="100%%"
                                                   cellspacing="0"
                                                   cellpadding="12"
                                                   style="
                                                       background:#f8fafc;
                                                       border:1px solid #e2e8f0;
                                                       border-radius:12px;
                                                       font-size:13px;
                                                   ">

                                                <tr>

                                                    <td style="color:#64748b;">

                                                        Statement Reference

                                                    </td>

                                                </tr>

                                                <tr>

                                                    <td style="
                                                        color:#6d28d9;
                                                        font-weight:bold;
                                                        word-break:break-all;
                                                    ">

                                                        %s

                                                    </td>

                                                </tr>

                                                <tr>

                                                    <td style="color:#64748b;">

                                                        Statement Period

                                                    </td>

                                                </tr>

                                                <tr>

                                                    <td style="font-weight:bold;">

                                                        From: %s

                                                        <br>

                                                        Until: %s (exclusive)

                                                    </td>

                                                </tr>

                                                <tr>

                                                    <td style="color:#64748b;">

                                                        Generated At

                                                    </td>

                                                </tr>

                                                <tr>

                                                    <td style="font-weight:bold;">

                                                        %s

                                                    </td>

                                                </tr>

                                            </table>

                                            <div style="
                                                margin-top:22px;
                                                padding:20px;
                                                background:#f3e8ff;
                                                border:1px solid #ddd6fe;
                                                border-radius:12px;
                                            ">

                                                <strong style="
                                                    color:#6d28d9;
                                                    font-size:15px;
                                                ">

                                                    PDF Attachment

                                                </strong>

                                                <p style="
                                                    font-size:12px;
                                                    color:#475569;
                                                    word-break:break-all;
                                                ">

                                                    %s

                                                </p>

                                                <span style="
                                                    color:#15803d;
                                                    font-size:12px;
                                                    font-weight:bold;
                                                ">

                                                    Password Protected

                                                </span>

                                            </div>

                                            <div style="
                                                margin-top:22px;
                                                padding:18px;
                                                background:#fffbeb;
                                                border:1px solid #fde68a;
                                                border-radius:10px;
                                            ">

                                                <strong style="color:#92400e;">

                                                    Important Security Information

                                                </strong>

                                                <p style="
                                                    font-size:13px;
                                                    line-height:1.8;
                                                    color:#78350f;
                                                ">

                                                    Open the attached PDF using
                                                    the password you selected
                                                    while requesting your statement.

                                                    <br><br>

                                                    Your password is not included
                                                    in this email.

                                                    Never share your PDF password
                                                    or OTP with anyone.

                                                </p>

                                            </div>

                                            <p style="
                                                margin-top:24px;
                                                font-size:13px;
                                                line-height:1.8;
                                                color:#64748b;
                                            ">

                                                If you did not request this
                                                statement, review your account
                                                activity and contact support.

                                            </p>

                                            <p style="
                                                font-size:14px;
                                                line-height:1.8;
                                            ">

                                                Regards,

                                                <br>

                                                <strong>NEXA BANK</strong>

                                            </p>

                                        </td>

                                    </tr>

                                    <tr>

                                        <td style="
                                            padding:24px;
                                            background:#f1f5f9;
                                            text-align:center;
                                            font-size:11px;
                                            line-height:1.8;
                                            color:#64748b;
                                        ">

                                            This is an automated email.

                                            <br>

                                            Educational banking simulation.

                                            <br>

                                            Not an official bank statement.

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

                safeReference,

                safeStart,

                safeEnd,

                safeGenerated,

                safeFileName

        );

    }

    /* ==========================================
       11. SAFE HTML TEXT
    ========================================== */

    private String escapeHtml(String value) {

        return HtmlUtils.htmlEscape(

                value == null ? "" : value,

                StandardCharsets.UTF_8.name()

        );

    }

    /* ==========================================
       12. MASK CUSTOMER EMAIL
    ========================================== */

    private String maskEmail(String email) {

        if (email == null ||
                !email.contains("@")) {

            return "****";

        }

        int separator =
                email.indexOf('@');

        String username =
                email.substring(0, separator);

        String domain =
                email.substring(separator + 1);

        if (username.isEmpty()) {

            return "****@" + domain;

        }

        return username.substring(0, 1) +

                "****@" +

                domain;

    }

    /* ==========================================
       13. EMAIL DELIVERY RESPONSE
    ========================================== */

    public record StatementEmailResult(

            boolean success,

            String message,

            String deliveryReference,

            String statementReference,

            String maskedEmail,

            LocalDateTime submittedAt

    ) {}

}

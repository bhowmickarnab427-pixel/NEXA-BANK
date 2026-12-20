package com.nexabank.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class TransferOtpEmailService {

    // ==========================================
    // 1. CONFIGURATION
    // ==========================================

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    TransferOtpEmailService.class
            );

    private static final BigDecimal MAX_AMOUNT =
            new BigDecimal("1000000.00");

    private final JavaMailSender mailSender;

    private final EmailOtpService emailOtpService;

    @Value("${spring.mail.username}")
    private String senderEmail;

    // ==========================================
    // 2. CONSTRUCTOR
    // ==========================================

    public TransferOtpEmailService(
            JavaMailSender mailSender,
            EmailOtpService emailOtpService
    ) {

        this.mailSender = mailSender;

        this.emailOtpService = emailOtpService;
    }

    // ==========================================
    // 3. GENERATE TRANSFER OTP
    // ==========================================

    public String generateOtp() {

        return emailOtpService.generateOtp();
    }

    // ==========================================
    // 4. SEND MONEY TRANSFER OTP
    // ==========================================

    public void sendTransferOtp(
            String email,
            String customerName,
            String senderMaskedAccount,
            String receiverMaskedAccount,
            BigDecimal amount,
            String transferType,
            String otp
    ) {

        // Validate registered email.

        if (!emailOtpService.isValidEmail(email)) {

            throw new IllegalArgumentException(
                    "Invalid customer email address."
            );
        }

        // Validate SMTP configuration.

        if (!emailOtpService.isValidEmail(senderEmail)) {

            LOGGER.error(
                    "TRANSFER OTP: Invalid SMTP configuration."
            );

            throw new IllegalStateException(
                    "Email service unavailable."
            );
        }

        // Validate OTP.

        if (otp == null || !otp.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                    "Invalid OTP format."
            );
        }

        // Validate customer name.

        String safeCustomerName =
                validateCustomerName(customerName);

        // Validate masked account numbers.

        validateMaskedAccount(senderMaskedAccount);

        validateMaskedAccount(receiverMaskedAccount);

        // Validate transfer amount.

        BigDecimal normalizedAmount =
                validateAmount(amount);

        // Validate transfer type.

        String transferLabel =
                getTransferLabel(transferType);

        // ======================================
        // CREATE EMAIL MESSAGE
        // ======================================

        SimpleMailMessage message =
                new SimpleMailMessage();

        message.setFrom(senderEmail.trim());

        message.setTo(email.trim());

        message.setSubject(
                "NEXA BANK - Money Transfer Verification OTP"
        );

        message.setText(
                """
                ========================================
                         NEXA BANK
                    DIGITAL BANKING SIMULATION
                ========================================

                Dear %s,

                We received a request to transfer money
                from your NEXA BANK account.

                TRANSFER DETAILS
                ----------------------------------------

                Transfer Type : %s
                From Account  : %s
                To Account    : %s
                Amount        : INR %s

                ----------------------------------------

                YOUR TRANSFER VERIFICATION OTP

                         %s

                ----------------------------------------

                This OTP is valid for up to 5 minutes.

                Verify the transfer amount and receiver
                account before entering this OTP.

                Never share your OTP with anyone.

                NEXA BANK will never ask you to share
                your OTP through calls or messages.

                If you did not initiate this transfer,
                do not enter this OTP. Cancel the request
                and review your account security.

                Receiving this email does not mean that
                the transfer has been completed.

                Regards,
                NEXA BANK Security Team

                ========================================
                Educational Banking Simulation.
                No real money is involved.
                ========================================
                """.formatted(
                        safeCustomerName,
                        transferLabel,
                        senderMaskedAccount,
                        receiverMaskedAccount,
                        normalizedAmount.toPlainString(),
                        otp
                )
        );

        // ======================================
        // SEND EMAIL THROUGH GMAIL SMTP
        // ======================================

        try {

            mailSender.send(message);

            LOGGER.info(
                    "TRANSFER OTP: SMTP delivery accepted."
            );

        } catch (MailException exception) {

            LOGGER.error(
                    "TRANSFER OTP: Delivery failed. Type: {}",
                    exception.getClass().getSimpleName()
            );

            throw new IllegalStateException(
                    "Unable to send transfer verification OTP."
            );
        }
    }

    // ==========================================
    // 5. CUSTOMER NAME VALIDATION
    // ==========================================

    private String validateCustomerName(
            String customerName
    ) {

        if (customerName == null
                || customerName.isBlank()) {

            return "Customer";
        }

        String normalized =
                customerName.trim();

        if (normalized.length() > 150
                || normalized.codePoints()
                        .anyMatch(Character::isISOControl)) {

            throw new IllegalArgumentException(
                    "Invalid customer name."
            );
        }

        return normalized;
    }

    // ==========================================
    // 6. MASKED ACCOUNT VALIDATION
    // ==========================================

    private void validateMaskedAccount(
            String maskedAccount
    ) {

        if (maskedAccount == null
                || !maskedAccount.matches(
                        "XXXX XXXX [0-9]{4}"
                )) {

            throw new IllegalArgumentException(
                    "Invalid masked account number."
            );
        }
    }

    // ==========================================
    // 7. TRANSFER AMOUNT VALIDATION
    // ==========================================

    private BigDecimal validateAmount(
            BigDecimal amount
    ) {

        if (amount == null
                || amount.signum() <= 0
                || amount.scale() > 2
                || amount.compareTo(MAX_AMOUNT) > 0) {

            throw new IllegalArgumentException(
                    "Invalid transfer amount."
            );
        }

        return amount.setScale(
                2,
                RoundingMode.UNNECESSARY
        );
    }

    // ==========================================
    // 8. TRANSFER TYPE VALIDATION
    // ==========================================

    private String getTransferLabel(
            String transferType
    ) {

        if (transferType == null) {

            throw new IllegalArgumentException(
                    "Transfer type is required."
            );
        }

        return switch (transferType) {

            case "OWN_ACCOUNT" ->
                    "Own Account Transfer";

            case "OTHER_CUSTOMER" ->
                    "Other Customer Transfer";

            default ->
                    throw new IllegalArgumentException(
                            "Invalid transfer type."
                    );
        };
    }

    // ==========================================
    // END OF TRANSFER OTP EMAIL SERVICE
    // NEXA BANK
    // ==========================================

}

package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.BankAccount;
import com.nexabank.model.MoneyTransfer;

import com.nexabank.repository.UserRepository;
import com.nexabank.repository.BankAccountRepository;
import com.nexabank.repository.MoneyTransferRepository;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/* ==========================================
   NEXA BANK - TRANSFER RECEIPT SERVICE
   PHASE 26.12 - PROFESSIONAL PDF RECEIPT
========================================== */

@Service
public class TransferReceiptService {

    // ==========================================
    // 1. CONFIGURATION
    // ==========================================

    private static final String BANK_NAME =
            "NEXA BANK";

    private static final String CURRENCY =
            "INR";

    private static final BigDecimal MAX_AMOUNT =
            new BigDecimal("1000000.00");

    private static final Pattern REFERENCE_PATTERN =
            Pattern.compile(
                    "^NEXA-TRF-[A-F0-9]{32}$"
            );

    private static final Pattern MASKED_ACCOUNT_PATTERN =
            Pattern.compile(
                    "^XXXX XXXX [0-9]{4}$"
            );

    private static final float PAGE_WIDTH =
            PDRectangle.A4.getWidth();

    private static final float PAGE_HEIGHT =
            PDRectangle.A4.getHeight();

    private static final float MARGIN = 36f;

    private static final float CONTENT_WIDTH =
            PAGE_WIDTH - MARGIN * 2;

    private static final Color PRIMARY =
            new Color(45, 28, 86);

    private static final Color PURPLE =
            new Color(109, 40, 217);

    private static final Color DARK =
            new Color(30, 41, 59);

    private static final Color MUTED =
            new Color(100, 116, 139);

    private static final Color BORDER =
            new Color(226, 232, 240);

    private static final Color LIGHT =
            new Color(248, 250, 252);

    private static final Color GREEN =
            new Color(21, 128, 61);

    private static final Color GREEN_LIGHT =
            new Color(240, 253, 244);

    private static final Color WHITE =
            Color.WHITE;

    private static final ZoneId INDIA_ZONE =
            ZoneId.of("Asia/Kolkata");

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd MMM yyyy, hh:mm:ss a",
                    Locale.ENGLISH
            );

    // ==========================================
    // 2. DEPENDENCIES
    // ==========================================

    private final UserRepository userRepository;

    private final BankAccountRepository
            bankAccountRepository;

    private final MoneyTransferRepository
            moneyTransferRepository;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public TransferReceiptService(

            UserRepository userRepository,

            BankAccountRepository bankAccountRepository,

            MoneyTransferRepository moneyTransferRepository

    ) {

        this.userRepository = userRepository;

        this.bankAccountRepository =
                bankAccountRepository;

        this.moneyTransferRepository =
                moneyTransferRepository;
    }

    // ==========================================
    // 4. GENERATE SECURE TRANSFER RECEIPT
    // ==========================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.READ_COMMITTED
    )
    public TransferReceiptPdf generateReceipt(
            String transferReference
    ) {

        User customer =
                getAuthenticatedCustomer();

        String reference =
                validateReference(transferReference);

        MoneyTransfer transfer =
                moneyTransferRepository
                        .findCustomerTransfer(
                                reference,
                                customer.getId()
                        )
                        .orElseThrow(() ->
                                new ReceiptNotFoundException(
                                        "Transfer receipt not found."
                                )
                        );

        validateTransfer(transfer);

        BankAccount sender =
                bankAccountRepository
                        .findById(
                                transfer.getSenderAccountId()
                        )
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Receipt account unavailable."
                                )
                        );

        BankAccount receiver =
                bankAccountRepository
                        .findById(
                                transfer.getReceiverAccountId()
                        )
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Receipt account unavailable."
                                )
                        );

        validateAccount(sender);
        validateAccount(receiver);

        boolean senderOwned =
                Objects.equals(
                        sender.getUser().getId(),
                        customer.getId()
                );

        boolean receiverOwned =
                Objects.equals(
                        receiver.getUser().getId(),
                        customer.getId()
                );

        if (!senderOwned && !receiverOwned) {

            throw new ReceiptNotFoundException(
                    "Transfer receipt not found."
            );
        }

        String transferType =
                transfer.getTransferType().name();

        boolean ownAccount =
                "OWN_ACCOUNT".equals(transferType);

        boolean sameOwner =
                Objects.equals(
                        sender.getUser().getId(),
                        receiver.getUser().getId()
                );

        if (ownAccount != sameOwner
                || !Objects.equals(
                        transfer.getInitiatedBy(),
                        sender.getUser().getId()
                )) {

            throw new IllegalStateException(
                    "Transfer ownership verification failed."
            );
        }

        String direction;

        if (senderOwned && receiverOwned) {

            direction = "Own Account Transfer";

        } else if (senderOwned) {

            direction = "Money Sent";

        } else {

            direction = "Money Received";
        }

        String transactionDate =
                transfer.getCreatedAt()
                        .atOffset(ZoneOffset.UTC)
                        .atZoneSameInstant(INDIA_ZONE)
                        .format(DATE_FORMAT)
                        + " IST";

        ReceiptData data = new ReceiptData(

                reference,

                transfer.getAmount(),

                transferType,

                direction,

                maskAccountNumber(
                        sender.getAccountNumber()
                ),

                sender.getAccountType().name(),

                maskAccountNumber(
                        receiver.getAccountNumber()
                ),

                receiver.getAccountType().name(),

                transactionDate
        );

        return createPdf(data);
    }

    // ==========================================
    // 5. AUTHENTICATED CUSTOMER VALIDATION
    // ==========================================

    private User getAuthenticatedCustomer() {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null

                || !authentication.isAuthenticated()

                || authentication
                        instanceof AnonymousAuthenticationToken) {

            throw new AccessDeniedException(
                    "Authentication required."
            );
        }

        String email =
                authentication.getName();

        if (email == null || email.isBlank()) {

            throw new AccessDeniedException(
                    "Invalid authentication."
            );
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);

        List<User> customers =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        if (customers.size() != 1) {

            throw new AccessDeniedException(
                    "Customer access denied."
            );
        }

        User customer = customers.get(0);

        if (customer.getId() == null

                || customer.getId() <= 0

                || customer.getEmail() == null

                || !email.equalsIgnoreCase(
                        customer.getEmail()
                )

                || !customer.canLogin()

                || customer.getRole() == null) {

            throw new AccessDeniedException(
                    "Customer access denied."
            );
        }

        String role =
                customer.getRole().name();

        if (!"USER".equals(role)
                && !"ADMIN".equals(role)) {

            throw new AccessDeniedException(
                    "Invalid customer role."
            );
        }

        String expectedAuthority =
                "ROLE_" + role;

        boolean validAuthority =
                authentication.getAuthorities()
                        .size() == 1

                && authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                expectedAuthority.equals(
                                        authority.getAuthority()
                                )
                        );

        if (!validAuthority) {

            throw new AccessDeniedException(
                    "Customer authority mismatch."
            );
        }

        return customer;
    }

    // ==========================================
    // 6. TRANSFER REFERENCE VALIDATION
    // ==========================================

    private String validateReference(
            String reference
    ) {

        if (reference == null) {

            throw new IllegalArgumentException(
                    "Transfer reference is required."
            );
        }

        reference = reference.trim();

        if (!REFERENCE_PATTERN
                .matcher(reference)
                .matches()) {

            throw new IllegalArgumentException(
                    "Invalid transfer reference."
            );
        }

        return reference;
    }

    // ==========================================
    // 7. TRANSFER DATA VALIDATION
    // ==========================================

    private void validateTransfer(
            MoneyTransfer transfer
    ) {

        if (transfer == null

                || transfer.getId() == null

                || transfer.getId() <= 0

                || transfer.getSenderAccountId() == null

                || transfer.getReceiverAccountId() == null

                || transfer.getSenderAccountId() <= 0

                || transfer.getReceiverAccountId() <= 0

                || Objects.equals(
                        transfer.getSenderAccountId(),
                        transfer.getReceiverAccountId()
                )

                || transfer.getInitiatedBy() == null

                || transfer.getInitiatedBy() <= 0

                || transfer.getCreatedAt() == null) {

            throw new IllegalStateException(
                    "Invalid transfer receipt data."
            );
        }

        if (!CURRENCY.equals(
                transfer.getCurrency()
        )) {

            throw new IllegalStateException(
                    "Unsupported transfer currency."
            );
        }

        if (transfer.getTransferStatus() == null

                || !"COMPLETED".equals(
                        transfer.getTransferStatus().name()
                )) {

            throw new IllegalStateException(
                    "Transfer is not completed."
            );
        }

        if (transfer.getTransferType() == null) {

            throw new IllegalStateException(
                    "Invalid transfer type."
            );
        }

        String type =
                transfer.getTransferType().name();

        if (!"OWN_ACCOUNT".equals(type)

                && !"OTHER_CUSTOMER".equals(type)) {

            throw new IllegalStateException(
                    "Unsupported transfer type."
            );
        }

        if (transfer.getTransferReference() == null

                || !REFERENCE_PATTERN
                        .matcher(
                                transfer.getTransferReference()
                        )
                        .matches()) {

            throw new IllegalStateException(
                    "Invalid stored transfer reference."
            );
        }

        if (transfer.getSenderTransactionId() == null

                || transfer.getReceiverTransactionId() == null

                || transfer.getSenderTransactionId() <= 0

                || transfer.getReceiverTransactionId() <= 0

                || Objects.equals(
                        transfer.getSenderTransactionId(),
                        transfer.getReceiverTransactionId()
                )) {

            throw new IllegalStateException(
                    "Invalid transfer transaction references."
            );
        }

        BigDecimal amount =
                transfer.getAmount();

        if (amount == null

                || amount.signum() <= 0

                || amount.compareTo(MAX_AMOUNT) > 0

                || amount.scale() > 2) {

            throw new IllegalStateException(
                    "Invalid transfer amount."
            );
        }
    }

    // ==========================================
    // 8. ACCOUNT VALIDATION
    // ==========================================

    private void validateAccount(
            BankAccount account
    ) {

        if (account == null

                || account.getId() == null

                || account.getId() <= 0

                || account.getUser() == null

                || account.getUser().getId() == null

                || account.getUser().getId() <= 0

                || account.getAccountType() == null) {

            throw new IllegalStateException(
                    "Invalid receipt account."
            );
        }

        if (!CURRENCY.equals(
                account.getCurrency()
        )) {

            throw new IllegalStateException(
                    "Invalid account currency."
            );
        }

        String type =
                account.getAccountType().name();

        if (!"SAVINGS".equals(type)

                && !"CURRENT".equals(type)) {

            throw new IllegalStateException(
                    "Unsupported account type."
            );
        }

        maskAccountNumber(
                account.getAccountNumber()
        );
    }

    // ==========================================
    // 9. ACCOUNT NUMBER MASKING
    // ==========================================

    private String maskAccountNumber(
            String accountNumber
    ) {

        if (accountNumber == null

                || !accountNumber.matches(
                        "[0-9]{12}"
                )) {

            throw new IllegalStateException(
                    "Invalid receipt account number."
            );
        }

        String masked =
                "XXXX XXXX "
                        + accountNumber.substring(8);

        if (!MASKED_ACCOUNT_PATTERN
                .matcher(masked)
                .matches()) {

            throw new IllegalStateException(
                    "Account masking failed."
            );
        }

        return masked;
    }

    // ==========================================
    // 10. PDF GENERATION ENGINE
    // ==========================================

    private TransferReceiptPdf createPdf(
            ReceiptData data
    ) {

        try (

                PDDocument document =
                        new PDDocument();

                ByteArrayOutputStream output =
                        new ByteArrayOutputStream()

        ) {

            PDFont regular =
                    new PDType1Font(
                            Standard14Fonts.FontName
                                    .HELVETICA
                    );

            PDFont bold =
                    new PDType1Font(
                            Standard14Fonts.FontName
                                    .HELVETICA_BOLD
                    );

            configureMetadata(document);

            PDPage page =
                    new PDPage(PDRectangle.A4);

            document.addPage(page);

            try (

                    PDPageContentStream stream =
                            new PDPageContentStream(
                                    document,
                                    page
                            )

            ) {

                drawHeader(
                        stream,
                        regular,
                        bold
                );

                drawSuccessSection(
                        stream,
                        regular,
                        bold,
                        data
                );

                drawTransferDetails(
                        stream,
                        regular,
                        bold,
                        data
                );

                drawSecuritySection(
                        stream,
                        regular,
                        bold
                );

                drawFooter(
                        stream,
                        regular,
                        bold
                );
            }

            document.save(output);

            byte[] content =
                    output.toByteArray();

            if (content.length == 0) {

                throw new IllegalStateException(
                        "Generated receipt is empty."
                );
            }

            return new TransferReceiptPdf(

                    "NEXA-BANK-Receipt-"
                            + data.reference()
                            + ".pdf",

                    "application/pdf",

                    content,

                    data.reference()
            );

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "Unable to generate transfer receipt.",
                    exception
            );
        }
    }

    // ==========================================
    // 11. PDF METADATA
    // ==========================================

    private void configureMetadata(
            PDDocument document
    ) {

        PDDocumentInformation information =
                new PDDocumentInformation();

        information.setTitle(
                "NEXA BANK - Transfer Receipt"
        );

        information.setAuthor(BANK_NAME);

        information.setCreator(
                "NEXA BANK Transfer Receipt Service"
        );

        information.setSubject(
                "Educational Banking Simulation"
        );

        document.setDocumentInformation(
                information
        );
    }

    // ==========================================
    // 12. PROFESSIONAL BANK HEADER
    // ==========================================

    private void drawHeader(

            PDPageContentStream stream,

            PDFont regular,

            PDFont bold

    ) throws IOException {

        fillRectangle(

                stream,

                0,

                PAGE_HEIGHT - 112,

                PAGE_WIDTH,

                112,

                PRIMARY
        );

        fillRectangle(

                stream,

                MARGIN,

                PAGE_HEIGHT - 78,

                48,

                48,

                PURPLE
        );

        drawText(

                stream,

                bold,

                30,

                WHITE,

                MARGIN + 13,

                PAGE_HEIGHT - 65,

                "N"
        );

        drawText(

                stream,

                bold,

                25,

                WHITE,

                MARGIN + 62,

                PAGE_HEIGHT - 48,

                BANK_NAME
        );

        drawText(

                stream,

                regular,

                10,

                WHITE,

                MARGIN + 62,

                PAGE_HEIGHT - 66,

                "DIGITAL BANKING SIMULATION"
        );

        drawText(

                stream,

                bold,

                12,

                WHITE,

                MARGIN,

                PAGE_HEIGHT - 98,

                "MONEY TRANSFER RECEIPT"
        );
    }

    // ==========================================
    // 13. SUCCESS AND AMOUNT SECTION
    // ==========================================

    private void drawSuccessSection(

            PDPageContentStream stream,

            PDFont regular,

            PDFont bold,

            ReceiptData data

    ) throws IOException {

        float y = PAGE_HEIGHT - 255;

        fillRectangle(

                stream,

                MARGIN,

                y,

                CONTENT_WIDTH,

                120,

                GREEN_LIGHT
        );

        strokeRectangle(

                stream,

                MARGIN,

                y,

                CONTENT_WIDTH,

                120,

                BORDER
        );

        drawCenteredText(

                stream,

                bold,

                15,

                GREEN,

                y + 91,

                "TRANSFER SUCCESSFUL"
        );

        drawCenteredText(

                stream,

                regular,

                11,

                MUTED,

                y + 69,

                data.direction()
        );

        drawCenteredText(

                stream,

                bold,

                32,

                DARK,

                y + 32,

                formatMoney(data.amount())
        );

        drawCenteredText(

                stream,

                regular,

                9,

                GREEN,

                y + 12,

                "Transaction Status: COMPLETED"
        );
    }

    // ==========================================
    // 14. TRANSFER INFORMATION
    // ==========================================

    private void drawTransferDetails(

            PDPageContentStream stream,

            PDFont regular,

            PDFont bold,

            ReceiptData data

    ) throws IOException {

        float y = PAGE_HEIGHT - 284;

        drawText(

                stream,

                bold,

                12,

                PRIMARY,

                MARGIN,

                y,

                "TRANSFER INFORMATION"
        );

        y -= 15;

        y = drawDetailRow(

                stream, regular, bold, y,

                "Transfer Reference",

                data.reference()
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Transaction Date",

                data.transactionDate()
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Transfer Type",

                "OWN_ACCOUNT".equals(
                        data.transferType()
                )

                        ? "Own Account"

                        : "Other Customer"
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Sender Account",

                data.senderMaskedAccount()
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Sender Account Type",

                accountTypeLabel(
                        data.senderAccountType()
                )
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Receiver Account",

                data.receiverMaskedAccount()
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Receiver Account Type",

                accountTypeLabel(
                        data.receiverAccountType()
                )
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Transfer Amount",

                formatMoney(data.amount())
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Transaction Fee",

                "INR 0.00"
        );

        y = drawDetailRow(

                stream, regular, bold, y,

                "Total Transfer Amount",

                formatMoney(data.amount())
        );

        drawDetailRow(

                stream, regular, bold, y,

                "Transaction Status",

                "COMPLETED"
        );
    }

    // ==========================================
    // 15. DETAIL ROW DESIGN
    // ==========================================

    private float drawDetailRow(

            PDPageContentStream stream,

            PDFont regular,

            PDFont bold,

            float top,

            String label,

            String value

    ) throws IOException {

        float height = 29;

        float bottom = top - height;

        fillRectangle(

                stream,

                MARGIN,

                bottom,

                CONTENT_WIDTH,

                height,

                LIGHT
        );

        drawText(

                stream,

                regular,

                10,

                MUTED,

                MARGIN + 12,

                bottom + 10,

                label
        );

        drawRightFittedText(

                stream,

                bold,

                10,

                DARK,

                PAGE_WIDTH - MARGIN - 12,

                bottom + 10,

                value,

                CONTENT_WIDTH - 190
        );

        drawLine(

                stream,

                MARGIN,

                bottom,

                PAGE_WIDTH - MARGIN,

                bottom,

                BORDER
        );

        return bottom;
    }

    // ==========================================
    // 16. SECURITY INFORMATION
    // ==========================================

    private void drawSecuritySection(

            PDPageContentStream stream,

            PDFont regular,

            PDFont bold

    ) throws IOException {

        float y = 115;

        fillRectangle(

                stream,

                MARGIN,

                y,

                CONTENT_WIDTH,

                80,

                LIGHT
        );

        strokeRectangle(

                stream,

                MARGIN,

                y,

                CONTENT_WIDTH,

                80,

                BORDER
        );

        drawText(

                stream,

                bold,

                11,

                PRIMARY,

                MARGIN + 12,

                y + 60,

                "SECURITY INFORMATION"
        );

        drawText(

                stream,

                regular,

                9,

                MUTED,

                MARGIN + 12,

                y + 42,

                "Generated from stored completed transfer records."
        );

        drawText(

                stream,

                regular,

                9,

                MUTED,

                MARGIN + 12,

                y + 27,

                "Account numbers are masked for customer privacy."
        );

        drawText(

                stream,

                regular,

                9,

                MUTED,

                MARGIN + 12,

                y + 12,

                "Never share your OTP, password or banking credentials."
        );
    }

    // ==========================================
    // 17. FOOTER
    // ==========================================

    private void drawFooter(

            PDPageContentStream stream,

            PDFont regular,

            PDFont bold

    ) throws IOException {

        drawLine(

                stream,

                MARGIN,

                91,

                PAGE_WIDTH - MARGIN,

                91,

                BORDER
        );

        drawCenteredText(

                stream,

                bold,

                10,

                PRIMARY,

                75,

                "NEXA BANK - Computer Generated Receipt"
        );

        drawCenteredText(

                stream,

                regular,

                8,

                MUTED,

                59,

                "Educational banking simulation. No real money is involved."
        );

        drawCenteredText(

                stream,

                regular,

                8,

                MUTED,

                45,

                "Not an official bank receipt or proof of real payment."
        );

        drawCenteredText(

                stream,

                regular,

                8,

                MUTED,

                31,

                "Page 1 of 1"
        );
    }

    // ==========================================
    // 18. INDIAN CURRENCY FORMATTING
    // ==========================================

    private String formatMoney(
            BigDecimal amount
    ) {

        String normalized =
                amount.setScale(
                        2,
                        RoundingMode.UNNECESSARY
                ).toPlainString();

        String[] parts =
                normalized.split("\\.");

        String whole = parts[0];

        String fraction = parts[1];

        if (whole.length() <= 3) {

            return "INR "
                    + whole
                    + "."
                    + fraction;
        }

        String lastThree =
                whole.substring(
                        whole.length() - 3
                );

        String remaining =
                whole.substring(
                        0,
                        whole.length() - 3
                );

        StringBuilder formatted =
                new StringBuilder(lastThree);

        while (!remaining.isEmpty()) {

            int start = Math.max(
                    0,
                    remaining.length() - 2
            );

            formatted.insert(
                    0,
                    remaining.substring(start) + ","
            );

            remaining =
                    remaining.substring(0, start);
        }

        return "INR "
                + formatted
                + "."
                + fraction;
    }

    // ==========================================
    // 19. ACCOUNT TYPE FORMATTING
    // ==========================================

    private String accountTypeLabel(
            String type
    ) {

        return switch (type) {

            case "SAVINGS" ->
                    "Savings Account";

            case "CURRENT" ->
                    "Current Account";

            default ->
                    throw new IllegalStateException(
                            "Unsupported account type."
                    );
        };
    }

    // ==========================================
    // 20. SAFE PDF TEXT
    // ==========================================

    private String safeText(
            String value
    ) {

        if (value == null) {

            return "-";
        }

        StringBuilder result =
                new StringBuilder();

        value.codePoints()
                .forEach(codePoint -> {

                    if (Character.isWhitespace(
                            codePoint
                    )) {

                        result.append(' ');

                    } else if (

                            codePoint >= 32

                            && codePoint <= 126

                    ) {

                        result.appendCodePoint(
                                codePoint
                        );

                    } else {

                        result.append('?');
                    }
                });

        return result.toString().trim();
    }

    // ==========================================
    // 21. PDF TEXT DRAWING
    // ==========================================

    private void drawText(

            PDPageContentStream stream,

            PDFont font,

            float size,

            Color color,

            float x,

            float y,

            String value

    ) throws IOException {

        stream.beginText();

        stream.setFont(font, size);

        stream.setNonStrokingColor(color);

        stream.newLineAtOffset(x, y);

        stream.showText(
                safeText(value)
        );

        stream.endText();
    }

    // ==========================================
    // 22. TEXT WIDTH
    // ==========================================

    private float textWidth(

            PDFont font,

            float size,

            String value

    ) throws IOException {

        return font.getStringWidth(
                safeText(value)
        ) / 1000f * size;
    }

    // ==========================================
    // 23. CENTER ALIGNED TEXT
    // ==========================================

    private void drawCenteredText(

            PDPageContentStream stream,

            PDFont font,

            float size,

            Color color,

            float y,

            String value

    ) throws IOException {

        float width =
                textWidth(font, size, value);

        if (width > CONTENT_WIDTH) {

            size = size * CONTENT_WIDTH / width;

            width = textWidth(
                    font,
                    size,
                    value
            );
        }

        float x =
                (PAGE_WIDTH - width) / 2;

        drawText(

                stream,

                font,

                size,

                color,

                x,

                y,

                value
        );
    }

    // ==========================================
    // 24. RIGHT ALIGNED FITTED TEXT
    // ==========================================

    private void drawRightFittedText(

            PDPageContentStream stream,

            PDFont font,

            float size,

            Color color,

            float rightX,

            float y,

            String value,

            float maxWidth

    ) throws IOException {

        float width =
                textWidth(font, size, value);

        if (width > maxWidth && width > 0) {

            size =
                    size * maxWidth / width;

            width =
                    textWidth(
                            font,
                            size,
                            value
                    );
        }

        drawText(

                stream,

                font,

                size,

                color,

                rightX - width,

                y,

                value
        );
    }

    // ==========================================
    // 25. PDF RECTANGLE
    // ==========================================

    private void fillRectangle(

            PDPageContentStream stream,

            float x,

            float y,

            float width,

            float height,

            Color color

    ) throws IOException {

        stream.setNonStrokingColor(color);

        stream.addRect(
                x,
                y,
                width,
                height
        );

        stream.fill();
    }

    private void strokeRectangle(

            PDPageContentStream stream,

            float x,

            float y,

            float width,

            float height,

            Color color

    ) throws IOException {

        stream.setStrokingColor(color);

        stream.setLineWidth(0.6f);

        stream.addRect(
                x,
                y,
                width,
                height
        );

        stream.stroke();
    }

    // ==========================================
    // 26. PDF DIVIDER
    // ==========================================

    private void drawLine(

            PDPageContentStream stream,

            float x1,

            float y1,

            float x2,

            float y2,

            Color color

    ) throws IOException {

        stream.setStrokingColor(color);

        stream.setLineWidth(0.5f);

        stream.moveTo(x1, y1);

        stream.lineTo(x2, y2);

        stream.stroke();
    }

    // ==========================================
    // 27. INTERNAL RECEIPT DATA
    // ==========================================

    private record ReceiptData(

            String reference,

            BigDecimal amount,

            String transferType,

            String direction,

            String senderMaskedAccount,

            String senderAccountType,

            String receiverMaskedAccount,

            String receiverAccountType,

            String transactionDate

    ) {

        @Override
        public String toString() {

            return "ReceiptData[REDACTED]";
        }
    }

    // ==========================================
    // 28. IMMUTABLE PDF RESPONSE
    // ==========================================

    public record TransferReceiptPdf(

            String fileName,

            String contentType,

            byte[] content,

            String transferReference

    ) {

        public TransferReceiptPdf {

            if (content == null

                    || content.length == 0) {

                throw new IllegalArgumentException(
                        "PDF content is required."
                );
            }

            content = content.clone();
        }

        @Override
        public byte[] content() {

            return content.clone();
        }

        @Override
        public String toString() {

            return "TransferReceiptPdf[REDACTED]";
        }
    }

    // ==========================================
    // 29. RECEIPT NOT FOUND EXCEPTION
    // ==========================================

    public static class ReceiptNotFoundException
            extends RuntimeException {

        public ReceiptNotFoundException(
                String message
        ) {

            super(message);
        }
    }
}

/* ==========================================
   END OF NEXA BANK TRANSFER RECEIPT SERVICE
========================================== */

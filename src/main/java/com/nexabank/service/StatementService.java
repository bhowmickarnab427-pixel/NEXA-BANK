package com.nexabank.service;

import com.nexabank.service.TransactionService.StatementData;
import com.nexabank.service.TransactionService.StatementTransaction;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;

import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;

/* ==========================================
   NEXA BANK - STATEMENT SERVICE
   PHASE 26 - MONEY TRANSFER INTEGRATION
========================================== */

@Service
public class StatementService {

    // ==========================================
    // 1. CONFIGURATION
    // ==========================================

    private static final String BANK_NAME = "NEXA BANK";
    private static final String CURRENCY = "INR";

    private static final int ROWS_PER_PAGE = 10;
    private static final int MAX_TRANSACTIONS = 5000;

    private static final float PAGE_WIDTH = 841.89f;
    private static final float PAGE_HEIGHT = 595.28f;
    private static final float MARGIN = 32f;

    private static final float CONTENT_WIDTH =
            PAGE_WIDTH - (MARGIN * 2);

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

    private static final Color RED =
            new Color(190, 18, 60);

    private static final Color WHITE = Color.WHITE;

    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd MMM yyyy HH:mm",
                    Locale.ENGLISH
            );

    private static final DateTimeFormatter FILE_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd");

    private static final SecureRandom SECURE_RANDOM =
            new SecureRandom();

    private final TransactionService transactionService;

    // ==========================================
    // 2. CONSTRUCTOR
    // ==========================================

    public StatementService(
            TransactionService transactionService
    ) {
        this.transactionService = transactionService;
    }

    // ==========================================
    // 3. STATEMENT PREVIEW
    // ==========================================

    public StatementData getStatementPreview(
            Long accountId,
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {

        StatementData statement =
                transactionService.getBankStatement(
                        accountId,
                        startDate,
                        endDate
                );

        validateStatement(statement);

        return statement;
    }

    // ==========================================
    // 4. GENERATE STANDARD PDF
    // ==========================================

    public StatementPdf generateStatementPdf(
            Long accountId,
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {

        StatementData statement =
                getStatementPreview(
                        accountId,
                        startDate,
                        endDate
                );

        return createPdf(statement, null);
    }

    // ==========================================
    // 5. GENERATE PASSWORD PROTECTED PDF
    // ==========================================

    public StatementPdf generateProtectedStatementPdf(
            Long accountId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String password
    ) {

        validatePassword(password);

        StatementData statement =
                getStatementPreview(
                        accountId,
                        startDate,
                        endDate
                );

        return createPdf(statement, password);
    }

    // ==========================================
    // 6. SECURE PASSWORD VALIDATION
    // ==========================================

    private void validatePassword(String password) {

        if (password == null) {

            throw new IllegalArgumentException(
                    "PDF password is required."
            );
        }

        if (password.length() < 12
                || password.length() > 64) {

            throw new IllegalArgumentException(
                    "PDF password must contain 12 to 64 characters."
            );
        }

        if (!password.matches("[\\x21-\\x7E]+")) {

            throw new IllegalArgumentException(
                    "PDF password contains unsupported characters."
            );
        }

        boolean uppercase =
                password.matches(".*[A-Z].*");

        boolean lowercase =
                password.matches(".*[a-z].*");

        boolean digit =
                password.matches(".*[0-9].*");

        boolean special =
                password.matches(".*[^A-Za-z0-9].*");

        if (!uppercase
                || !lowercase
                || !digit
                || !special) {

            throw new IllegalArgumentException(
                    "PDF password must contain uppercase, lowercase, "
                    + "number and special characters."
            );
        }
    }

    // ==========================================
    // 7. CREDIT TRANSACTION IDENTIFICATION
    // ==========================================

    private boolean isCreditTransaction(String type) {

        return "DEPOSIT".equals(type)
                || "TRANSFER_IN".equals(type);
    }

    // ==========================================
    // 8. DEBIT TRANSACTION IDENTIFICATION
    // ==========================================

    private boolean isDebitTransaction(String type) {

        return "WITHDRAWAL".equals(type)
                || "TRANSFER_OUT".equals(type);
    }

    // ==========================================
    // 9. TRANSACTION TYPE LABEL
    // ==========================================

    private String transactionTypeLabel(String type) {

        if (type == null) {

            throw new IllegalStateException(
                    "Transaction type is missing."
            );
        }

        return switch (type) {

            case "DEPOSIT" -> "DEPOSIT";

            case "WITHDRAWAL" -> "WITHDRAWAL";

            case "TRANSFER_IN" -> "TRANSFER IN";

            case "TRANSFER_OUT" -> "TRANSFER OUT";

            default -> throw new IllegalStateException(
                    "Unsupported transaction type."
            );
        };
    }

    // ==========================================
    // 10. DEFAULT TRANSACTION DESCRIPTION
    // ==========================================

    private String defaultTransactionDescription(
            String type
    ) {

        if (type == null) {

            throw new IllegalStateException(
                    "Transaction type is missing."
            );
        }

        return switch (type) {

            case "DEPOSIT" ->
                    "Money deposited";

            case "WITHDRAWAL" ->
                    "Money withdrawn";

            case "TRANSFER_IN" ->
                    "Money received";

            case "TRANSFER_OUT" ->
                    "Money transferred";

            default -> throw new IllegalStateException(
                    "Unsupported transaction type."
            );
        };
    }

    // ==========================================
    // 11. STATEMENT VALIDATION
    // ==========================================

    private void validateStatement(
            StatementData statement
    ) {

        if (statement == null) {

            throw new IllegalStateException(
                    "Statement data unavailable."
            );
        }

        if (statement.accountId() == null
                || statement.accountId() <= 0) {

            throw new IllegalStateException(
                    "Invalid statement account."
            );
        }

        if (!CURRENCY.equals(statement.currency())) {

            throw new IllegalStateException(
                    "Unsupported statement currency."
            );
        }

        if (statement.customerName() == null
                || statement.customerName().isBlank()) {

            throw new IllegalStateException(
                    "Invalid customer information."
            );
        }

        if (statement.maskedAccountNumber() == null
                || !statement.maskedAccountNumber()
                        .matches("^XXXX XXXX \\d{4}$")) {

            throw new IllegalStateException(
                    "Invalid masked account number."
            );
        }

        if (!"SAVINGS".equals(statement.accountType())
                && !"CURRENT".equals(statement.accountType())) {

            throw new IllegalStateException(
                    "Invalid account type."
            );
        }

        if (statement.statementReference() == null
                || !statement.statementReference()
                        .matches("^NEXA-STMT-[A-F0-9]{32}$")) {

            throw new IllegalStateException(
                    "Invalid statement reference."
            );
        }

        if (statement.startDate() == null
                || statement.endDate() == null
                || statement.generatedAt() == null
                || !statement.startDate()
                        .isBefore(statement.endDate())) {

            throw new IllegalStateException(
                    "Invalid statement period."
            );
        }

        if (statement.transactions() == null
                || statement.transactions().size()
                        > MAX_TRANSACTIONS) {

            throw new IllegalStateException(
                    "Statement transaction limit exceeded."
            );
        }

        if (statement.totalTransactions()
                != statement.transactions().size()) {

            throw new IllegalStateException(
                    "Statement transaction count mismatch."
            );
        }

        if (statement.creditCount() < 0
                || statement.debitCount() < 0
                || statement.creditCount() > MAX_TRANSACTIONS
                || statement.debitCount() > MAX_TRANSACTIONS
                || statement.creditCount()
                        + statement.debitCount()
                        != statement.totalTransactions()) {

            throw new IllegalStateException(
                    "Invalid statement credit or debit count."
            );
        }

        BigDecimal opening =
                validateMoney(statement.openingBalance());

        BigDecimal credits =
                validateMoney(statement.totalCredits());

        BigDecimal debits =
                validateMoney(statement.totalDebits());

        BigDecimal closing =
                validateMoney(statement.closingBalance());

        BigDecimal calculatedClosing =
                opening.add(credits).subtract(debits);

        if (calculatedClosing.compareTo(closing) != 0) {

            throw new IllegalStateException(
                    "Statement balance verification failed."
            );
        }

        validateTransactionRows(statement);
    }

    // ==========================================
    // 12. VERIFY ALL TRANSACTION ROWS
    // ==========================================

    private void validateTransactionRows(
            StatementData statement
    ) {

        BigDecimal runningBalance =
                statement.openingBalance();

        BigDecimal calculatedCredits =
                BigDecimal.ZERO;

        BigDecimal calculatedDebits =
                BigDecimal.ZERO;

        long creditCount = 0;
        long debitCount = 0;

        LocalDateTime previousDate = null;

        Set<String> transactionReferences =
                new HashSet<>();

        for (StatementTransaction transaction :
                statement.transactions()) {

            if (transaction == null) {

                throw new IllegalStateException(
                        "Invalid statement transaction."
                );
            }

            if (!"COMPLETED".equals(
                    transaction.transactionStatus()
            )) {

                throw new IllegalStateException(
                        "Invalid transaction status."
                );
            }

            if (transaction.transactionReference() == null
                    || !transaction.transactionReference()
                            .matches("^NEXA-[A-F0-9]{32}$")) {

                throw new IllegalStateException(
                        "Invalid transaction reference."
                );
            }

            // Duplicate reference protection

            if (!transactionReferences.add(
                    transaction.transactionReference()
            )) {

                throw new IllegalStateException(
                        "Duplicate statement transaction reference."
                );
            }

            // Date range verification

            if (transaction.createdAt() == null
                    || transaction.createdAt()
                            .isBefore(statement.startDate())
                    || !transaction.createdAt()
                            .isBefore(statement.endDate())) {

                throw new IllegalStateException(
                        "Transaction outside statement period."
                );
            }

            if (previousDate != null
                    && transaction.createdAt()
                            .isBefore(previousDate)) {

                throw new IllegalStateException(
                        "Invalid transaction ordering."
                );
            }

            previousDate = transaction.createdAt();

            BigDecimal credit =
                    validateMoney(transaction.credit());

            BigDecimal debit =
                    validateMoney(transaction.debit());

            BigDecimal previous =
                    validateMoney(
                            transaction.previousBalance()
                    );

            BigDecimal updated =
                    validateMoney(
                            transaction.runningBalance()
                    );

            if (runningBalance.compareTo(previous) != 0) {

                throw new IllegalStateException(
                        "Transaction balance continuity failed."
                );
            }

            String type = transaction.transactionType();

            // DEPOSIT and TRANSFER_IN

            if (isCreditTransaction(type)) {

                if (credit.signum() <= 0
                        || debit.signum() != 0) {

                    throw new IllegalStateException(
                            "Invalid credit transaction."
                    );
                }

                creditCount++;

            // WITHDRAWAL and TRANSFER_OUT

            } else if (isDebitTransaction(type)) {

                if (debit.signum() <= 0
                        || credit.signum() != 0) {

                    throw new IllegalStateException(
                            "Invalid debit transaction."
                    );
                }

                debitCount++;

            } else {

                throw new IllegalStateException(
                        "Unsupported transaction type."
                );
            }

            BigDecimal expected =
                    previous.add(credit).subtract(debit);

            if (expected.signum() < 0
                    || expected.compareTo(updated) != 0) {

                throw new IllegalStateException(
                        "Transaction balance verification failed."
                );
            }

            runningBalance = updated;

            calculatedCredits =
                    calculatedCredits.add(credit);

            calculatedDebits =
                    calculatedDebits.add(debit);
        }

        // Independent financial verification

        if (runningBalance.compareTo(
                    statement.closingBalance()
                ) != 0

                || calculatedCredits.compareTo(
                    statement.totalCredits()
                ) != 0

                || calculatedDebits.compareTo(
                    statement.totalDebits()
                ) != 0

                || creditCount != statement.creditCount()

                || debitCount != statement.debitCount()

                || creditCount + debitCount
                        != statement.totalTransactions()) {

            throw new IllegalStateException(
                    "Statement financial verification failed."
            );
        }
    }

    // ==========================================
    // 13. FINANCIAL VALUE VALIDATION
    // ==========================================

    private BigDecimal validateMoney(BigDecimal amount) {

        if (amount == null || amount.signum() < 0) {

            throw new IllegalStateException(
                    "Invalid statement financial amount."
            );
        }

        try {

            return amount.setScale(
                    2,
                    RoundingMode.UNNECESSARY
            );

        } catch (ArithmeticException exception) {

            throw new IllegalStateException(
                    "Invalid financial precision."
            );
        }
    }

    // ==========================================
    // 14. PDF GENERATION ENGINE
    // ==========================================

    private StatementPdf createPdf(
            StatementData statement,
            String password
    ) {

        try (
                PDDocument document = new PDDocument();

                ByteArrayOutputStream output =
                        new ByteArrayOutputStream()
        ) {

            PDFont regular = new PDType1Font(
                    Standard14Fonts.FontName.HELVETICA
            );

            PDFont bold = new PDType1Font(
                    Standard14Fonts.FontName.HELVETICA_BOLD
            );

            configureMetadata(document);

            List<StatementTransaction> transactions =
                    statement.transactions();

            int totalPages = Math.max(
                    1,
                    (transactions.size()
                            + ROWS_PER_PAGE - 1)
                            / ROWS_PER_PAGE
            );

            for (int pageIndex = 0;
                 pageIndex < totalPages;
                 pageIndex++) {

                PDPage page = new PDPage(
                        new PDRectangle(
                                PAGE_WIDTH,
                                PAGE_HEIGHT
                        )
                );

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
                            bold,
                            statement
                    );

                    drawCustomerInformation(
                            stream,
                            regular,
                            bold,
                            statement
                    );

                    drawFinancialSummary(
                            stream,
                            regular,
                            bold,
                            statement
                    );

                    drawTransactionTable(
                            stream,
                            regular,
                            bold,
                            transactions,
                            pageIndex
                    );

                    drawFooter(
                            stream,
                            regular,
                            bold,
                            statement,
                            pageIndex + 1,
                            totalPages
                    );
                }
            }

            boolean protectedPdf = password != null;

            if (protectedPdf) {

                protectDocument(document, password);
            }

            document.save(output);

            byte[] pdfBytes = output.toByteArray();

            if (pdfBytes.length == 0) {

                throw new IllegalStateException(
                        "Generated PDF is empty."
                );
            }

            return new StatementPdf(
                    buildFileName(statement),
                    "application/pdf",
                    pdfBytes,
                    statement.statementReference(),
                    protectedPdf,
                    statement.generatedAt()
            );

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "Unable to generate bank statement PDF.",
                    exception
            );
        }
    }

    // ==========================================
    // 15. PDF METADATA
    // ==========================================

    private void configureMetadata(
            PDDocument document
    ) {

        PDDocumentInformation information =
                new PDDocumentInformation();

        information.setTitle(
                "NEXA BANK - Account Statement"
        );

        information.setAuthor(BANK_NAME);

        information.setCreator(
                "NEXA BANK Statement Service"
        );

        information.setSubject(
                "Educational Banking Simulation"
        );

        document.setDocumentInformation(information);
    }

    // ==========================================
    // 16. BANK HEADER
    // ==========================================

    private void drawHeader(
            PDPageContentStream stream,
            PDFont regular,
            PDFont bold,
            StatementData statement
    ) throws IOException {

        fillRectangle(
                stream,
                0,
                PAGE_HEIGHT - 85,
                PAGE_WIDTH,
                85,
                PRIMARY
        );

        fillRectangle(
                stream,
                MARGIN,
                PAGE_HEIGHT - 65,
                42,
                42,
                PURPLE
        );

        drawText(
                stream,
                bold,
                25,
                WHITE,
                MARGIN + 12,
                PAGE_HEIGHT - 53,
                "N"
        );

        drawText(
                stream,
                bold,
                23,
                WHITE,
                MARGIN + 55,
                PAGE_HEIGHT - 36,
                BANK_NAME
        );

        drawText(
                stream,
                regular,
                9,
                WHITE,
                MARGIN + 55,
                PAGE_HEIGHT - 53,
                "DIGITAL BANKING SIMULATION"
        );

        drawRightAlignedText(
                stream,
                bold,
                17,
                WHITE,
                PAGE_WIDTH - MARGIN,
                PAGE_HEIGHT - 36,
                "ACCOUNT STATEMENT"
        );

        drawRightAlignedText(
                stream,
                regular,
                8,
                WHITE,
                PAGE_WIDTH - MARGIN,
                PAGE_HEIGHT - 54,
                "Educational Use Only"
        );
    }

    // ==========================================
    // 17. CUSTOMER INFORMATION
    // ==========================================

    private void drawCustomerInformation(
            PDPageContentStream stream,
            PDFont regular,
            PDFont bold,
            StatementData statement
    ) throws IOException {

        float leftX = MARGIN;
        float rightX = PAGE_WIDTH / 2 + 10;
        float y = PAGE_HEIGHT - 107;

        drawText(
                stream,
                bold,
                11,
                PRIMARY,
                leftX,
                y,
                "ACCOUNT HOLDER INFORMATION"
        );

        drawText(
                stream,
                regular,
                9,
                MUTED,
                leftX,
                y - 19,
                "Customer Name"
        );

        drawFittedText(
                stream,
                bold,
                11,
                DARK,
                leftX,
                y - 34,
                statement.customerName(),
                355
        );

        drawText(
                stream,
                regular,
                9,
                MUTED,
                leftX,
                y - 51,
                "Account Number: "
                        + statement.maskedAccountNumber()
        );

        drawText(
                stream,
                regular,
                9,
                MUTED,
                leftX,
                y - 66,
                "Account Type: "
                        + accountTypeLabel(
                                statement.accountType()
                        )
        );

        drawText(
                stream,
                bold,
                11,
                PRIMARY,
                rightX,
                y,
                "STATEMENT INFORMATION"
        );

        drawText(
                stream,
                regular,
                9,
                MUTED,
                rightX,
                y - 19,
                "Statement Period"
        );

        String period =
                statement.startDate()
                        .format(DATE_TIME_FORMAT)

                + " to "

                + statement.endDate()
                        .format(DATE_TIME_FORMAT)

                + " (exclusive)";

        drawFittedText(
                stream,
                bold,
                9,
                DARK,
                rightX,
                y - 34,
                period,
                370
        );

        drawFittedText(
                stream,
                regular,
                8,
                MUTED,
                rightX,
                y - 51,
                "Reference: "
                        + statement.statementReference(),
                370
        );

        drawText(
                stream,
                regular,
                9,
                MUTED,
                rightX,
                y - 66,
                "Generated: "
                        + statement.generatedAt()
                                .format(DATE_TIME_FORMAT)
        );
    }

    // ==========================================
    // 18. FINANCIAL SUMMARY
    // ==========================================

    private void drawFinancialSummary(
            PDPageContentStream stream,
            PDFont regular,
            PDFont bold,
            StatementData statement
    ) throws IOException {

        float gap = 10;

        float width =
                (CONTENT_WIDTH - gap * 3) / 4;

        float y = PAGE_HEIGHT - 238;

        drawSummaryCard(
                stream,
                regular,
                bold,
                MARGIN,
                y,
                width,
                "Opening Balance",
                statement.openingBalance(),
                PRIMARY
        );

        drawSummaryCard(
                stream,
                regular,
                bold,
                MARGIN + width + gap,
                y,
                width,
                "Total Credits",
                statement.totalCredits(),
                GREEN
        );

        drawSummaryCard(
                stream,
                regular,
                bold,
                MARGIN + (width + gap) * 2,
                y,
                width,
                "Total Debits",
                statement.totalDebits(),
                RED
        );

        drawSummaryCard(
                stream,
                regular,
                bold,
                MARGIN + (width + gap) * 3,
                y,
                width,
                "Closing Balance",
                statement.closingBalance(),
                PRIMARY
        );

        long incomingTransfers =
                statement.transactions()
                        .stream()
                        .filter(transaction ->
                                "TRANSFER_IN".equals(
                                        transaction.transactionType()
                                )
                        )
                        .count();

        long outgoingTransfers =
                statement.transactions()
                        .stream()
                        .filter(transaction ->
                                "TRANSFER_OUT".equals(
                                        transaction.transactionType()
                                )
                        )
                        .count();

        String summary =
                "Transactions: "
                        + statement.totalTransactions()

                + "   |   Credits: "
                        + statement.creditCount()

                + "   |   Debits: "
                        + statement.debitCount()

                + "   |   Transfers In: "
                        + incomingTransfers

                + "   |   Transfers Out: "
                        + outgoingTransfers;

        drawFittedText(
                stream,
                regular,
                9,
                MUTED,
                MARGIN,
                y - 17,
                summary,
                CONTENT_WIDTH
        );
    }

    // ==========================================
    // 19. SUMMARY CARD
    // ==========================================

    private void drawSummaryCard(
            PDPageContentStream stream,
            PDFont regular,
            PDFont bold,
            float x,
            float y,
            float width,
            String label,
            BigDecimal amount,
            Color amountColor
    ) throws IOException {

        fillRectangle(
                stream,
                x,
                y,
                width,
                53,
                LIGHT
        );

        strokeRectangle(
                stream,
                x,
                y,
                width,
                53,
                BORDER
        );

        drawText(
                stream,
                regular,
                9,
                MUTED,
                x + 12,
                y + 35,
                label
        );

        drawFittedText(
                stream,
                bold,
                13,
                amountColor,
                x + 12,
                y + 14,
                formatMoney(amount),
                width - 24
        );
    }

    // ==========================================
    // 20. TRANSACTION TABLE
    // ==========================================

    private void drawTransactionTable(
            PDPageContentStream stream,
            PDFont regular,
            PDFont bold,
            List<StatementTransaction> transactions,
            int pageIndex
    ) throws IOException {

        float top = PAGE_HEIGHT - 272;
        float headerHeight = 22;
        float rowHeight = 23;

        float[] widths = {

                100,
                220,
                90,
                120,
                120,
                CONTENT_WIDTH - 650
        };

        String[] headers = {

                "DATE & TIME",
                "REFERENCE / DESCRIPTION",
                "TYPE",
                "CREDIT (INR)",
                "DEBIT (INR)",
                "BALANCE (INR)"
        };

        fillRectangle(
                stream,
                MARGIN,
                top - headerHeight,
                CONTENT_WIDTH,
                headerHeight,
                PRIMARY
        );

        float x = MARGIN;

        for (int i = 0; i < headers.length; i++) {

            drawFittedText(
                    stream,
                    bold,
                    8,
                    WHITE,
                    x + 7,
                    top - 14,
                    headers[i],
                    widths[i] - 14
            );

            x += widths[i];
        }

        int start = pageIndex * ROWS_PER_PAGE;

        int end = Math.min(
                start + ROWS_PER_PAGE,
                transactions.size()
        );

        float rowTop = top - headerHeight;

        if (transactions.isEmpty()) {

            fillRectangle(
                    stream,
                    MARGIN,
                    rowTop - 35,
                    CONTENT_WIDTH,
                    35,
                    LIGHT
            );

            drawText(
                    stream,
                    regular,
                    11,
                    MUTED,
                    MARGIN + 15,
                    rowTop - 21,
                    "No transactions during the selected period."
            );

            return;
        }

        for (int i = start; i < end; i++) {

            StatementTransaction transaction =
                    transactions.get(i);

            float rowBottom = rowTop - rowHeight;

            if ((i - start) % 2 == 0) {

                fillRectangle(
                        stream,
                        MARGIN,
                        rowBottom,
                        CONTENT_WIDTH,
                        rowHeight,
                        LIGHT
                );
            }

            drawLine(
                    stream,
                    MARGIN,
                    rowBottom,
                    PAGE_WIDTH - MARGIN,
                    rowBottom,
                    BORDER
            );

            drawTransactionRow(
                    stream,
                    regular,
                    bold,
                    transaction,
                    widths,
                    rowTop
            );

            rowTop = rowBottom;
        }
    }

    // ==========================================
    // 21. UPGRADED TRANSACTION ROW
    // ==========================================

    private void drawTransactionRow(
            PDPageContentStream stream,
            PDFont regular,
            PDFont bold,
            StatementTransaction transaction,
            float[] widths,
            float rowTop
    ) throws IOException {

        float x = MARGIN;

        String type = transaction.transactionType();

        boolean creditTransaction =
                isCreditTransaction(type);

        boolean debitTransaction =
                isDebitTransaction(type);

        if (!creditTransaction && !debitTransaction) {

            throw new IllegalStateException(
                    "Unsupported PDF transaction type."
            );
        }

        // Date and time

        drawFittedText(
                stream,
                regular,
                8,
                DARK,
                x + 7,
                rowTop - 14,
                transaction.createdAt()
                        .format(DATE_TIME_FORMAT),
                widths[0] - 14
        );

        x += widths[0];

        // Transaction reference

        drawFittedText(
                stream,
                bold,
                7.5f,
                PRIMARY,
                x + 7,
                rowTop - 9,
                transaction.transactionReference(),
                widths[1] - 14
        );

        // Transaction description

        String description =
                transaction.description();

        if (description == null
                || description.isBlank()) {

            description =
                    defaultTransactionDescription(type);
        }

        drawTruncatedText(
                stream,
                regular,
                7,
                MUTED,
                x + 7,
                rowTop - 18,
                description,
                widths[1] - 14
        );

        x += widths[1];

        // All four transaction types

        drawFittedText(
                stream,
                bold,
                8,
                creditTransaction ? GREEN : RED,
                x + 7,
                rowTop - 14,
                transactionTypeLabel(type),
                widths[2] - 14
        );

        x += widths[2];

        // Credit amount

        drawRightFittedText(
                stream,
                regular,
                8,
                GREEN,
                x + widths[3] - 7,
                rowTop - 14,
                transaction.credit().signum() == 0
                        ? "-"
                        : formatAmount(transaction.credit()),
                widths[3] - 14
        );

        x += widths[3];

        // Debit amount

        drawRightFittedText(
                stream,
                regular,
                8,
                RED,
                x + widths[4] - 7,
                rowTop - 14,
                transaction.debit().signum() == 0
                        ? "-"
                        : formatAmount(transaction.debit()),
                widths[4] - 14
        );

        x += widths[4];

        // Running balance

        drawRightFittedText(
                stream,
                bold,
                8,
                DARK,
                x + widths[5] - 7,
                rowTop - 14,
                formatAmount(
                        transaction.runningBalance()
                ),
                widths[5] - 14
        );
    }

    // ==========================================
    // 22. FOOTER AND PAGE NUMBER
    // ==========================================

    private void drawFooter(
            PDPageContentStream stream,
            PDFont regular,
            PDFont bold,
            StatementData statement,
            int pageNumber,
            int totalPages
    ) throws IOException {

        drawLine(
                stream,
                MARGIN,
                65,
                PAGE_WIDTH - MARGIN,
                65,
                BORDER
        );

        drawText(
                stream,
                bold,
                8,
                PRIMARY,
                MARGIN,
                51,
                "NEXA BANK - Computer Generated Statement"
        );

        drawText(
                stream,
                regular,
                7,
                MUTED,
                MARGIN,
                39,
                "Educational banking simulation. "
                + "Not an official bank statement. "
                + "No real money is involved."
        );

        drawText(
                stream,
                regular,
                7,
                MUTED,
                MARGIN,
                27,
                "Amounts are in INR. "
                + "Data reflects the statement generation time. "
                + "Descriptions may be shortened."
        );

        drawRightAlignedText(
                stream,
                bold,
                8,
                PRIMARY,
                PAGE_WIDTH - MARGIN,
                51,
                "Page " + pageNumber + " of " + totalPages
        );

        drawRightAlignedText(
                stream,
                regular,
                7,
                MUTED,
                PAGE_WIDTH - MARGIN,
                27,
                statement.generatedAt()
                        .format(DATE_TIME_FORMAT)
        );
    }

    // ==========================================
    // 23. AES-256 PDF ENCRYPTION
    // ==========================================

    private void protectDocument(
            PDDocument document,
            String userPassword
    ) throws IOException {

        byte[] randomBytes = new byte[32];

        SECURE_RANDOM.nextBytes(randomBytes);

        String ownerPassword =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(randomBytes);

        AccessPermission permission =
                new AccessPermission();

        permission.setCanPrint(true);
        permission.setCanPrintFaithful(true);

        permission.setCanModify(false);
        permission.setCanModifyAnnotations(false);
        permission.setCanExtractContent(false);
        permission.setCanAssembleDocument(false);
        permission.setCanFillInForm(false);

        StandardProtectionPolicy policy =
                new StandardProtectionPolicy(
                        ownerPassword,
                        userPassword,
                        permission
                );

        policy.setEncryptionKeyLength(256);
        policy.setPreferAES(true);

        document.protect(policy);
    }

    // ==========================================
    // 24. FINANCIAL FORMATTING
    // ==========================================

    private String formatMoney(BigDecimal amount) {

        return "INR " + formatAmount(amount);
    }

    private String formatAmount(BigDecimal amount) {

        BigDecimal normalized =
                amount.setScale(
                        2,
                        RoundingMode.UNNECESSARY
                );

        String[] parts =
                normalized.toPlainString()
                        .split("\\.");

        String whole = parts[0];
        String fraction = parts[1];

        boolean negative = whole.startsWith("-");

        if (negative) {

            whole = whole.substring(1);
        }

        if (whole.length() <= 3) {

            return (negative ? "-" : "")
                    + whole + "." + fraction;
        }

        String lastThree =
                whole.substring(whole.length() - 3);

        String remaining =
                whole.substring(0, whole.length() - 3);

        List<String> groups = new ArrayList<>();

        groups.add(lastThree);

        while (!remaining.isEmpty()) {

            int index = Math.max(
                    0,
                    remaining.length() - 2
            );

            groups.add(
                    0,
                    remaining.substring(index)
            );

            remaining =
                    remaining.substring(0, index);
        }

        return (negative ? "-" : "")
                + String.join(",", groups)
                + "." + fraction;
    }

    // ==========================================
    // 25. ACCOUNT TYPE LABEL
    // ==========================================

    private String accountTypeLabel(
            String accountType
    ) {

        return switch (accountType) {

            case "SAVINGS" -> "Savings Account";

            case "CURRENT" -> "Current Account";

            default -> "Unknown Account";
        };
    }

    // ==========================================
    // 26. PDF FILE NAME
    // ==========================================

    private String buildFileName(
            StatementData statement
    ) {

        String masked =
                statement.maskedAccountNumber();

        String lastFour =
                masked.substring(masked.length() - 4);

        return "NEXA-BANK-Statement-"

                + lastFour

                + "-"

                + statement.startDate()
                        .format(FILE_DATE_FORMAT)

                + "-"

                + statement.endDate()
                        .minusNanos(1)
                        .format(FILE_DATE_FORMAT)

                + ".pdf";
    }

    // ==========================================
    // 27. SAFE PDF TEXT
    // ==========================================

    private String safeText(String value) {

        if (value == null) {

            return "-";
        }

        StringBuilder result =
                new StringBuilder();

        value.codePoints().forEach(codePoint -> {

            if (Character.isWhitespace(codePoint)) {

                result.append(' ');

            } else if (codePoint >= 32
                    && codePoint <= 126) {

                result.appendCodePoint(codePoint);

            } else {

                result.append('?');
            }
        });

        return result.toString().trim();
    }

    // ==========================================
    // 28. PDF TEXT DRAWING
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

        stream.showText(safeText(value));

        stream.endText();
    }

    private float textWidth(
            PDFont font,
            float size,
            String text
    ) throws IOException {

        return font.getStringWidth(
                safeText(text)
        ) / 1000f * size;
    }

    private void drawRightAlignedText(
            PDPageContentStream stream,
            PDFont font,
            float size,
            Color color,
            float rightX,
            float y,
            String value
    ) throws IOException {

        float width =
                textWidth(font, size, value);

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

    private float fittedSize(
            PDFont font,
            float size,
            String value,
            float maxWidth
    ) throws IOException {

        float width =
                textWidth(font, size, value);

        if (width <= maxWidth || width == 0) {

            return size;
        }

        return size * maxWidth / width;
    }

    private void drawFittedText(
            PDPageContentStream stream,
            PDFont font,
            float size,
            Color color,
            float x,
            float y,
            String value,
            float maxWidth
    ) throws IOException {

        float actualSize =
                fittedSize(
                        font,
                        size,
                        value,
                        maxWidth
                );

        drawText(
                stream,
                font,
                actualSize,
                color,
                x,
                y,
                value
        );
    }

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

        float actualSize =
                fittedSize(
                        font,
                        size,
                        value,
                        maxWidth
                );

        drawRightAlignedText(
                stream,
                font,
                actualSize,
                color,
                rightX,
                y,
                value
        );
    }

    private void drawTruncatedText(
            PDPageContentStream stream,
            PDFont font,
            float size,
            Color color,
            float x,
            float y,
            String value,
            float maxWidth
    ) throws IOException {

        String text = safeText(value);

        if (textWidth(font, size, text) > maxWidth) {

            while (!text.isEmpty()
                    && textWidth(
                            font,
                            size,
                            text + "..."
                    ) > maxWidth) {

                text = text.substring(
                        0,
                        text.length() - 1
                );
            }

            text += "...";
        }

        drawText(
                stream,
                font,
                size,
                color,
                x,
                y,
                text
        );
    }

    // ==========================================
    // 29. PDF SHAPES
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
    // 30. IMMUTABLE PDF RESPONSE
    // ==========================================

    public record StatementPdf(

            String fileName,

            String contentType,

            byte[] content,

            String statementReference,

            boolean passwordProtected,

            LocalDateTime generatedAt

    ) {

        public StatementPdf {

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
    }
}

/* ==========================================
   END OF NEXA BANK STATEMENT SERVICE
========================================== */

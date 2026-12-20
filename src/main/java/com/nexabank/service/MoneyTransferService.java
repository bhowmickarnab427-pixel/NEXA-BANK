package com.nexabank.service;

import com.nexabank.event.TransferCompletedEvent;

import com.nexabank.model.BankAccount;
import com.nexabank.model.MoneyTransfer;
import com.nexabank.model.MoneyTransfer.TransferType;
import com.nexabank.model.Transaction;
import com.nexabank.model.Transaction.TransactionType;
import com.nexabank.model.User;

import com.nexabank.repository.BankAccountRepository;
import com.nexabank.repository.MoneyTransferRepository;
import com.nexabank.repository.TransactionRepository;
import com.nexabank.repository.UserRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class MoneyTransferService {

    // ==========================================
    // 1. TRANSFER CONFIGURATION
    // ==========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                    MoneyTransferService.class
            );

    private static final BigDecimal MAX_TRANSFER_AMOUNT =
            new BigDecimal("1000000.00");

    private static final BigDecimal MAX_ACCOUNT_BALANCE =
            new BigDecimal("99999999999999999.99");

    private static final String CURRENCY = "INR";

    private static final String BANK_IFSC =
            "NEXA0000001";

    // ==========================================
    // 2. DEPENDENCIES
    // ==========================================

    private final BankAccountRepository
            bankAccountRepository;

    private final MoneyTransferRepository
            moneyTransferRepository;

    private final TransactionRepository
            transactionRepository;

    private final UserRepository
            userRepository;

    private final ApplicationEventPublisher
            eventPublisher;

    @PersistenceContext
    private EntityManager entityManager;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public MoneyTransferService(
            BankAccountRepository bankAccountRepository,
            MoneyTransferRepository moneyTransferRepository,
            TransactionRepository transactionRepository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {

        this.bankAccountRepository =
                bankAccountRepository;

        this.moneyTransferRepository =
                moneyTransferRepository;

        this.transactionRepository =
                transactionRepository;

        this.userRepository =
                userRepository;

        this.eventPublisher =
                eventPublisher;
    }

    // ==========================================
    // 4. OWN ACCOUNT TRANSFER
    // INTERNAL ENGINE - OTP REQUIRED BEFORE CALL
    // ==========================================

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = Exception.class
    )
    public TransferResponse transferToOwnAccount(
            Long senderAccountId,
            Long receiverAccountId,
            BigDecimal amount,
            String idempotencyKey,
            String description
    ) {

        validateAccountId(senderAccountId);
        validateAccountId(receiverAccountId);

        return processTransfer(
                senderAccountId,
                receiverAccountId,
                null,
                null,
                amount,
                idempotencyKey,
                description,
                TransferType.OWN_ACCOUNT
        );
    }

    // ==========================================
    // 5. OTHER CUSTOMER TRANSFER
    // INTERNAL ENGINE - OTP REQUIRED BEFORE CALL
    // ==========================================

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = Exception.class
    )
    public TransferResponse transferToCustomer(
            Long senderAccountId,
            String receiverAccountNumber,
            String ifscCode,
            BigDecimal amount,
            String idempotencyKey,
            String description
    ) {

        validateAccountId(senderAccountId);

        String accountNumber =
                normalizeAccountNumber(
                        receiverAccountNumber
                );

        String normalizedIfsc =
                normalizeIfsc(ifscCode);

        return processTransfer(
                senderAccountId,
                null,
                accountNumber,
                normalizedIfsc,
                amount,
                idempotencyKey,
                description,
                TransferType.OTHER_CUSTOMER
        );
    }

    // ==========================================
    // 6. ATOMIC MONEY TRANSFER ENGINE
    // ==========================================

    private TransferResponse processTransfer(
            Long senderAccountId,
            Long receiverAccountId,
            String receiverAccountNumber,
            String ifscCode,
            BigDecimal requestedAmount,
            String requestedIdempotencyKey,
            String requestedDescription,
            TransferType requestedType
    ) {

        BigDecimal amount =
                validateAmount(requestedAmount);

        String idempotencyKey =
                normalizeIdempotencyKey(
                        requestedIdempotencyKey
                );

        String description =
                normalizeDescription(
                        requestedDescription
                );

        // --------------------------------------
        // Identify authenticated customer
        // --------------------------------------

        User authenticatedUser =
                getAuthenticatedUser();

        Long customerId =
                authenticatedUser.getId();

        // --------------------------------------
        // Verify sender account ownership
        // --------------------------------------

        bankAccountRepository
                .findByIdAndUser_Id(
                        senderAccountId,
                        customerId
                )
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Sender account unavailable."
                        )
                );

        // --------------------------------------
        // Locate receiver account
        // --------------------------------------

        BankAccount receiverCandidate;

        if (requestedType == TransferType.OWN_ACCOUNT) {

            receiverCandidate =
                    bankAccountRepository
                            .findByIdAndUser_Id(
                                    receiverAccountId,
                                    customerId
                            )
                            .orElseThrow(() ->
                                    new IllegalArgumentException(
                                            "Receiver account unavailable."
                                    )
                            );

        } else {

            receiverCandidate =
                    bankAccountRepository
                            .findReceiverAccount(
                                    receiverAccountNumber,
                                    ifscCode
                            )
                            .orElseThrow(() ->
                                    new IllegalArgumentException(
                                            "Receiver account unavailable."
                                    )
                            );
        }

        Long resolvedReceiverId =
                receiverCandidate.getId();

        Long receiverCustomerId =
                receiverCandidate.getUser().getId();

        validateAccountId(resolvedReceiverId);
        validateAccountId(receiverCustomerId);

        if (Objects.equals(
                senderAccountId,
                resolvedReceiverId
        )) {

            throw new IllegalArgumentException(
                    "Sender and receiver accounts must be different."
            );
        }

        // --------------------------------------
        // Lock customers in ascending ID order
        // --------------------------------------

        Long firstCustomerId =
                Math.min(
                        customerId,
                        receiverCustomerId
                );

        Long secondCustomerId =
                Math.max(
                        customerId,
                        receiverCustomerId
                );

        User firstCustomer =
                lockCustomer(firstCustomerId);

        User secondCustomer =
                firstCustomerId.equals(secondCustomerId)
                        ? firstCustomer
                        : lockCustomer(secondCustomerId);

        User senderCustomer =
                customerId.equals(firstCustomerId)
                        ? firstCustomer
                        : secondCustomer;

        User receiverCustomer =
                receiverCustomerId.equals(firstCustomerId)
                        ? firstCustomer
                        : secondCustomer;

        validateCustomer(senderCustomer);

        validateAuthenticatedRole(senderCustomer);

        // --------------------------------------
        // Lock accounts in ascending ID order
        // --------------------------------------

        List<BankAccount> lockedAccounts =
                bankAccountRepository
                        .lockTransferAccounts(
                                senderAccountId,
                                resolvedReceiverId
                        );

        if (lockedAccounts.size() != 2) {

            throw new IllegalStateException(
                    "Transfer accounts unavailable."
            );
        }

        // --------------------------------------
        // Refresh latest database account state
        // --------------------------------------

        for (BankAccount account : lockedAccounts) {

            entityManager.refresh(
                    account,
                    LockModeType.PESSIMISTIC_WRITE
            );
        }

        BankAccount sender =
                lockedAccounts.stream()
                        .filter(account ->
                                senderAccountId.equals(
                                        account.getId()
                                )
                        )
                        .findFirst()
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Sender account unavailable."
                                )
                        );

        BankAccount receiver =
                lockedAccounts.stream()
                        .filter(account ->
                                resolvedReceiverId.equals(
                                        account.getId()
                                )
                        )
                        .findFirst()
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Receiver account unavailable."
                                )
                        );

        // --------------------------------------
        // Revalidate sender ownership
        // --------------------------------------

        if (sender.getUser() == null
                || !Objects.equals(
                        sender.getUser().getId(),
                        customerId
                )) {

            throw new SecurityException(
                    "Sender account ownership verification failed."
            );
        }

        // --------------------------------------
        // Revalidate receiver ownership
        // --------------------------------------

        if (receiver.getUser() == null
                || !Objects.equals(
                        receiver.getUser().getId(),
                        receiverCustomerId
                )) {

            throw new IllegalStateException(
                    "Receiver account unavailable."
            );
        }

        // --------------------------------------
        // Revalidate receiver account details
        // --------------------------------------

        if (requestedType == TransferType.OTHER_CUSTOMER
                && (!Objects.equals(
                        receiverAccountNumber,
                        receiver.getAccountNumber()
                )
                || !Objects.equals(
                        ifscCode,
                        receiver.getIfscCode()
                ))) {

            throw new IllegalStateException(
                    "Receiver account unavailable."
            );
        }

        // --------------------------------------
        // Determine actual transfer type
        // --------------------------------------

        TransferType actualType =
                Objects.equals(
                        customerId,
                        receiverCustomerId
                )
                        ? TransferType.OWN_ACCOUNT
                        : TransferType.OTHER_CUSTOMER;

        if (actualType != requestedType) {

            throw new IllegalArgumentException(
                    "Incorrect transfer type selected."
            );
        }

        // --------------------------------------
        // Duplicate transfer protection
        // --------------------------------------

        Optional<MoneyTransfer> existingTransfer =
                moneyTransferRepository
                        .findByInitiatedByAndIdempotencyKey(
                                customerId,
                                idempotencyKey
                        );

        if (existingTransfer.isPresent()) {

            MoneyTransfer previousTransfer =
                    existingTransfer.get();

            validateDuplicateRequest(
                    previousTransfer,
                    senderAccountId,
                    resolvedReceiverId,
                    amount,
                    actualType,
                    description
            );

            // No duplicate debit or credit.
            // No duplicate notification email.

            return buildTransferResponse(
                    previousTransfer,
                    sender,
                    receiver,
                    true
            );
        }

        // --------------------------------------
        // Validate both customers and accounts
        // --------------------------------------

        validateCustomer(receiverCustomer);

        validateAccount(sender);
        validateAccount(receiver);

        // --------------------------------------
        // Read latest locked account balances
        // --------------------------------------

        BigDecimal senderPreviousBalance =
                normalizeBalance(
                        sender.getBalance()
                );

        BigDecimal receiverPreviousBalance =
                normalizeBalance(
                        receiver.getBalance()
                );

        // --------------------------------------
        // Insufficient balance protection
        // --------------------------------------

        if (senderPreviousBalance.compareTo(amount) < 0) {

            throw new IllegalStateException(
                    "Insufficient account balance."
            );
        }

        BigDecimal expectedSenderBalance =
                senderPreviousBalance.subtract(amount);

        BigDecimal expectedReceiverBalance =
                receiverPreviousBalance.add(amount);

        normalizeBalance(expectedSenderBalance);
        normalizeBalance(expectedReceiverBalance);

        // --------------------------------------
        // Generate unique transfer references
        // --------------------------------------

        String transferReference =
                generateTransferReference();

        String senderTransactionReference =
                generateTransactionReference();

        String receiverTransactionReference;

        do {

            receiverTransactionReference =
                    generateTransactionReference();

        } while (
                senderTransactionReference.equals(
                        receiverTransactionReference
                )
        );

        String senderLedgerKey =
                UUID.randomUUID().toString();

        String receiverLedgerKey =
                UUID.randomUUID().toString();

        // --------------------------------------
        // Atomic debit and credit
        // --------------------------------------

        sender.withdraw(amount);

        receiver.deposit(amount);

        BigDecimal senderUpdatedBalance =
                normalizeBalance(
                        sender.getBalance()
                );

        BigDecimal receiverUpdatedBalance =
                normalizeBalance(
                        receiver.getBalance()
                );

        // --------------------------------------
        // Verify financial consistency
        // --------------------------------------

        validateFinancialConsistency(
                senderPreviousBalance,
                receiverPreviousBalance,
                senderUpdatedBalance,
                receiverUpdatedBalance,
                amount
        );

        // --------------------------------------
        // Create sender ledger entry
        // --------------------------------------

        Transaction senderTransaction =
                new Transaction(
                        sender,
                        senderTransactionReference,
                        senderLedgerKey,
                        TransactionType.TRANSFER_OUT,
                        amount,
                        senderPreviousBalance,
                        senderUpdatedBalance,
                        "Money Sent - " + transferReference
                );

        senderTransaction =
                transactionRepository.saveAndFlush(
                        senderTransaction
                );

        // --------------------------------------
        // Create receiver ledger entry
        // --------------------------------------

        Transaction receiverTransaction =
                new Transaction(
                        receiver,
                        receiverTransactionReference,
                        receiverLedgerKey,
                        TransactionType.TRANSFER_IN,
                        amount,
                        receiverPreviousBalance,
                        receiverUpdatedBalance,
                        "Money Received - " + transferReference
                );

        receiverTransaction =
                transactionRepository.saveAndFlush(
                        receiverTransaction
                );

        // --------------------------------------
        // Create master transfer record
        // --------------------------------------

        MoneyTransfer transfer =
                new MoneyTransfer(
                        sender.getId(),
                        receiver.getId(),
                        customerId,
                        transferReference,
                        idempotencyKey,
                        amount,
                        actualType,
                        senderTransaction.getId(),
                        receiverTransaction.getId(),
                        description
                );

        MoneyTransfer savedTransfer =
                moneyTransferRepository.saveAndFlush(
                        transfer
                );

        // --------------------------------------
        // Flush all pending database changes
        // --------------------------------------

        entityManager.flush();

        // --------------------------------------
        // Prepare completed transfer response
        // --------------------------------------

        TransferResponse response =
                buildTransferResponse(
                        savedTransfer,
                        sender,
                        receiver,
                        false
                );

        // --------------------------------------
        // Publish transfer notification event
        // Email delivery occurs AFTER_COMMIT
        // --------------------------------------

        publishTransferNotification(
                savedTransfer,
                senderCustomer,
                receiverCustomer,
                sender,
                receiver,
                senderPreviousBalance,
                receiverPreviousBalance,
                senderUpdatedBalance,
                receiverUpdatedBalance,
                senderTransactionReference,
                receiverTransactionReference
        );

        return response;
    }

    // ==========================================
    // 7. AUTOMATIC TRANSFER EMAIL EVENT
    // ==========================================

    private void publishTransferNotification(
            MoneyTransfer transfer,
            User senderCustomer,
            User receiverCustomer,
            BankAccount sender,
            BankAccount receiver,
            BigDecimal senderPreviousBalance,
            BigDecimal receiverPreviousBalance,
            BigDecimal senderUpdatedBalance,
            BigDecimal receiverUpdatedBalance,
            String senderTransactionReference,
            String receiverTransactionReference
    ) {

        try {

            // Sender notification snapshot

            TransferCompletedEvent.Party senderParty =
                    new TransferCompletedEvent.Party(

                            senderCustomer.getId(),

                            senderCustomer.getEmail(),

                            senderCustomer.getFullName(),

                            sender.getMaskedAccountNumber(),

                            sender.getAccountType().name(),

                            senderPreviousBalance,

                            senderUpdatedBalance,

                            senderTransactionReference
                    );

            // Receiver notification snapshot

            TransferCompletedEvent.Party receiverParty =
                    new TransferCompletedEvent.Party(

                            receiverCustomer.getId(),

                            receiverCustomer.getEmail(),

                            receiverCustomer.getFullName(),

                            receiver.getMaskedAccountNumber(),

                            receiver.getAccountType().name(),

                            receiverPreviousBalance,

                            receiverUpdatedBalance,

                            receiverTransactionReference
                    );

            // Completed transfer event

            TransferCompletedEvent completedEvent =
                    new TransferCompletedEvent(

                            transfer.getId(),

                            transfer.getTransferReference(),

                            transfer.getTransferType().name(),

                            transfer.getAmount(),

                            transfer.getCurrency(),

                            transfer.getCreatedAt(),

                            senderParty,

                            receiverParty
                    );

            // Register the notification event.
            // The listener executes after commit.

            eventPublisher.publishEvent(
                    completedEvent
            );

        } catch (RuntimeException exception) {

            // Notification preparation errors
            // must not intentionally cancel transfers.

            logger.warn(
                    "Unable to prepare transfer notification. Error type: {}",
                    exception.getClass().getSimpleName()
            );
        }
    }

    // ==========================================
    // 8. AUTHENTICATED CUSTOMER
    // ==========================================

    private User getAuthenticatedUser() {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof
                        AnonymousAuthenticationToken
                || authentication.getName() == null
                || authentication.getName().isBlank()) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        String email =
                authentication.getName()
                        .trim()
                        .toLowerCase(Locale.ROOT);

        List<User> users =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        if (users.size() != 1) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        User customer = users.get(0);

        validateCustomer(customer);

        validateAuthenticatedRole(customer);

        return customer;
    }

    // ==========================================
    // 9. LOCK AND REFRESH CUSTOMER
    // ==========================================

    private User lockCustomer(Long customerId) {

        User customer =
                userRepository
                        .findByIdForUpdate(customerId)
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Customer account unavailable."
                                )
                        );

        entityManager.refresh(
                customer,
                LockModeType.PESSIMISTIC_WRITE
        );

        return customer;
    }

    // ==========================================
    // 10. CUSTOMER STATUS VALIDATION
    // ==========================================

    private void validateCustomer(User customer) {

        if (customer == null
                || customer.getId() == null
                || customer.getId() <= 0
                || !customer.canLogin()
                || customer.getRole() == null) {

            throw new SecurityException(
                    "Customer account unavailable."
            );
        }
    }

    // ==========================================
    // 11. AUTHORIZATION VALIDATION
    // ==========================================

    private void validateAuthenticatedRole(
            User customer
    ) {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof
                        AnonymousAuthenticationToken
                || authentication.getName() == null
                || customer.getEmail() == null
                || !customer.getEmail().equalsIgnoreCase(
                        authentication.getName().trim()
                )) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        String role =
                customer.getRole().name();

        if (!"USER".equals(role)
                && !"ADMIN".equals(role)) {

            throw new SecurityException(
                    "Access denied."
            );
        }

        String expectedRole =
                "ROLE_" + role;

        boolean authorized =
                authentication.getAuthorities().size() == 1

                && authentication
                        .getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                expectedRole.equals(
                                        authority.getAuthority()
                                )
                        );

        if (!authorized) {

            throw new SecurityException(
                    "Access denied."
            );
        }
    }

    // ==========================================
    // 12. BANK ACCOUNT VALIDATION
    // ==========================================

    private void validateAccount(
            BankAccount account
    ) {

        if (account == null
                || account.getId() == null
                || account.getId() <= 0
                || account.getUser() == null
                || account.getAccountType() == null
                || !account.canPerformTransaction()
                || !CURRENCY.equals(account.getCurrency())
                || !BANK_IFSC.equals(account.getIfscCode())
                || account.getAccountNumber() == null
                || !account.getAccountNumber()
                        .matches("[0-9]{12}")) {

            throw new IllegalStateException(
                    "Account unavailable for transfer."
            );
        }

        normalizeBalance(
                account.getBalance()
        );
    }

    // ==========================================
    // 13. ACCOUNT ID VALIDATION
    // ==========================================

    private void validateAccountId(Long accountId) {

        if (accountId == null || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid bank account."
            );
        }
    }

    // ==========================================
    // 14. AMOUNT VALIDATION
    // ==========================================

    private BigDecimal validateAmount(
            BigDecimal amount
    ) {

        if (amount == null || amount.signum() <= 0) {

            throw new IllegalArgumentException(
                    "Transfer amount must be positive."
            );
        }

        if (amount.compareTo(MAX_TRANSFER_AMOUNT) > 0) {

            throw new IllegalArgumentException(
                    "Maximum transfer amount is INR 1000000."
            );
        }

        if (amount.scale() > 2) {

            throw new IllegalArgumentException(
                    "Maximum two decimal places allowed."
            );
        }

        return amount.setScale(
                2,
                RoundingMode.UNNECESSARY
        );
    }

    // ==========================================
    // 15. BALANCE VALIDATION
    // ==========================================

    private BigDecimal normalizeBalance(
            BigDecimal balance
    ) {

        if (balance == null
                || balance.signum() < 0
                || balance.compareTo(
                        MAX_ACCOUNT_BALANCE
                ) > 0) {

            throw new IllegalStateException(
                    "Invalid account balance or balance limit exceeded."
            );
        }

        try {

            BigDecimal normalized =
                    balance.setScale(
                            2,
                            RoundingMode.UNNECESSARY
                    );

            if (normalized.precision() > 19) {

                throw new IllegalStateException(
                        "Maximum account balance exceeded."
                );
            }

            return normalized;

        } catch (ArithmeticException exception) {

            throw new IllegalStateException(
                    "Invalid account balance precision."
            );
        }
    }

    // ==========================================
    // 16. ACCOUNT NUMBER VALIDATION
    // ==========================================

    private String normalizeAccountNumber(
            String accountNumber
    ) {

        if (accountNumber == null) {

            throw new IllegalArgumentException(
                    "Receiver account number is required."
            );
        }

        String normalized =
                accountNumber.trim();

        if (!normalized.matches("[0-9]{12}")) {

            throw new IllegalArgumentException(
                    "Account number must contain exactly 12 digits."
            );
        }

        return normalized;
    }

    // ==========================================
    // 17. IFSC VALIDATION
    // ==========================================

    private String normalizeIfsc(String ifscCode) {

        if (ifscCode == null) {

            throw new IllegalArgumentException(
                    "IFSC code is required."
            );
        }

        String normalized =
                ifscCode.trim()
                        .toUpperCase(Locale.ROOT);

        if (!BANK_IFSC.equals(normalized)) {

            throw new IllegalArgumentException(
                    "Only NEXA BANK internal transfers are supported."
            );
        }

        return normalized;
    }

    // ==========================================
    // 18. IDEMPOTENCY KEY VALIDATION
    // ==========================================

    private String normalizeIdempotencyKey(
            String idempotencyKey
    ) {

        if (idempotencyKey == null) {

            throw new IllegalArgumentException(
                    "Idempotency key is required."
            );
        }

        String normalized =
                idempotencyKey.trim()
                        .toLowerCase(Locale.ROOT);

        if (!normalized.matches(
                "[0-9a-f]{8}-"
                + "[0-9a-f]{4}-"
                + "[0-9a-f]{4}-"
                + "[0-9a-f]{4}-"
                + "[0-9a-f]{12}"
        )) {

            throw new IllegalArgumentException(
                    "Invalid idempotency key."
            );
        }

        return normalized;
    }

    // ==========================================
    // 19. DESCRIPTION VALIDATION
    // ==========================================

    private String normalizeDescription(
            String description
    ) {

        if (description == null) {
            return null;
        }

        String normalized =
                description.trim();

        if (normalized.length() > 255) {

            throw new IllegalArgumentException(
                    "Description is too long."
            );
        }

        if (normalized.codePoints()
                .anyMatch(Character::isISOControl)) {

            throw new IllegalArgumentException(
                    "Invalid transfer description."
            );
        }

        return normalized.isEmpty()
                ? null
                : normalized;
    }

    // ==========================================
    // 20. DUPLICATE REQUEST VALIDATION
    // ==========================================

    private void validateDuplicateRequest(
            MoneyTransfer existing,
            Long senderAccountId,
            Long receiverAccountId,
            BigDecimal amount,
            TransferType transferType,
            String description
    ) {

        if (!Objects.equals(
                    existing.getSenderAccountId(),
                    senderAccountId
                )

                || !Objects.equals(
                    existing.getReceiverAccountId(),
                    receiverAccountId
                )

                || existing.getAmount()
                        .compareTo(amount) != 0

                || existing.getTransferType()
                        != transferType

                || !Objects.equals(
                    existing.getDescription(),
                    description
                )

                || existing.getTransferStatus()
                        != MoneyTransfer.TransferStatus.COMPLETED

                || !CURRENCY.equals(
                        existing.getCurrency()
                )) {

            throw new IllegalArgumentException(
                    "Idempotency key already used for a different transfer."
            );
        }
    }

    // ==========================================
    // 21. FINANCIAL CONSISTENCY VALIDATION
    // ==========================================

    private void validateFinancialConsistency(
            BigDecimal senderPreviousBalance,
            BigDecimal receiverPreviousBalance,
            BigDecimal senderUpdatedBalance,
            BigDecimal receiverUpdatedBalance,
            BigDecimal amount
    ) {

        BigDecimal totalBefore =
                senderPreviousBalance.add(
                        receiverPreviousBalance
                );

        BigDecimal totalAfter =
                senderUpdatedBalance.add(
                        receiverUpdatedBalance
                );

        boolean validSenderDebit =
                senderPreviousBalance
                        .subtract(amount)
                        .compareTo(
                                senderUpdatedBalance
                        ) == 0;

        boolean validReceiverCredit =
                receiverPreviousBalance
                        .add(amount)
                        .compareTo(
                                receiverUpdatedBalance
                        ) == 0;

        boolean validTotalBalance =
                totalBefore.compareTo(totalAfter) == 0;

        if (!validSenderDebit
                || !validReceiverCredit
                || !validTotalBalance) {

            throw new IllegalStateException(
                    "Transfer financial consistency validation failed."
            );
        }
    }

    // ==========================================
    // 22. UNIQUE TRANSFER REFERENCE
    // ==========================================

    private String generateTransferReference() {

        for (int attempt = 0; attempt < 10; attempt++) {

            String reference =
                    "NEXA-TRF-"

                    + UUID.randomUUID()
                            .toString()
                            .replace("-", "")
                            .toUpperCase(Locale.ROOT);

            if (!moneyTransferRepository
                    .existsByTransferReference(reference)) {

                return reference;
            }
        }

        throw new IllegalStateException(
                "Unable to generate transfer reference."
        );
    }

    // ==========================================
    // 23. UNIQUE TRANSACTION REFERENCE
    // ==========================================

    private String generateTransactionReference() {

        for (int attempt = 0; attempt < 10; attempt++) {

            String reference =
                    "NEXA-"

                    + UUID.randomUUID()
                            .toString()
                            .replace("-", "")
                            .toUpperCase(Locale.ROOT);

            if (!transactionRepository
                    .existsByTransactionReference(reference)) {

                return reference;
            }
        }

        throw new IllegalStateException(
                "Unable to generate transaction reference."
        );
    }

    // ==========================================
    // 24. TRANSFER RESPONSE BUILDER
    // ==========================================

    private TransferResponse buildTransferResponse(
            MoneyTransfer transfer,
            BankAccount sender,
            BankAccount receiver,
            boolean duplicateRequest
    ) {

        return new TransferResponse(
                transfer.getId(),
                transfer.getTransferReference(),
                sender.getId(),
                sender.getMaskedAccountNumber(),
                sender.getAccountType().name(),
                receiver.getMaskedAccountNumber(),
                receiver.getAccountType().name(),
                transfer.getAmount(),
                transfer.getCurrency(),
                transfer.getTransferType().name(),
                transfer.getTransferStatus().name(),
                transfer.getSenderTransactionId(),
                transfer.getDescription(),
                transfer.getCreatedAt(),
                duplicateRequest
        );
    }

    // ==========================================
    // 25. TRANSFER RESPONSE DTO
    // ==========================================

    public record TransferResponse(

            Long transferId,

            String transferReference,

            Long senderAccountId,

            String senderMaskedAccountNumber,

            String senderAccountType,

            String receiverMaskedAccountNumber,

            String receiverAccountType,

            BigDecimal amount,

            String currency,

            String transferType,

            String transferStatus,

            Long senderTransactionId,

            String description,

            LocalDateTime createdAt,

            boolean duplicateRequest

    ) {
    }

    // ==========================================
    // END OF NEXA BANK MONEY TRANSFER SERVICE
    // ==========================================
}

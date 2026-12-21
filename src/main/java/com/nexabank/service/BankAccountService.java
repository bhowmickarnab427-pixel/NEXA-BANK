package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.BankAccount;
import com.nexabank.model.BankAccount.AccountType;
import com.nexabank.model.BankAccount.AccountStatus;

import com.nexabank.repository.BankAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class BankAccountService {

    // ==========================================
    // 1. DEPENDENCIES
    // ==========================================

    private final BankAccountRepository
            bankAccountRepository;

    private final SessionIdentityService
            sessionIdentityService;

    private final SecureRandom secureRandom =
            new SecureRandom();

    private static final int MAX_ACCOUNTS = 2;

    // ==========================================
    // 2. CONSTRUCTOR
    // ==========================================

    public BankAccountService(
            BankAccountRepository bankAccountRepository,
            SessionIdentityService sessionIdentityService
    ) {

        this.bankAccountRepository =
                bankAccountRepository;

        this.sessionIdentityService =
                sessionIdentityService;
    }

    // ==========================================
    // 3. SECURE BANK ACCOUNT CREATION
    // ==========================================

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = Exception.class
    )
    public AccountResponse createAccount(
            AccountType accountType
    ) {

        if (accountType == null) {

            throw new IllegalArgumentException(
                    "Account type is required."
            );
        }

        // Capture current session identity

        SessionIdentityService.SessionIdentity identity =
                sessionIdentityService.getCurrentIdentity();

        // Lock and verify authenticated customer

        User user = getAuthenticatedUser(true);

        sessionIdentityService.requireSameSession(
                identity
        );

        // Verify maximum account limit

        long totalAccounts =
                bankAccountRepository.countByUser_Id(
                        user.getId()
                );

        if (totalAccounts >= MAX_ACCOUNTS) {

            throw new IllegalStateException(
                    "Maximum account limit reached."
            );
        }

        // Prevent duplicate account type

        long existingAccounts =
                bankAccountRepository
                        .countByUser_IdAndAccountType(
                                user.getId(),
                                accountType
                        );

        if (existingAccounts > 0) {

            throw new IllegalStateException(
                    "An account of this type already exists."
            );
        }

        // Generate unique account number

        String accountNumber =
                generateUniqueAccountNumber();

        // Revalidate session before account creation

        sessionIdentityService.requireSameSession(
                identity
        );

        // Create bank account

        BankAccount bankAccount =
                new BankAccount(
                        user,
                        accountNumber,
                        accountType
                );

        // Save account

        BankAccount savedAccount =
                bankAccountRepository.saveAndFlush(
                        bankAccount
                );

        // Return safe API response

        return convertToResponse(savedAccount);
    }

    // ==========================================
    // 4. GET ALL CUSTOMER ACCOUNTS
    // ==========================================

    @Transactional(readOnly = true)
    public List<AccountResponse> getMyAccounts() {

        User user = getAuthenticatedUser(false);

        return bankAccountRepository
                .findByUser_IdOrderByCreatedAtDesc(
                        user.getId()
                )
                .stream()
                .map(this::convertToResponse)
                .toList();
    }

    // ==========================================
    // 5. GET INDIVIDUAL ACCOUNT DETAILS
    // ==========================================

    @Transactional(readOnly = true)
    public AccountResponse getAccountDetails(
            Long accountId
    ) {

        if (accountId == null || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid account ID."
            );
        }

        User user = getAuthenticatedUser(false);

        BankAccount bankAccount =
                bankAccountRepository
                        .findByIdAndUser_Id(
                                accountId,
                                user.getId()
                        )
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Account not found."
                                )
                        );

        return convertToResponse(bankAccount);
    }

    // ==========================================
    // 6. GET TOTAL ACCOUNT BALANCE
    // ==========================================

    @Transactional(readOnly = true)
    public BigDecimal getTotalBalance() {

        User user = getAuthenticatedUser(false);

        BigDecimal totalBalance =
                bankAccountRepository
                        .calculateUserTotalBalance(
                                user.getId(),
                                AccountStatus.CLOSED
                        );

        return totalBalance == null
                ? new BigDecimal("0.00")
                : totalBalance;
    }

    // ==========================================
    // 7. GET TOTAL NUMBER OF ACCOUNTS
    // ==========================================

    @Transactional(readOnly = true)
    public long getTotalAccounts() {

        User user = getAuthenticatedUser(false);

        return bankAccountRepository.countByUser_Id(
                user.getId()
        );
    }

    // ==========================================
    // 8. GENERATE UNIQUE ACCOUNT NUMBER
    // ==========================================

    private String generateUniqueAccountNumber() {

        for (int attempt = 0; attempt < 100; attempt++) {

            long randomNumber =
                    secureRandom.nextLong(
                            100_000_000_000L,
                            1_000_000_000_000L
                    );

            String accountNumber =
                    Long.toString(randomNumber);

            if (!bankAccountRepository
                    .existsByAccountNumber(
                            accountNumber
                    )) {

                return accountNumber;
            }
        }

        throw new IllegalStateException(
                "Unable to generate account number."
        );
    }

    // ==========================================
    // 9. SECURE CUSTOMER AUTHENTICATION
    // ==========================================

    private User getAuthenticatedUser(
            boolean lockUser
    ) {

        if (lockUser) {

            return sessionIdentityService
                    .requireLockedAuthenticatedUser();
        }

        return sessionIdentityService
                .requireAuthenticatedUser();
    }

    // ==========================================
    // 10. SAFE ACCOUNT RESPONSE
    // ==========================================

    private AccountResponse convertToResponse(
            BankAccount account
    ) {

        return new AccountResponse(

                account.getId(),

                account.getUser().getFullName(),

                account.getAccountNumber(),

                account.getMaskedAccountNumber(),

                account.getAccountType().name(),

                account.getIfscCode(),

                account.getBalance(),

                account.getCurrency(),

                account.getAccountStatus().name(),

                account.canPerformTransaction(),

                account.getCreatedAt(),

                account.getUpdatedAt()
        );
    }

    // ==========================================
    // 11. ACCOUNT RESPONSE DTO
    // ==========================================

    public record AccountResponse(

            Long id,

            String accountHolderName,

            String accountNumber,

            String maskedAccountNumber,

            String accountType,

            String ifscCode,

            BigDecimal balance,

            String currency,

            String accountStatus,

            boolean transactionsAllowed,

            LocalDateTime createdAt,

            LocalDateTime updatedAt

    ) {

        @Override
        public String toString() {

            return "AccountResponse[REDACTED]";
        }
    }

    // ==========================================
    // END OF NEXA BANK ACCOUNT SERVICE
    // ==========================================
}

package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.BankAccount;
import com.nexabank.model.BankAccount.AccountType;
import com.nexabank.model.BankAccount.AccountStatus;

import com.nexabank.repository.UserRepository;
import com.nexabank.repository.BankAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class BankAccountService {

    private final BankAccountRepository bankAccountRepository;
    private final UserRepository userRepository;

    private final SecureRandom secureRandom =
            new SecureRandom();

    private static final int MAX_ACCOUNTS = 2;


    // Constructor

    public BankAccountService(
            BankAccountRepository bankAccountRepository,
            UserRepository userRepository
    ) {

        this.bankAccountRepository =
                bankAccountRepository;

        this.userRepository =
                userRepository;
    }


    // Create Bank Account

    @Transactional
    public AccountResponse createAccount(
            AccountType accountType
    ) {

        if (accountType == null) {

            throw new IllegalArgumentException(
                    "Account type is required."
            );
        }

        User user = getAuthenticatedUser(true);

        long totalAccounts =
                bankAccountRepository.countByUser_Id(
                        user.getId()
                );

        if (totalAccounts >= MAX_ACCOUNTS) {

            throw new IllegalStateException(
                    "Maximum account limit reached."
            );
        }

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

        String accountNumber =
                generateUniqueAccountNumber();

        BankAccount bankAccount =
                new BankAccount(
                        user,
                        accountNumber,
                        accountType
                );

        BankAccount savedAccount =
                bankAccountRepository.saveAndFlush(
                        bankAccount
                );

        return convertToResponse(savedAccount);
    }


    // Get All Accounts of Logged-in User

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


    // Get Individual Account Details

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


    // Get Total Account Balance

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


    // Get Total Number of Accounts

    @Transactional(readOnly = true)
    public long getTotalAccounts() {

        User user = getAuthenticatedUser(false);

        return bankAccountRepository.countByUser_Id(
                user.getId()
        );
    }


    // Generate Unique 12-Digit Account Number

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


    // Get Authenticated User Securely

    private User getAuthenticatedUser(
            boolean lockUser
    ) {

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

        String email = authentication.getName();

        if (email == null || !email.contains("@")) {

            throw new AccessDeniedException(
                    "Invalid authentication."
            );
        }

        email = email.trim()
                .toLowerCase(Locale.ROOT);

        List<User> users;

        if (lockUser) {

            users = userRepository
                    .findByEmailForUpdate(email);

        } else {

            users = userRepository
                    .findByEmailIgnoreCase(email);
        }

        if (users.size() != 1) {

            throw new AccessDeniedException(
                    "User account unavailable."
            );
        }

        User user = users.get(0);

        if (!user.canLogin()) {

            throw new AccessDeniedException(
                    "User account is restricted."
            );
        }

        String expectedRole =
                "ROLE_" + user.getRole().name();

        long roleCount = authentication
                .getAuthorities()
                .stream()
                .filter(authority ->
                    authority.getAuthority()
                        .startsWith("ROLE_")
                )
                .count();

        boolean validRole = authentication
                .getAuthorities()
                .stream()
                .anyMatch(authority ->
                    expectedRole.equals(
                        authority.getAuthority()
                    )
                );

        if (roleCount != 1 || !validRole) {

            throw new AccessDeniedException(
                    "Invalid account permissions."
            );
        }

        return user;
    }


    // Convert Entity into Safe API Response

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


    // Account Response DTO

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
    }
}

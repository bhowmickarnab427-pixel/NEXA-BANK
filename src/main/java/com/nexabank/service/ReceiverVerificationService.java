package com.nexabank.service;

import com.nexabank.model.BankAccount;
import com.nexabank.model.BankAccount.AccountStatus;
import com.nexabank.model.MoneyTransfer.TransferType;
import com.nexabank.model.User;

import com.nexabank.repository.BankAccountRepository;
import com.nexabank.repository.UserRepository;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
@Transactional(readOnly = true)
public class ReceiverVerificationService {

    /* ==========================================
       1. CONFIGURATION
    ========================================== */

    private static final String BANK_IFSC =
            "NEXA0000001";

    private static final String CURRENCY =
            "INR";

    private static final BigDecimal MAX_BALANCE =
            new BigDecimal("99999999999999999.99");

    private static final String RECEIVER_UNAVAILABLE =
            "Receiver account unavailable or not eligible for transfer.";


    /* ==========================================
       2. DEPENDENCIES
    ========================================== */

    private final BankAccountRepository bankAccountRepository;

    private final UserRepository userRepository;


    /* ==========================================
       3. CONSTRUCTOR
    ========================================== */

    public ReceiverVerificationService(
            BankAccountRepository bankAccountRepository,
            UserRepository userRepository
    ) {

        this.bankAccountRepository =
                bankAccountRepository;

        this.userRepository =
                userRepository;
    }


    /* ==========================================
       4. VERIFY RECEIVER ACCOUNT
    ========================================== */

    public ReceiverVerificationResponse verifyReceiver(
            Long senderAccountId,
            String receiverAccountNumber,
            String ifscCode
    ) {

        User customer = getAuthenticatedUser();

        validateAccountId(senderAccountId);

        String accountNumber =
                normalizeAccountNumber(
                        receiverAccountNumber
                );

        String normalizedIfsc =
                normalizeIfsc(ifscCode);

        BankAccount sender =
                getEligibleSenderAccount(
                        senderAccountId,
                        customer.getId()
                );

        BankAccount receiver =
                bankAccountRepository
                        .findEligibleReceiverAccount(
                                accountNumber,
                                normalizedIfsc,
                                AccountStatus.ACTIVE
                        )
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        RECEIVER_UNAVAILABLE
                                )
                        );

        validateReceiverAccount(
                sender,
                receiver
        );

        return buildReceiverResponse(
                sender,
                receiver
        );
    }


    /* ==========================================
       5. VERIFY OWN ACCOUNT TRANSFER
    ========================================== */

    public ReceiverVerificationResponse verifyOwnAccount(
            Long senderAccountId,
            Long receiverAccountId
    ) {

        User customer = getAuthenticatedUser();

        validateAccountId(senderAccountId);

        validateAccountId(receiverAccountId);

        if (senderAccountId.equals(receiverAccountId)) {

            throw new IllegalArgumentException(
                    "Sender and receiver accounts must be different."
            );
        }

        BankAccount sender =
                getEligibleSenderAccount(
                        senderAccountId,
                        customer.getId()
                );

        BankAccount receiver =
                bankAccountRepository
                        .findByIdAndUser_Id(
                                receiverAccountId,
                                customer.getId()
                        )
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        RECEIVER_UNAVAILABLE
                                )
                        );

        validateReceiverAccount(
                sender,
                receiver
        );

        return buildReceiverResponse(
                sender,
                receiver
        );
    }


    /* ==========================================
       6. AVAILABLE SENDER ACCOUNTS
    ========================================== */

    public List<TransferAccountResponse>
            getAvailableSenderAccounts() {

        User customer = getAuthenticatedUser();

        return bankAccountRepository
                .findAvailableTransferAccounts(
                        customer.getId(),
                        AccountStatus.ACTIVE
                )
                .stream()
                .filter(this::isEligibleAccount)
                .map(this::buildTransferAccountResponse)
                .toList();
    }


    /* ==========================================
       7. OWN ACCOUNT TRANSFER DESTINATIONS
    ========================================== */

    public List<TransferAccountResponse>
            getOwnTransferAccounts(
                    Long senderAccountId
            ) {

        User customer = getAuthenticatedUser();

        validateAccountId(senderAccountId);

        getEligibleSenderAccount(
                senderAccountId,
                customer.getId()
        );

        return bankAccountRepository
                .findOwnTransferAccounts(
                        customer.getId(),
                        senderAccountId,
                        AccountStatus.ACTIVE
                )
                .stream()
                .filter(this::isEligibleAccount)
                .map(this::buildTransferAccountResponse)
                .toList();
    }


    /* ==========================================
       8. AUTHENTICATED CUSTOMER VALIDATION
    ========================================== */

    private User getAuthenticatedUser() {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication.getName() == null
                || authentication.getName().isBlank()
                || "anonymousUser".equals(
                        authentication.getName()
                )) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        String email = authentication
                .getName()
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

        if (!customer.canLogin()
                || customer.getId() == null
                || customer.getId() <= 0
                || customer.getRole() == null) {

            throw new SecurityException(
                    "Customer access unavailable."
            );
        }

        String role = customer.getRole().name();

        if (!"USER".equals(role)
                && !"ADMIN".equals(role)) {

            throw new SecurityException(
                    "Customer access unavailable."
            );
        }

        List<String> authorities =
                authentication.getAuthorities()
                        .stream()
                        .map(authority ->
                                authority.getAuthority()
                        )
                        .filter(Objects::nonNull)
                        .filter(authority ->
                                authority.startsWith("ROLE_")
                        )
                        .toList();

        if (authorities.size() != 1
                || !authorities.contains(
                        "ROLE_" + role
                )) {

            throw new SecurityException(
                    "Customer authorization failed."
            );
        }

        return customer;
    }


    /* ==========================================
       9. SENDER ACCOUNT VALIDATION
    ========================================== */

    private BankAccount getEligibleSenderAccount(
            Long accountId,
            Long customerId
    ) {

        BankAccount account =
                bankAccountRepository
                        .findEligibleSenderAccount(
                                accountId,
                                customerId,
                                AccountStatus.ACTIVE
                        )
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Sender account unavailable."
                                )
                        );

        if (!isEligibleAccount(account)
                || !Objects.equals(
                        account.getUser().getId(),
                        customerId
                )) {

            throw new IllegalArgumentException(
                    "Sender account unavailable."
            );
        }

        return account;
    }


    /* ==========================================
       10. RECEIVER ACCOUNT VALIDATION
    ========================================== */

    private void validateReceiverAccount(
            BankAccount sender,
            BankAccount receiver
    ) {

        if (!isEligibleAccount(receiver)) {

            throw new IllegalArgumentException(
                    RECEIVER_UNAVAILABLE
            );
        }

        if (Objects.equals(
                sender.getId(),
                receiver.getId()
        )) {

            throw new IllegalArgumentException(
                    "Sender and receiver accounts must be different."
            );
        }

        if (!Objects.equals(
                sender.getCurrency(),
                receiver.getCurrency()
        )) {

            throw new IllegalArgumentException(
                    RECEIVER_UNAVAILABLE
            );
        }
    }


    /* ==========================================
       11. ACCOUNT ELIGIBILITY
    ========================================== */

    private boolean isEligibleAccount(
            BankAccount account
    ) {

        if (account == null
                || account.getId() == null
                || account.getId() <= 0
                || account.getUser() == null
                || account.getUser().getId() == null
                || account.getUser().getId() <= 0
                || account.getAccountType() == null
                || !account.canPerformTransaction()
                || !account.getUser().canLogin()
                || !CURRENCY.equals(
                        account.getCurrency()
                )
                || !BANK_IFSC.equals(
                        account.getIfscCode()
                )
                || account.getAccountNumber() == null
                || !account.getAccountNumber()
                        .matches("[0-9]{12}")) {

            return false;
        }

        return isValidBalance(
                account.getBalance()
        );
    }


    /* ==========================================
       12. FINANCIAL BALANCE VALIDATION
    ========================================== */

    private boolean isValidBalance(
            BigDecimal balance
    ) {

        if (balance == null
                || balance.signum() < 0
                || balance.compareTo(MAX_BALANCE) > 0) {

            return false;
        }

        try {

            return balance.setScale(
                    2,
                    RoundingMode.UNNECESSARY
            ).precision() <= 19;

        } catch (ArithmeticException exception) {

            return false;
        }
    }


    /* ==========================================
       13. ACCOUNT ID VALIDATION
    ========================================== */

    private void validateAccountId(
            Long accountId
    ) {

        if (accountId == null
                || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid bank account."
            );
        }
    }


    /* ==========================================
       14. ACCOUNT NUMBER VALIDATION
    ========================================== */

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


    /* ==========================================
       15. IFSC VALIDATION
    ========================================== */

    private String normalizeIfsc(
            String ifscCode
    ) {

        if (ifscCode == null) {

            throw new IllegalArgumentException(
                    "IFSC code is required."
            );
        }

        String normalized =
                ifscCode.trim()
                        .toUpperCase(Locale.ROOT);

        if (!normalized.matches(
                "[A-Z]{4}0[A-Z0-9]{6}"
        )) {

            throw new IllegalArgumentException(
                    "Invalid IFSC code."
            );
        }

        if (!BANK_IFSC.equals(normalized)) {

            throw new IllegalArgumentException(
                    "Only NEXA BANK internal transfers are supported."
            );
        }

        return normalized;
    }


    /* ==========================================
       16. TRANSFER TYPE DETECTION
    ========================================== */

    private TransferType determineTransferType(
            BankAccount sender,
            BankAccount receiver
    ) {

        return Objects.equals(
                sender.getUser().getId(),
                receiver.getUser().getId()
        )

                ? TransferType.OWN_ACCOUNT

                : TransferType.OTHER_CUSTOMER;
    }


    /* ==========================================
       17. MASK RECEIVER NAME
    ========================================== */

    private String maskReceiverName(
            String fullName
    ) {

        if (fullName == null
                || fullName.isBlank()) {

            return "Verified Customer";
        }

        String[] words =
                fullName.strip().split("\\s+");

        StringBuilder masked =
                new StringBuilder();

        for (String word : words) {

            if (word.isBlank()) {
                continue;
            }

            if (!masked.isEmpty()) {
                masked.append(" ");
            }

            int firstCharacterEnd =
                    word.offsetByCodePoints(0, 1);

            masked.append(
                    word.substring(
                            0,
                            firstCharacterEnd
                    )
            );

            int remainingCharacters =
                    word.codePointCount(
                            0,
                            word.length()
                    ) - 1;

            masked.append(
                    "*".repeat(
                            Math.min(
                                    remainingCharacters,
                                    6
                            )
                    )
            );
        }

        return masked.toString();
    }


    /* ==========================================
       18. RECEIVER RESPONSE
    ========================================== */

    private ReceiverVerificationResponse
            buildReceiverResponse(
                    BankAccount sender,
                    BankAccount receiver
            ) {

        TransferType transferType =
                determineTransferType(
                        sender,
                        receiver
                );

        boolean ownAccount =
                transferType == TransferType.OWN_ACCOUNT;

        String accountHolderName =
                ownAccount

                        ? receiver.getUser().getFullName()

                        : maskReceiverName(
                                receiver.getUser()
                                        .getFullName()
                        );

        return new ReceiverVerificationResponse(

                true,

                "Receiver account verified.",

                accountHolderName,

                receiver.getMaskedAccountNumber(),

                receiver.getAccountType().name(),

                receiver.getIfscCode(),

                receiver.getCurrency(),

                receiver.getAccountStatus().name(),

                transferType.name(),

                ownAccount
        );
    }


    /* ==========================================
       19. OWN ACCOUNT RESPONSE
    ========================================== */

    private TransferAccountResponse
            buildTransferAccountResponse(
                    BankAccount account
            ) {

        return new TransferAccountResponse(

                account.getId(),

                account.getUser().getFullName(),

                account.getMaskedAccountNumber(),

                account.getAccountType().name(),

                account.getIfscCode(),

                account.getBalance().setScale(
                        2,
                        RoundingMode.UNNECESSARY
                ),

                account.getCurrency(),

                account.getAccountStatus().name(),

                account.canPerformTransaction()
        );
    }


    /* ==========================================
       20. RECEIVER VERIFICATION DTO
    ========================================== */

    public record ReceiverVerificationResponse(

            boolean verified,

            String message,

            String accountHolderName,

            String maskedAccountNumber,

            String accountType,

            String ifscCode,

            String currency,

            String accountStatus,

            String transferType,

            boolean ownAccount

    ) {
    }


    /* ==========================================
       21. TRANSFER ACCOUNT DTO
    ========================================== */

    public record TransferAccountResponse(

            Long accountId,

            String accountHolderName,

            String maskedAccountNumber,

            String accountType,

            String ifscCode,

            BigDecimal balance,

            String currency,

            String accountStatus,

            boolean transactionsAllowed

    ) {
    }


    /* ==========================================
       END OF RECEIVER VERIFICATION SERVICE
       NEXA BANK
    ========================================== */

}

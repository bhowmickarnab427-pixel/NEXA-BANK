package com.nexabank.repository;

import com.nexabank.model.BankAccount;
import com.nexabank.model.BankAccount.AccountType;
import com.nexabank.model.BankAccount.AccountStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface BankAccountRepository
        extends JpaRepository<BankAccount, Long> {


    /* ==========================================
       1. ACCOUNT NUMBER LOOKUP
    ========================================== */

    Optional<BankAccount> findByAccountNumber(
            String accountNumber
    );


    boolean existsByAccountNumber(
            String accountNumber
    );


    /* ==========================================
       2. CUSTOMER ACCOUNT LOOKUP
    ========================================== */

    List<BankAccount> findByUser_IdOrderByCreatedAtDesc(
            Long userId
    );


    Optional<BankAccount> findByIdAndUser_Id(
            Long accountId,
            Long userId
    );


    Optional<BankAccount> findByAccountNumberAndUser_Id(
            String accountNumber,
            Long userId
    );


    /* ==========================================
       3. ACCOUNT TYPE AND STATUS
    ========================================== */

    List<BankAccount> findByUser_IdAndAccountType(
            Long userId,
            AccountType accountType
    );


    List<BankAccount> findByAccountStatus(
            AccountStatus accountStatus
    );


    List<BankAccount> findByUser_IdAndAccountStatus(
            Long userId,
            AccountStatus accountStatus
    );


    /* ==========================================
       4. ACCOUNT STATISTICS
    ========================================== */

    long countByUser_Id(
            Long userId
    );


    long countByAccountStatus(
            AccountStatus accountStatus
    );


    long countByUser_IdAndAccountType(
            Long userId,
            AccountType accountType
    );


    /* ==========================================
       5. PESSIMISTIC ACCOUNT LOCKING
    ========================================== */

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.id = :accountId
        """)
    Optional<BankAccount> findByIdForUpdate(
            @Param("accountId") Long accountId
    );


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.accountNumber = :accountNumber
        """)
    Optional<BankAccount> findByAccountNumberForUpdate(
            @Param("accountNumber") String accountNumber
    );


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.id = :accountId
        AND a.user.id = :userId
        """)
    Optional<BankAccount> findOwnedAccountForUpdate(
            @Param("accountId") Long accountId,
            @Param("userId") Long userId
    );


    /* ==========================================
       6. CUSTOMER BALANCE CALCULATION
    ========================================== */

    @Query("""
        SELECT COALESCE(SUM(a.balance), 0)
        FROM BankAccount a
        WHERE a.user.id = :userId
        AND a.accountStatus <> :excludedStatus
        """)
    BigDecimal calculateUserTotalBalance(
            @Param("userId") Long userId,
            @Param("excludedStatus")
            AccountStatus excludedStatus
    );


    @Query("""
        SELECT COALESCE(SUM(a.balance), 0)
        FROM BankAccount a
        """)
    BigDecimal calculateTotalBankBalance();


    /* ==========================================
       7. RECEIVER ACCOUNT VERIFICATION
    ========================================== */

    @Query("""
        SELECT a FROM BankAccount a
        JOIN FETCH a.user
        WHERE a.accountNumber = :accountNumber
        AND a.ifscCode = :ifscCode
        """)
    Optional<BankAccount> findReceiverAccount(
            @Param("accountNumber")
            String accountNumber,

            @Param("ifscCode")
            String ifscCode
    );


    /* ==========================================
       8. ACTIVE RECEIVER ACCOUNT VERIFICATION
    ========================================== */

    @Query("""
        SELECT a FROM BankAccount a
        JOIN FETCH a.user
        WHERE a.accountNumber = :accountNumber
        AND a.ifscCode = :ifscCode
        AND a.accountStatus = :accountStatus
        """)
    Optional<BankAccount> findEligibleReceiverAccount(
            @Param("accountNumber")
            String accountNumber,

            @Param("ifscCode")
            String ifscCode,

            @Param("accountStatus")
            AccountStatus accountStatus
    );


    /* ==========================================
       9. ELIGIBLE SENDER ACCOUNT LOOKUP
    ========================================== */

    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.id = :accountId
        AND a.user.id = :userId
        AND a.accountStatus = :accountStatus
        """)
    Optional<BankAccount> findEligibleSenderAccount(
            @Param("accountId")
            Long accountId,

            @Param("userId")
            Long userId,

            @Param("accountStatus")
            AccountStatus accountStatus
    );


    /* ==========================================
       10. OWN ACCOUNT TRANSFER DESTINATIONS
    ========================================== */

    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.user.id = :userId
        AND a.id <> :senderAccountId
        AND a.accountStatus = :accountStatus
        ORDER BY a.createdAt DESC, a.id DESC
        """)
    List<BankAccount> findOwnTransferAccounts(
            @Param("userId")
            Long userId,

            @Param("senderAccountId")
            Long senderAccountId,

            @Param("accountStatus")
            AccountStatus accountStatus
    );


    /* ==========================================
       11. AVAILABLE SENDER ACCOUNTS
    ========================================== */

    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.user.id = :userId
        AND a.accountStatus = :accountStatus
        ORDER BY a.createdAt DESC, a.id DESC
        """)
    List<BankAccount> findAvailableTransferAccounts(
            @Param("userId")
            Long userId,

            @Param("accountStatus")
            AccountStatus accountStatus
    );


    /* ==========================================
       12. ACCOUNT OWNERSHIP VERIFICATION
    ========================================== */

    boolean existsByIdAndUser_Id(
            Long accountId,
            Long userId
    );


    /* ==========================================
       13. RECEIVER ACCOUNT EXISTENCE
    ========================================== */

    boolean existsByAccountNumberAndIfscCode(
            String accountNumber,
            String ifscCode
    );


    /* ==========================================
       14. ACTIVE ACCOUNT STATISTICS
    ========================================== */

    long countByUser_IdAndAccountStatus(
            Long userId,
            AccountStatus accountStatus
    );


    /* ==========================================
       15. ORDERED TRANSFER ACCOUNT LOCKING

       Must be called inside a transaction.
       Always lock the smaller account ID first.
    ========================================== */

    default List<BankAccount> lockTransferAccounts(
            Long senderAccountId,
            Long receiverAccountId
    ) {

        if (senderAccountId == null
                || receiverAccountId == null
                || senderAccountId <= 0
                || receiverAccountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid transfer account IDs."
            );
        }

        if (senderAccountId.equals(receiverAccountId)) {

            throw new IllegalArgumentException(
                    "Sender and receiver accounts must be different."
            );
        }

        Long firstAccountId = Math.min(
                senderAccountId,
                receiverAccountId
        );

        Long secondAccountId = Math.max(
                senderAccountId,
                receiverAccountId
        );

        BankAccount firstAccount =
                findByIdForUpdate(firstAccountId)
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Transfer account unavailable."
                                )
                        );

        BankAccount secondAccount =
                findByIdForUpdate(secondAccountId)
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Transfer account unavailable."
                                )
                        );

        return List.of(
                firstAccount,
                secondAccount
        );
    }


    /* ==========================================
       END OF BANK ACCOUNT REPOSITORY
       NEXA BANK - MONEY TRANSFER INTEGRATION
    ========================================== */

}

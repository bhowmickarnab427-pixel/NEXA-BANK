package com.nexabank.repository;

import com.nexabank.model.Transaction;
import com.nexabank.model.Transaction.TransactionType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository
        extends Repository<Transaction, Long> {

    // ==========================================
    // 1. SAVE TRANSACTION
    // ==========================================

    Transaction saveAndFlush(Transaction transaction);

    // ==========================================
    // 2. TRANSACTION REFERENCE
    // ==========================================

    boolean existsByTransactionReference(
            String transactionReference
    );

    Optional<Transaction>
    findByTransactionReferenceAndAccount_User_Id(
            String transactionReference,
            Long userId
    );

    // ==========================================
    // 3. DUPLICATE TRANSACTION CHECK
    // ==========================================

    Optional<Transaction>
    findByAccount_IdAndIdempotencyKey(
            Long accountId,
            String idempotencyKey
    );

    // ==========================================
    // 4. SECURE TRANSACTION DETAILS
    // ==========================================

    Optional<Transaction> findByIdAndAccount_User_Id(
            Long transactionId,
            Long userId
    );

    // ==========================================
    // 5. USER TRANSACTION HISTORY
    // ==========================================

    Page<Transaction>
    findByAccount_User_IdOrderByCreatedAtDescIdDesc(
            Long userId,
            Pageable pageable
    );

    // ==========================================
    // 6. ACCOUNT TRANSACTION HISTORY
    // ==========================================

    Page<Transaction>
    findByAccount_IdAndAccount_User_IdOrderByCreatedAtDescIdDesc(
            Long accountId,
            Long userId,
            Pageable pageable
    );

    // ==========================================
    // 7. FILTER BY TRANSACTION TYPE
    // ==========================================

    Page<Transaction>
    findByAccount_User_IdAndTransactionTypeOrderByCreatedAtDescIdDesc(
            Long userId,
            TransactionType transactionType,
            Pageable pageable
    );

    // ==========================================
    // 8. FILTER BY DATE RANGE
    // ==========================================

    @Query("""
        SELECT t FROM Transaction t
        WHERE t.account.user.id = :userId
        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<Transaction> findTransactionsByDateRange(
            @Param("userId") Long userId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            Pageable pageable
    );

    // ==========================================
    // 9. COUNT TRANSACTIONS
    // ==========================================

    long countByAccount_User_Id(Long userId);

    long countByAccount_IdAndAccount_User_Id(
            Long accountId,
            Long userId
    );

    long countByAccount_User_IdAndTransactionType(
            Long userId,
            TransactionType transactionType
    );

    // ==========================================
    // 10. TOTAL DEPOSIT / WITHDRAWAL
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t
        WHERE t.account.user.id = :userId
        AND t.transactionType = :transactionType
        """)
    BigDecimal calculateTotalAmount(
            @Param("userId") Long userId,
            @Param("transactionType")
            TransactionType transactionType
    );

    // ==========================================
    // 11. PERIOD BASED ANALYTICS
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t
        WHERE t.account.user.id = :userId
        AND t.transactionType = :transactionType
        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    BigDecimal calculateTotalAmountByPeriod(
            @Param("userId") Long userId,
            @Param("transactionType")
            TransactionType transactionType,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate
    );

    // ==========================================
    // 12. ACCOUNT BASED TOTAL AMOUNT
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t
        WHERE t.account.id = :accountId
        AND t.account.user.id = :userId
        AND t.transactionType = :transactionType
        """)
    BigDecimal calculateAccountTotalAmount(
            @Param("accountId") Long accountId,
            @Param("userId") Long userId,
            @Param("transactionType")
            TransactionType transactionType
    );

    // ==========================================
    // PHASE 25
    // ADVANCED TRANSACTION HISTORY
    // ==========================================

    // ==========================================
    // 13. COMBINED TRANSACTION FILTER
    // ==========================================

    @Query(
        value = """
            SELECT t FROM Transaction t
            WHERE t.account.user.id = :userId

            AND (
                :accountId IS NULL
                OR t.account.id = :accountId
            )

            AND (
                :transactionType IS NULL
                OR t.transactionType = :transactionType
            )

            AND (
                :startDate IS NULL
                OR t.createdAt >= :startDate
            )

            AND (
                :endDate IS NULL
                OR t.createdAt < :endDate
            )

            AND (
                :reference IS NULL
                OR UPPER(t.transactionReference) =
                   UPPER(:reference)
            )

            ORDER BY t.createdAt DESC, t.id DESC
            """,

        countQuery = """
            SELECT COUNT(t) FROM Transaction t
            WHERE t.account.user.id = :userId

            AND (
                :accountId IS NULL
                OR t.account.id = :accountId
            )

            AND (
                :transactionType IS NULL
                OR t.transactionType = :transactionType
            )

            AND (
                :startDate IS NULL
                OR t.createdAt >= :startDate
            )

            AND (
                :endDate IS NULL
                OR t.createdAt < :endDate
            )

            AND (
                :reference IS NULL
                OR UPPER(t.transactionReference) =
                   UPPER(:reference)
            )
            """
    )
    Page<Transaction> findFilteredTransactions(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionType")
            TransactionType transactionType,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate,

            @Param("reference")
            String reference,

            Pageable pageable
    );

    // ==========================================
    // 14. ACCOUNT WISE DATE RANGE HISTORY
    // ==========================================

    @Query("""
        SELECT t FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate

        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<Transaction> findAccountTransactionsByDateRange(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate,

            Pageable pageable
    );

    // ==========================================
    // 15. FILTERED TRANSACTION TOTAL
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t

        WHERE t.account.user.id = :userId

        AND (
            :accountId IS NULL
            OR t.account.id = :accountId
        )

        AND t.transactionType = :transactionType

        AND (
            :startDate IS NULL
            OR t.createdAt >= :startDate
        )

        AND (
            :endDate IS NULL
            OR t.createdAt < :endDate
        )

        AND (
            :reference IS NULL
            OR UPPER(t.transactionReference) =
               UPPER(:reference)
        )
        """)
    BigDecimal calculateFilteredTotalAmount(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionType")
            TransactionType transactionType,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate,

            @Param("reference")
            String reference
    );

    // ==========================================
    // 16. FILTERED TRANSACTION COUNT
    // ==========================================

    @Query("""
        SELECT COUNT(t)
        FROM Transaction t

        WHERE t.account.user.id = :userId

        AND (
            :accountId IS NULL
            OR t.account.id = :accountId
        )

        AND (
            :transactionType IS NULL
            OR t.transactionType = :transactionType
        )

        AND (
            :startDate IS NULL
            OR t.createdAt >= :startDate
        )

        AND (
            :endDate IS NULL
            OR t.createdAt < :endDate
        )

        AND (
            :reference IS NULL
            OR UPPER(t.transactionReference) =
               UPPER(:reference)
        )
        """)
    long countFilteredTransactions(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionType")
            TransactionType transactionType,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate,

            @Param("reference")
            String reference
    );

    // ==========================================
    // BANK STATEMENT SYSTEM
    // ==========================================

    // ==========================================
    // 17. STATEMENT TRANSACTIONS
    // OLDEST TO NEWEST
    // ==========================================

    @Query("""
        SELECT t FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate

        ORDER BY t.createdAt ASC, t.id ASC
        """)
    List<Transaction> findStatementTransactions(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate,

            Pageable pageable
    );

    // ==========================================
    // 18. STATEMENT TRANSACTION COUNT
    // ==========================================

    @Query("""
        SELECT COUNT(t)
        FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    long countStatementTransactions(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate
    );

    // ==========================================
    // 19. OPENING BALANCE SUPPORT
    // LAST TRANSACTION BEFORE STATEMENT START
    // ==========================================

    Optional<Transaction>
    findFirstByAccount_IdAndAccount_User_IdAndCreatedAtLessThanOrderByCreatedAtDescIdDesc(

            Long accountId,

            Long userId,

            LocalDateTime startDate
    );

    // ==========================================
    // 20. CLOSING BALANCE SUPPORT
    // LAST TRANSACTION BEFORE STATEMENT END
    // ==========================================

    @Query("""
        SELECT t FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.createdAt < :endDate

        ORDER BY t.createdAt DESC, t.id DESC
        """)
    List<Transaction> findTransactionsBeforeStatementEnd(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("endDate")
            LocalDateTime endDate,

            Pageable pageable
    );

    // ==========================================
    // 21. FIRST ACCOUNT TRANSACTION
    // INITIAL BALANCE SUPPORT
    // ==========================================

    Optional<Transaction>
    findFirstByAccount_IdAndAccount_User_IdOrderByCreatedAtAscIdAsc(

            Long accountId,

            Long userId
    );

    // ==========================================
    // 22. STATEMENT CREDIT / DEBIT TOTAL
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.transactionType = :transactionType

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    BigDecimal calculateStatementTotalAmount(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionType")
            TransactionType transactionType,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate
    );

    // ==========================================
    // 23. STATEMENT CREDIT / DEBIT COUNT
    // ==========================================

    @Query("""
        SELECT COUNT(t)
        FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.transactionType = :transactionType

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    long countStatementTransactionsByType(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionType")
            TransactionType transactionType,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate
    );

    // ==========================================
    // END OF TRANSACTION REPOSITORY
    // ==========================================
}

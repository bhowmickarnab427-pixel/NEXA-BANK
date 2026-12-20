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

/* ==========================================
   NEXA BANK - TRANSACTION REPOSITORY
   DEPOSIT, WITHDRAWAL AND MONEY TRANSFER
========================================== */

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
    // 10. TOTAL AMOUNT BY TRANSACTION TYPE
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
    // ==========================================

    Optional<Transaction>
    findFirstByAccount_IdAndAccount_User_IdAndCreatedAtLessThanOrderByCreatedAtDescIdDesc(

            Long accountId,

            Long userId,

            LocalDateTime startDate
    );

    // ==========================================
    // 20. CLOSING BALANCE SUPPORT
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
    // ==========================================

    Optional<Transaction>
    findFirstByAccount_IdAndAccount_User_IdOrderByCreatedAtAscIdAsc(

            Long accountId,

            Long userId
    );

    // ==========================================
    // 22. STATEMENT TOTAL BY TRANSACTION TYPE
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
    // 23. STATEMENT COUNT BY TRANSACTION TYPE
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
    // PHASE 26 - MONEY TRANSFER INTEGRATION
    // ==========================================

    // ==========================================
    // 24. MULTIPLE TRANSACTION TYPES HISTORY
    // ==========================================

    Page<Transaction>
    findByAccount_User_IdAndTransactionTypeInOrderByCreatedAtDescIdDesc(

            Long userId,

            List<TransactionType> transactionTypes,

            Pageable pageable
    );

    // ==========================================
    // 25. TOTAL AMOUNT BY MULTIPLE TYPES
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t

        WHERE t.account.user.id = :userId

        AND t.transactionType IN :transactionTypes
        """)
    BigDecimal calculateTotalAmountByTypes(

            @Param("userId")
            Long userId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes
    );

    // ==========================================
    // 26. COUNT BY MULTIPLE TRANSACTION TYPES
    // ==========================================

    @Query("""
        SELECT COUNT(t)
        FROM Transaction t

        WHERE t.account.user.id = :userId

        AND t.transactionType IN :transactionTypes
        """)
    long countTransactionsByTypes(

            @Param("userId")
            Long userId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes
    );

    // ==========================================
    // 27. PERIOD BASED MULTIPLE TYPE TOTAL
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t

        WHERE t.account.user.id = :userId

        AND t.transactionType IN :transactionTypes

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    BigDecimal calculateTotalAmountByTypesAndPeriod(

            @Param("userId")
            Long userId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate
    );

    // ==========================================
    // 28. ACCOUNT BASED MULTIPLE TYPE TOTAL
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.transactionType IN :transactionTypes
        """)
    BigDecimal calculateAccountTotalAmountByTypes(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes
    );

    // ==========================================
    // 29. FILTERED MULTIPLE TYPE TOTAL
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t

        WHERE t.account.user.id = :userId

        AND (
            :accountId IS NULL
            OR t.account.id = :accountId
        )

        AND t.transactionType IN :transactionTypes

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
    BigDecimal calculateFilteredTotalAmountByTypes(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate,

            @Param("reference")
            String reference
    );

    // ==========================================
    // 30. FILTERED MULTIPLE TYPE COUNT
    // ==========================================

    @Query("""
        SELECT COUNT(t)
        FROM Transaction t

        WHERE t.account.user.id = :userId

        AND (
            :accountId IS NULL
            OR t.account.id = :accountId
        )

        AND t.transactionType IN :transactionTypes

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
    long countFilteredTransactionsByTypes(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate,

            @Param("reference")
            String reference
    );

    // ==========================================
    // 31. STATEMENT MULTIPLE TYPE TOTAL
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.transactionType IN :transactionTypes

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    BigDecimal calculateStatementTotalAmountByTypes(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate
    );

    // ==========================================
    // 32. STATEMENT MULTIPLE TYPE COUNT
    // ==========================================

    @Query("""
        SELECT COUNT(t)
        FROM Transaction t

        WHERE t.account.user.id = :userId
        AND t.account.id = :accountId

        AND t.transactionType IN :transactionTypes

        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    long countStatementTransactionsByTypes(

            @Param("userId")
            Long userId,

            @Param("accountId")
            Long accountId,

            @Param("transactionTypes")
            List<TransactionType> transactionTypes,

            @Param("startDate")
            LocalDateTime startDate,

            @Param("endDate")
            LocalDateTime endDate
    );

    // ==========================================
    // 33. TOTAL CREDIT
    // DEPOSIT + TRANSFER_IN
    // ==========================================

    default BigDecimal calculateTotalCredits(
            Long userId
    ) {

        return calculateTotalAmountByTypes(

                userId,

                List.of(
                        TransactionType.DEPOSIT,
                        TransactionType.TRANSFER_IN
                )
        );
    }

    // ==========================================
    // 34. TOTAL DEBIT
    // WITHDRAWAL + TRANSFER_OUT
    // ==========================================

    default BigDecimal calculateTotalDebits(
            Long userId
    ) {

        return calculateTotalAmountByTypes(

                userId,

                List.of(
                        TransactionType.WITHDRAWAL,
                        TransactionType.TRANSFER_OUT
                )
        );
    }

    // ==========================================
    // 35. TOTAL INCOMING TRANSFER
    // ==========================================

    default BigDecimal calculateTotalTransferIn(
            Long userId
    ) {

        return calculateTotalAmount(

                userId,

                TransactionType.TRANSFER_IN
        );
    }

    // ==========================================
    // 36. TOTAL OUTGOING TRANSFER
    // ==========================================

    default BigDecimal calculateTotalTransferOut(
            Long userId
    ) {

        return calculateTotalAmount(

                userId,

                TransactionType.TRANSFER_OUT
        );
    }

    // ==========================================
    // 37. TOTAL CREDIT COUNT
    // ==========================================

    default long countCreditTransactions(
            Long userId
    ) {

        return countTransactionsByTypes(

                userId,

                List.of(
                        TransactionType.DEPOSIT,
                        TransactionType.TRANSFER_IN
                )
        );
    }

    // ==========================================
    // 38. TOTAL DEBIT COUNT
    // ==========================================

    default long countDebitTransactions(
            Long userId
    ) {

        return countTransactionsByTypes(

                userId,

                List.of(
                        TransactionType.WITHDRAWAL,
                        TransactionType.TRANSFER_OUT
                )
        );
    }

    // ==========================================
    // 39. TOTAL TRANSFER LEDGER ENTRY COUNT
    // ==========================================

    default long countTransferTransactions(
            Long userId
    ) {

        return countTransactionsByTypes(

                userId,

                List.of(
                        TransactionType.TRANSFER_IN,
                        TransactionType.TRANSFER_OUT
                )
        );
    }

    // ==========================================
    // 40. PERIOD BASED CREDIT TOTAL
    // ==========================================

    default BigDecimal calculateCreditsByPeriod(

            Long userId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        return calculateTotalAmountByTypesAndPeriod(

                userId,

                List.of(
                        TransactionType.DEPOSIT,
                        TransactionType.TRANSFER_IN
                ),

                startDate,

                endDate
        );
    }

    // ==========================================
    // 41. PERIOD BASED DEBIT TOTAL
    // ==========================================

    default BigDecimal calculateDebitsByPeriod(

            Long userId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        return calculateTotalAmountByTypesAndPeriod(

                userId,

                List.of(
                        TransactionType.WITHDRAWAL,
                        TransactionType.TRANSFER_OUT
                ),

                startDate,

                endDate
        );
    }

    // ==========================================
    // 42. STATEMENT TOTAL CREDIT
    // ==========================================

    default BigDecimal calculateStatementCredits(

            Long userId,

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        return calculateStatementTotalAmountByTypes(

                userId,

                accountId,

                List.of(
                        TransactionType.DEPOSIT,
                        TransactionType.TRANSFER_IN
                ),

                startDate,

                endDate
        );
    }

    // ==========================================
    // 43. STATEMENT TOTAL DEBIT
    // ==========================================

    default BigDecimal calculateStatementDebits(

            Long userId,

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        return calculateStatementTotalAmountByTypes(

                userId,

                accountId,

                List.of(
                        TransactionType.WITHDRAWAL,
                        TransactionType.TRANSFER_OUT
                ),

                startDate,

                endDate
        );
    }

    // ==========================================
    // 44. STATEMENT CREDIT COUNT
    // ==========================================

    default long countStatementCredits(

            Long userId,

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        return countStatementTransactionsByTypes(

                userId,

                accountId,

                List.of(
                        TransactionType.DEPOSIT,
                        TransactionType.TRANSFER_IN
                ),

                startDate,

                endDate
        );
    }

    // ==========================================
    // 45. STATEMENT DEBIT COUNT
    // ==========================================

    default long countStatementDebits(

            Long userId,

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        return countStatementTransactionsByTypes(

                userId,

                accountId,

                List.of(
                        TransactionType.WITHDRAWAL,
                        TransactionType.TRANSFER_OUT
                ),

                startDate,

                endDate
        );
    }

    // ==========================================
    // END OF TRANSACTION REPOSITORY
    // ==========================================
}

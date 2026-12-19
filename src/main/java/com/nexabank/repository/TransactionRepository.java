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
import java.util.Optional;

public interface TransactionRepository
        extends Repository<Transaction, Long> {

    // ==============================
    // SAVE TRANSACTION
    // ==============================

    Transaction saveAndFlush(Transaction transaction);

    // ==============================
    // TRANSACTION REFERENCE
    // ==============================

    boolean existsByTransactionReference(
            String transactionReference
    );

    Optional<Transaction>
    findByTransactionReferenceAndAccount_User_Id(
            String transactionReference,
            Long userId
    );

    // ==============================
    // DUPLICATE TRANSACTION CHECK
    // ==============================

    Optional<Transaction>
    findByAccount_IdAndIdempotencyKey(
            Long accountId,
            String idempotencyKey
    );

    // ==============================
    // SECURE TRANSACTION DETAILS
    // ==============================

    Optional<Transaction> findByIdAndAccount_User_Id(
            Long transactionId,
            Long userId
    );

    // ==============================
    // USER TRANSACTION HISTORY
    // ==============================

    Page<Transaction>
    findByAccount_User_IdOrderByCreatedAtDescIdDesc(
            Long userId,
            Pageable pageable
    );

    // ==============================
    // ACCOUNT TRANSACTION HISTORY
    // ==============================

    Page<Transaction>
    findByAccount_IdAndAccount_User_IdOrderByCreatedAtDescIdDesc(
            Long accountId,
            Long userId,
            Pageable pageable
    );

    // ==============================
    // FILTER BY TRANSACTION TYPE
    // ==============================

    Page<Transaction>
    findByAccount_User_IdAndTransactionTypeOrderByCreatedAtDescIdDesc(
            Long userId,
            TransactionType transactionType,
            Pageable pageable
    );

    // ==============================
    // FILTER BY DATE RANGE
    // ==============================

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

    // ==============================
    // COUNT TRANSACTIONS
    // ==============================

    long countByAccount_User_Id(Long userId);

    long countByAccount_IdAndAccount_User_Id(
            Long accountId,
            Long userId
    );

    long countByAccount_User_IdAndTransactionType(
            Long userId,
            TransactionType transactionType
    );

    // ==============================
    // TOTAL DEPOSIT / WITHDRAWAL
    // ==============================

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

    // ==============================
    // PERIOD BASED ANALYTICS
    // ==============================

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

    // ==============================
    // ACCOUNT BASED TOTAL AMOUNT
    // ==============================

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
}

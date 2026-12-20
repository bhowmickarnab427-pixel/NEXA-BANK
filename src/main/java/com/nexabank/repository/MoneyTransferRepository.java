package com.nexabank.repository;

import com.nexabank.model.MoneyTransfer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface MoneyTransferRepository
        extends JpaRepository<MoneyTransfer, Long> {

    // ==========================================
    // 1. DUPLICATE TRANSFER PROTECTION
    // ==========================================

    Optional<MoneyTransfer>
        findByInitiatedByAndIdempotencyKey(
            Long initiatedBy,
            String idempotencyKey
        );

    boolean existsByInitiatedByAndIdempotencyKey(
        Long initiatedBy,
        String idempotencyKey
    );

    // ==========================================
    // 2. TRANSFER REFERENCE VALIDATION
    // ==========================================

    boolean existsByTransferReference(
        String transferReference
    );

    // ==========================================
    // 3. CUSTOMER TRANSFER HISTORY
    // ==========================================

    @Query("""
        SELECT t
        FROM MoneyTransfer t
        WHERE t.senderAccountId IN (
            SELECT a.id
            FROM BankAccount a
            WHERE a.user.id = :userId
        )
        OR t.receiverAccountId IN (
            SELECT a.id
            FROM BankAccount a
            WHERE a.user.id = :userId
        )
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<MoneyTransfer> findCustomerTransfers(

        @Param("userId")
        Long userId,

        Pageable pageable
    );

    // ==========================================
    // 4. SENT MONEY HISTORY
    // ==========================================

    @Query("""
        SELECT t
        FROM MoneyTransfer t
        WHERE t.senderAccountId IN (
            SELECT a.id
            FROM BankAccount a
            WHERE a.user.id = :userId
        )
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<MoneyTransfer> findSentTransfers(

        @Param("userId")
        Long userId,

        Pageable pageable
    );

    // ==========================================
    // 5. RECEIVED MONEY HISTORY
    // ==========================================

    @Query("""
        SELECT t
        FROM MoneyTransfer t
        WHERE t.receiverAccountId IN (
            SELECT a.id
            FROM BankAccount a
            WHERE a.user.id = :userId
        )
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<MoneyTransfer> findReceivedTransfers(

        @Param("userId")
        Long userId,

        Pageable pageable
    );

    // ==========================================
    // 6. SECURE TRANSFER REFERENCE LOOKUP
    // ==========================================

    @Query("""
        SELECT t
        FROM MoneyTransfer t
        WHERE t.transferReference = :reference
        AND (
            t.senderAccountId IN (
                SELECT a.id
                FROM BankAccount a
                WHERE a.user.id = :userId
            )
            OR t.receiverAccountId IN (
                SELECT a.id
                FROM BankAccount a
                WHERE a.user.id = :userId
            )
        )
        """)
    Optional<MoneyTransfer> findCustomerTransfer(

        @Param("reference")
        String reference,

        @Param("userId")
        Long userId
    );

    // ==========================================
    // 7. ACCOUNT-WISE TRANSFER HISTORY
    // ==========================================

    @Query("""
        SELECT t
        FROM MoneyTransfer t
        WHERE (
            t.senderAccountId = :accountId
            OR t.receiverAccountId = :accountId
        )
        AND :accountId IN (
            SELECT a.id
            FROM BankAccount a
            WHERE a.user.id = :userId
        )
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<MoneyTransfer> findAccountTransfers(

        @Param("userId")
        Long userId,

        @Param("accountId")
        Long accountId,

        Pageable pageable
    );

    // ==========================================
    // 8. DATE-WISE TRANSFER HISTORY
    // ==========================================

    @Query("""
        SELECT t
        FROM MoneyTransfer t
        WHERE (
            t.senderAccountId IN (
                SELECT a.id
                FROM BankAccount a
                WHERE a.user.id = :userId
            )
            OR t.receiverAccountId IN (
                SELECT a.id
                FROM BankAccount a
                WHERE a.user.id = :userId
            )
        )
        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        ORDER BY t.createdAt DESC, t.id DESC
        """)
    Page<MoneyTransfer> findTransfersByDateRange(

        @Param("userId")
        Long userId,

        @Param("startDate")
        LocalDateTime startDate,

        @Param("endDate")
        LocalDateTime endDate,

        Pageable pageable
    );

    // ==========================================
    // 9. TOTAL MONEY SENT
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM MoneyTransfer t
        WHERE t.senderAccountId IN (
            SELECT a.id
            FROM BankAccount a
            WHERE a.user.id = :userId
        )
        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    BigDecimal calculateTotalSent(

        @Param("userId")
        Long userId,

        @Param("startDate")
        LocalDateTime startDate,

        @Param("endDate")
        LocalDateTime endDate
    );

    // ==========================================
    // 10. TOTAL MONEY RECEIVED
    // ==========================================

    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM MoneyTransfer t
        WHERE t.receiverAccountId IN (
            SELECT a.id
            FROM BankAccount a
            WHERE a.user.id = :userId
        )
        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    BigDecimal calculateTotalReceived(

        @Param("userId")
        Long userId,

        @Param("startDate")
        LocalDateTime startDate,

        @Param("endDate")
        LocalDateTime endDate
    );

    // ==========================================
    // 11. TRANSFER COUNT
    // ==========================================

    @Query("""
        SELECT COUNT(t)
        FROM MoneyTransfer t
        WHERE t.initiatedBy = :userId
        AND t.createdAt >= :startDate
        AND t.createdAt < :endDate
        """)
    long countInitiatedTransfers(

        @Param("userId")
        Long userId,

        @Param("startDate")
        LocalDateTime startDate,

        @Param("endDate")
        LocalDateTime endDate
    );
}

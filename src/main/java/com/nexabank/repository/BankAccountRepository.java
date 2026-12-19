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


    // Find Account by Account Number

    Optional<BankAccount> findByAccountNumber(
            String accountNumber
    );


    // Check Duplicate Account Number

    boolean existsByAccountNumber(
            String accountNumber
    );


    // Find All Accounts of a User

    List<BankAccount> findByUser_IdOrderByCreatedAtDesc(
            Long userId
    );


    // Find Account by ID and Owner

    Optional<BankAccount> findByIdAndUser_Id(
            Long accountId,
            Long userId
    );


    // Find Account by Number and Owner

    Optional<BankAccount> findByAccountNumberAndUser_Id(
            String accountNumber,
            Long userId
    );


    // Find Accounts by Account Type

    List<BankAccount> findByUser_IdAndAccountType(
            Long userId,
            AccountType accountType
    );


    // Find Accounts by Status

    List<BankAccount> findByAccountStatus(
            AccountStatus accountStatus
    );


    // Find User Accounts by Status

    List<BankAccount> findByUser_IdAndAccountStatus(
            Long userId,
            AccountStatus accountStatus
    );


    // Count User Accounts

    long countByUser_Id(
            Long userId
    );


    // Count Accounts by Status

    long countByAccountStatus(
            AccountStatus accountStatus
    );


    // Count User Accounts by Type

    long countByUser_IdAndAccountType(
            Long userId,
            AccountType accountType
    );


    // Lock Account by ID

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.id = :accountId
        """)
    Optional<BankAccount> findByIdForUpdate(
            @Param("accountId") Long accountId
    );


    // Lock Account by Number

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT a FROM BankAccount a
        WHERE a.accountNumber = :accountNumber
        """)
    Optional<BankAccount> findByAccountNumberForUpdate(
            @Param("accountNumber") String accountNumber
    );


    // Lock Account and Verify Ownership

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


    // Calculate User Total Balance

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


    // Calculate Total Bank Balance

    @Query("""
        SELECT COALESCE(SUM(a.balance), 0)
        FROM BankAccount a
        """)
    BigDecimal calculateTotalBankBalance();

}

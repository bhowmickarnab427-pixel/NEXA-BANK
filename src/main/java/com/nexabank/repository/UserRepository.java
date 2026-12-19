
package com.nexabank.repository;

// ==========================================
// NEXA BANK - SECURE USER REPOSITORY
// ==========================================

import com.nexabank.model.User;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository
        extends JpaRepository<User, Long> {

    // ======================================
    // 1. FIND USER BY MOBILE NUMBER
    // ======================================

    Optional<User> findByMobile(
        String mobile
    );

    // ======================================
    // 2. FIND USERS BY EMAIL ADDRESS
    // ======================================

    List<User> findByEmailIgnoreCase(
        String email
    );

    // ======================================
    // 3. CHECK MOBILE NUMBER EXISTENCE
    // ======================================

    boolean existsByMobile(
        String mobile
    );

    // ======================================
    // 4. CHECK EMAIL ADDRESS EXISTENCE
    // ======================================

    boolean existsByEmailIgnoreCase(
        String email
    );

    // ======================================
    // 5. FIND USER BY ID WITH WRITE LOCK
    // ======================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)

    @Query("""
        SELECT u
        FROM User u
        WHERE u.id = :userId
        """)

    Optional<User> findByIdForUpdate(

        @Param("userId")
        Long userId

    );

    // ======================================
    // 6. FIND USER BY MOBILE WITH WRITE LOCK
    // ======================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)

    @Query("""
        SELECT u
        FROM User u
        WHERE u.mobile = :mobile
        """)

    Optional<User> findByMobileForUpdate(

        @Param("mobile")
        String mobile

    );

    // ======================================
    // 7. FIND MOBILE VERIFIED USER
    // ======================================

    Optional<User>
        findByMobileAndMobileVerifiedTrue(

            String mobile

        );

    // ======================================
    // 8. FIND EMAIL VERIFIED USERS
    // ======================================

    List<User>
        findByEmailIgnoreCaseAndEmailVerifiedTrue(

            String email

        );

    // ======================================
    // 9. FIND FULLY VERIFIED USER
    // ======================================

    Optional<User>
        findByMobileAndMobileVerifiedTrueAndEmailVerifiedTrue(

            String mobile

        );

    // ======================================
    // 10. FIND LOGIN ELIGIBLE USER
    // ======================================

    Optional<User>
        findByMobileAndMobileVerifiedTrueAndEmailVerifiedTrueAndTermsAcceptedTrueAndAccountStatus(

            String mobile,

            User.AccountStatus accountStatus

        );

    // ======================================
    // 11. FIND LOGIN ELIGIBLE USER WITH LOCK
    // ======================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)

    @Query("""
        SELECT u
        FROM User u
        WHERE u.mobile = :mobile
        AND u.mobileVerified = true
        AND u.emailVerified = true
        AND u.termsAccepted = true
        AND u.accountStatus = :accountStatus
        """)

    Optional<User> findLoginEligibleUserForUpdate(

        @Param("mobile")
        String mobile,

        @Param("accountStatus")
        User.AccountStatus accountStatus

    );

    // ======================================
    // 12. FIND USERS BY ACCOUNT STATUS
    // ======================================

    List<User> findByAccountStatus(

        User.AccountStatus accountStatus

    );

    // ======================================
    // 13. FIND USERS BY ROLE
    // ======================================

    List<User> findByRole(

        User.Role role

    );

    // ======================================
    // 14. COUNT FULLY VERIFIED USERS
    // ======================================

    long countByMobileVerifiedTrueAndEmailVerifiedTrue();

    // ======================================
    // 15. COUNT MOBILE UNVERIFIED USERS
    // ======================================

    long countByMobileVerifiedFalse();

    // ======================================
    // 16. COUNT EMAIL UNVERIFIED USERS
    // ======================================

    long countByEmailVerifiedFalse();

    // ======================================
    // 17. COUNT USERS BY ACCOUNT STATUS
    // ======================================

    long countByAccountStatus(

        User.AccountStatus accountStatus

    );

    // ======================================
    // 18. COUNT USERS BY ROLE
    // ======================================

    long countByRole(

        User.Role role

    );

    // ======================================
    // 19. SEARCH USERS BY FULL NAME
    // ======================================

    List<User> findByFullNameContainingIgnoreCase(

        String fullName

    );

    // ======================================
    // 20. FIND RECENTLY REGISTERED USERS
    // ======================================

    List<User> findTop10ByOrderByCreatedAtDesc();

    // ======================================
    // 21. FIND USERS WITH PENDING EMAIL
    // VERIFICATION
    // ======================================

    @Query("""
        SELECT u
        FROM User u
        WHERE u.mobileVerified = true
        AND u.emailVerified = false
        AND u.termsAccepted = true
        AND u.accountStatus = :accountStatus
        ORDER BY u.createdAt DESC
        """)

    List<User> findPendingEmailVerificationUsers(

        @Param("accountStatus")
        User.AccountStatus accountStatus

    );

    // ======================================
    // 22. COUNT PENDING EMAIL VERIFICATIONS
    // ======================================

    @Query("""
        SELECT COUNT(u)
        FROM User u
        WHERE u.mobileVerified = true
        AND u.emailVerified = false
        AND u.termsAccepted = true
        AND u.accountStatus = :accountStatus
        """)

    long countPendingEmailVerifications(

        @Param("accountStatus")
        User.AccountStatus accountStatus

    );

    // ======================================
    // 23. CHECK LOGIN ELIGIBILITY
    // ======================================

    @Query("""
        SELECT COUNT(u)
        FROM User u
        WHERE u.id = :userId
        AND u.mobileVerified = true
        AND u.emailVerified = true
        AND u.termsAccepted = true
        AND u.accountStatus = :accountStatus
        """)

    long countLoginEligibleUser(

        @Param("userId")
        Long userId,

        @Param("accountStatus")
        User.AccountStatus accountStatus

    );

// ======================================
// 24. FIND USER BY EMAIL WITH WRITE LOCK
// ======================================

@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("""
    SELECT u
    FROM User u
    WHERE LOWER(u.email) = LOWER(:email)
    """)
List<User> findByEmailForUpdate(
        @Param("email") String email
);

// ======================================
// 25. FIND EMAIL OTP LOGIN ELIGIBLE USER
// ======================================

@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("""
    SELECT u
    FROM User u
    WHERE LOWER(u.email) = LOWER(:email)
    AND u.emailVerified = true
    AND u.termsAccepted = true
    AND u.accountStatus = :accountStatus
    """)
List<User> findEmailLoginEligibleUsersForUpdate(
        @Param("email") String email,
        @Param("accountStatus")
        User.AccountStatus accountStatus
);

// ======================================
// 26. COUNT USERS BY EMAIL ADDRESS
// ======================================

long countByEmailIgnoreCase(String email);

}

// ==========================================
// END OF NEXA BANK USER REPOSITORY
// ==========================================

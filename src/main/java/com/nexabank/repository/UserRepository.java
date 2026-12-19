
package com.nexabank.repository;

import com.nexabank.model.User;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

// ==========================================
// NEXA BANK - USER REPOSITORY
// ==========================================

@Repository
public interface UserRepository
        extends JpaRepository<User, Long> {

    // ======================================
    // FIND USER BY MOBILE NUMBER
    // ======================================

    Optional<User> findByMobile(String mobile);

    // ======================================
    // FIND USERS BY EMAIL ADDRESS
    // ======================================

    List<User> findByEmailIgnoreCase(String email);

    // ======================================
    // CHECK MOBILE NUMBER EXISTS
    // ======================================

    boolean existsByMobile(String mobile);

    // ======================================
    // CHECK EMAIL ADDRESS EXISTS
    // ======================================

    boolean existsByEmailIgnoreCase(String email);

    // ======================================
    // FIND MOBILE VERIFIED USER
    // ======================================

    Optional<User> findByMobileAndMobileVerifiedTrue(
            String mobile
    );

    // ======================================
    // FIND EMAIL VERIFIED USERS
    // ======================================

    List<User> findByEmailIgnoreCaseAndEmailVerifiedTrue(
            String email
    );

    // ======================================
    // FIND FULLY VERIFIED ACTIVE USER
    // ======================================

    Optional<User>
    findByMobileAndMobileVerifiedTrueAndEmailVerifiedTrueAndTermsAcceptedTrueAndAccountStatus(
            String mobile,
            User.AccountStatus accountStatus
    );

    // ======================================
    // FIND USERS BY ACCOUNT STATUS
    // ======================================

    List<User> findByAccountStatus(
            User.AccountStatus accountStatus
    );

    // ======================================
    // FIND USERS BY ROLE
    // ======================================

    List<User> findByRole(User.Role role);

    // ======================================
    // COUNT VERIFIED USERS
    // ======================================

    long countByMobileVerifiedTrueAndEmailVerifiedTrue();

    // ======================================
    // COUNT UNVERIFIED MOBILE USERS
    // ======================================

    long countByMobileVerifiedFalse();

    // ======================================
    // COUNT UNVERIFIED EMAIL USERS
    // ======================================

    long countByEmailVerifiedFalse();

    // ======================================
    // COUNT USERS BY ACCOUNT STATUS
    // ======================================

    long countByAccountStatus(
            User.AccountStatus accountStatus
    );

    // ======================================
    // SEARCH USERS BY NAME
    // ======================================

    List<User> findByFullNameContainingIgnoreCase(
            String fullName
    );

    // ======================================
    // FIND RECENTLY REGISTERED USERS
    // ======================================

    List<User> findTop10ByOrderByCreatedAtDesc();

}

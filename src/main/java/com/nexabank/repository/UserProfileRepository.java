package com.nexabank.repository;

import com.nexabank.model.UserProfile;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

// ============================================
// NEXA BANK - USER PROFILE REPOSITORY
// ============================================

@Repository
public interface UserProfileRepository
        extends JpaRepository<UserProfile, Long> {

    // ========================================
    // 1. FIND USER PROFILE
    // ========================================

    Optional<UserProfile> findByUserId(Long userId);

    // ========================================
    // 2. CHECK PROFILE EXISTENCE
    // ========================================

    boolean existsByUserId(Long userId);

    // ========================================
    // 3. FIND PROFILE WITH USER INFORMATION
    // ========================================

    @Query("""
        SELECT p FROM UserProfile p
        JOIN FETCH p.user
        WHERE p.userId = :userId
        """)
    Optional<UserProfile> findProfileWithUser(
            @Param("userId") Long userId
    );

    // ========================================
    // 4. LOCK PROFILE DURING UPDATE
    // ========================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT p FROM UserProfile p
        WHERE p.userId = :userId
        """)
    Optional<UserProfile> findByUserIdForUpdate(
            @Param("userId") Long userId
    );

}

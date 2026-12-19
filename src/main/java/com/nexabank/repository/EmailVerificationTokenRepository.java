
package com.nexabank.repository;

// ==========================================
// NEXA BANK - EMAIL VERIFICATION REPOSITORY
// ==========================================

import com.nexabank.model.EmailVerificationToken;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface EmailVerificationTokenRepository

        extends JpaRepository<EmailVerificationToken, Long> {

    // ======================================
    // 1. FIND TOKEN BY SHA-256 HASH
    // ======================================

    Optional<EmailVerificationToken> findByTokenHash(
        String tokenHash
    );

    // ======================================
    // 2. CHECK TOKEN HASH EXISTENCE
    // ======================================

    boolean existsByTokenHash(
        String tokenHash
    );

    // ======================================
    // 3. SECURE TOKEN LOOKUP WITH USER ID
    // ======================================

    @Query("""
        SELECT t
        FROM EmailVerificationToken t
        WHERE t.user.id = :userId
        AND t.tokenHash = :tokenHash
        """)

    Optional<EmailVerificationToken> findByUserIdAndTokenHash(

        @Param("userId")
        Long userId,

        @Param("tokenHash")
        String tokenHash

    );

    // ======================================
    // 4. SECURE TOKEN LOOKUP WITH WRITE LOCK
    // ======================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)

    @Query("""
        SELECT t
        FROM EmailVerificationToken t
        WHERE t.user.id = :userId
        AND t.tokenHash = :tokenHash
        """)

    Optional<EmailVerificationToken> findTokenForUpdate(

        @Param("userId")
        Long userId,

        @Param("tokenHash")
        String tokenHash

    );

    // ======================================
    // 5. FIND ALL TOKENS OF A USER
    // ======================================

    List<EmailVerificationToken>
        findByUser_IdOrderByCreatedAtDesc(
            Long userId
        );

    // ======================================
    // 6. FIND LATEST USER TOKEN
    // ======================================

    Optional<EmailVerificationToken>
        findFirstByUser_IdOrderByCreatedAtDescIdDesc(
            Long userId
        );

    // ======================================
    // 7. FIND ACTIVE TOKENS
    // ======================================

    @Query("""
        SELECT t
        FROM EmailVerificationToken t
        WHERE t.user.id = :userId
        AND t.used = false
        AND t.revoked = false
        AND t.expiresAt > :currentTime
        ORDER BY t.createdAt DESC, t.id DESC
        """)

    List<EmailVerificationToken> findActiveTokens(

        @Param("userId")
        Long userId,

        @Param("currentTime")
        LocalDateTime currentTime

    );

    // ======================================
    // 8. FIND ACTIVE TOKENS WITH WRITE LOCK
    // ======================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)

    @Query("""
        SELECT t
        FROM EmailVerificationToken t
        WHERE t.user.id = :userId
        AND t.used = false
        AND t.revoked = false
        AND t.expiresAt > :currentTime
        ORDER BY t.id ASC
        """)

    List<EmailVerificationToken> findActiveTokensForUpdate(

        @Param("userId")
        Long userId,

        @Param("currentTime")
        LocalDateTime currentTime

    );

    // ======================================
    // 9. CHECK ACTIVE TOKEN EXISTENCE
    // ======================================

    boolean
        existsByUser_IdAndUsedFalseAndRevokedFalseAndExpiresAtAfter(

            Long userId,

            LocalDateTime currentTime

        );

    // ======================================
    // 10. FIND USED TOKENS
    // ======================================

    List<EmailVerificationToken>
        findByUser_IdAndUsedTrueOrderByUsedAtDesc(

            Long userId

        );

    // ======================================
    // 11. FIND REVOKED TOKENS
    // ======================================

    List<EmailVerificationToken>
        findByUser_IdAndRevokedTrueOrderByRevokedAtDesc(

            Long userId

        );

    // ======================================
    // 12. FIND EXPIRED UNUSED TOKENS
    // ======================================

    @Query("""
        SELECT t
        FROM EmailVerificationToken t
        WHERE t.used = false
        AND t.revoked = false
        AND t.expiresAt <= :currentTime
        ORDER BY t.expiresAt ASC
        """)

    List<EmailVerificationToken> findExpiredTokens(

        @Param("currentTime")
        LocalDateTime currentTime

    );

    // ======================================
    // 13. REVOKE ALL UNUSED USER TOKENS
    // ======================================

    @Transactional

    @Modifying(
        flushAutomatically = true,
        clearAutomatically = true
    )

    @Query("""
        UPDATE EmailVerificationToken t
        SET t.revoked = true,
            t.revokedAt = :currentTime
        WHERE t.user.id = :userId
        AND t.used = false
        AND t.revoked = false
        AND t.createdAt <= :currentTime
        """)

    int revokeAllUnusedTokens(

        @Param("userId")
        Long userId,

        @Param("currentTime")
        LocalDateTime currentTime

    );

    // ======================================
    // 14. REVOKE A SPECIFIC TOKEN
    // ======================================

    @Transactional

    @Modifying(
        flushAutomatically = true,
        clearAutomatically = true
    )

    @Query("""
        UPDATE EmailVerificationToken t
        SET t.revoked = true,
            t.revokedAt = :currentTime
        WHERE t.id = :tokenId
        AND t.user.id = :userId
        AND t.used = false
        AND t.revoked = false
        AND t.createdAt <= :currentTime
        """)

    int revokeTokenById(

        @Param("tokenId")
        Long tokenId,

        @Param("userId")
        Long userId,

        @Param("currentTime")
        LocalDateTime currentTime

    );

    // ======================================
    // 15. COUNT TOKENS CREATED RECENTLY
    // ======================================

    long countByUser_IdAndCreatedAtGreaterThanEqual(

        Long userId,

        LocalDateTime startTime

    );

    // ======================================
    // 16. COUNT TOTAL USER TOKENS
    // ======================================

    long countByUser_Id(
        Long userId
    );

    // ======================================
    // 17. COUNT USED USER TOKENS
    // ======================================

    long countByUser_IdAndUsedTrue(
        Long userId
    );

    // ======================================
    // 18. COUNT REVOKED USER TOKENS
    // ======================================

    long countByUser_IdAndRevokedTrue(
        Long userId
    );

    // ======================================
    // 19. COUNT ALL ACTIVE TOKENS
    // ======================================

    @Query("""
        SELECT COUNT(t)
        FROM EmailVerificationToken t
        WHERE t.used = false
        AND t.revoked = false
        AND t.expiresAt > :currentTime
        """)

    long countActiveTokens(

        @Param("currentTime")
        LocalDateTime currentTime

    );

    // ======================================
    // 20. COUNT ALL USED TOKENS
    // ======================================

    long countByUsedTrue();

    // ======================================
    // 21. COUNT ALL REVOKED TOKENS
    // ======================================

    long countByRevokedTrue();

    // ======================================
    // 22. COUNT EXPIRED UNUSED TOKENS
    // ======================================

    @Query("""
        SELECT COUNT(t)
        FROM EmailVerificationToken t
        WHERE t.used = false
        AND t.revoked = false
        AND t.expiresAt <= :currentTime
        """)

    long countExpiredTokens(

        @Param("currentTime")
        LocalDateTime currentTime

    );

    // ======================================
    // 23. DELETE OLD EXPIRED UNUSED TOKENS
    // ======================================

    @Transactional

    @Modifying(
        flushAutomatically = true,
        clearAutomatically = true
    )

    @Query("""
        DELETE FROM EmailVerificationToken t
        WHERE t.used = false
        AND t.revoked = false
        AND t.expiresAt < :cutoffTime
        """)

    int deleteExpiredUnusedTokens(

        @Param("cutoffTime")
        LocalDateTime cutoffTime

    );

    // ======================================
    // 24. DELETE OLD USED TOKENS
    // ======================================

    @Transactional

    @Modifying(
        flushAutomatically = true,
        clearAutomatically = true
    )

    @Query("""
        DELETE FROM EmailVerificationToken t
        WHERE t.used = true
        AND t.usedAt < :cutoffTime
        AND t.expiresAt < :cutoffTime
        """)

    int deleteOldUsedTokens(

        @Param("cutoffTime")
        LocalDateTime cutoffTime

    );

    // ======================================
    // 25. DELETE OLD REVOKED TOKENS
    // ======================================

    @Transactional

    @Modifying(
        flushAutomatically = true,
        clearAutomatically = true
    )

    @Query("""
        DELETE FROM EmailVerificationToken t
        WHERE t.revoked = true
        AND t.revokedAt < :cutoffTime
        AND t.expiresAt < :cutoffTime
        """)

    int deleteOldRevokedTokens(

        @Param("cutoffTime")
        LocalDateTime cutoffTime

    );

}

// ==========================================
// END OF EMAIL VERIFICATION TOKEN REPOSITORY
// ==========================================

package com.nexabank.repository;

import com.nexabank.model.EmailReservation;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

// ============================================
// NEXA BANK - EMAIL RESERVATION REPOSITORY
// ============================================

@Repository
public interface EmailReservationRepository
        extends JpaRepository<EmailReservation, Long> {

    // ========================================
    // 1. FIND RESERVED EMAIL
    // ========================================

    Optional<EmailReservation> findByEmailIgnoreCase(
            String email
    );

    // ========================================
    // 2. CHECK EMAIL RESERVATION
    // ========================================

    boolean existsByEmailIgnoreCase(
            String email
    );

    // ========================================
    // 3. FIND CUSTOMER EMAIL HISTORY
    // ========================================

    List<EmailReservation>
        findByUser_IdOrderByReservedAtDesc(
            Long userId
        );

    // ========================================
    // 4. FIND RESERVATION BY STATUS
    // ========================================

    Optional<EmailReservation>
        findByEmailIgnoreCaseAndReservationStatus(

            String email,

            EmailReservation.ReservationStatus
                    reservationStatus
        );

    // ========================================
    // 5. LOCK RESERVED EMAIL
    // ========================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT er
        FROM EmailReservation er
        WHERE er.email = :email
        """)
    Optional<EmailReservation> findByEmailForUpdate(

            @Param("email") String email
    );

    // ========================================
    // 6. LOCK CUSTOMER ACTIVE RESERVATION
    // ========================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT er
        FROM EmailReservation er
        WHERE er.user.id = :userId
        AND er.reservationStatus = :status
        """)
    Optional<EmailReservation>
        findByUserIdAndStatusForUpdate(

            @Param("userId") Long userId,

            @Param("status")
            EmailReservation.ReservationStatus status
        );

    // ========================================
    // 7. FIND ACTIVE CUSTOMER EMAIL
    // ========================================

    @Query("""
        SELECT er
        FROM EmailReservation er
        WHERE er.user.id = :userId
        AND er.reservationStatus = :status
        """)
    Optional<EmailReservation>
        findByUserIdAndStatus(

            @Param("userId") Long userId,

            @Param("status")
            EmailReservation.ReservationStatus status
        );

    // ========================================
    // 8. COUNT CUSTOMER RESERVATIONS
    // ========================================

    long countByUser_Id(
            Long userId
    );

    // ========================================
    // 9. COUNT RESERVATIONS BY STATUS
    // ========================================

    long countByReservationStatus(

            EmailReservation.ReservationStatus
                    reservationStatus
    );

}

// ============================================
// END OF EMAIL RESERVATION REPOSITORY
// ============================================

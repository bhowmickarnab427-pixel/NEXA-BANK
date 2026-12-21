package com.nexabank.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;
import java.util.Objects;

// ============================================
// NEXA BANK - PERMANENT EMAIL RESERVATION
// ============================================

@Entity
@Table(name = "email_reservations")
public class EmailReservation {

    // ========================================
    // 1. RESERVATION ID
    // ========================================

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ========================================
    // 2. RESERVED EMAIL
    // ========================================

    @NotBlank
    @Email
    @Size(max = 254)
    @Column(
        name = "email",
        nullable = false,
        unique = true,
        length = 254,
        updatable = false
    )
    private String email;

    // ========================================
    // 3. ORIGINAL CUSTOMER
    // ========================================

    @ManyToOne(
        fetch = FetchType.LAZY,
        optional = false
    )
    @JoinColumn(
        name = "user_id",
        nullable = false,
        updatable = false
    )
    private User user;

    // ========================================
    // 4. RESERVATION STATUS
    // ========================================

    @Enumerated(EnumType.STRING)
    @Column(
        name = "reservation_status",
        nullable = false,
        length = 20
    )
    private ReservationStatus reservationStatus =
            ReservationStatus.ACTIVE;

    // ========================================
    // 5. RESERVATION TIMESTAMPS
    // ========================================

    @Column(
        name = "reserved_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime reservedAt;

    @Column(name = "retired_at")
    private LocalDateTime retiredAt;

    // ========================================
    // 6. GENERATED ACTIVE CUSTOMER ID
    // ========================================

    @Column(
        name = "active_user_id",
        insertable = false,
        updatable = false
    )
    private Long activeUserId;

    // ========================================
    // 7. RESERVATION STATUS ENUM
    // ========================================

    public enum ReservationStatus {

        ACTIVE,
        RETIRED
    }

    // ========================================
    // 8. JPA CONSTRUCTOR
    // ========================================

    protected EmailReservation() {
    }

    // ========================================
    // 9. CREATE EMAIL RESERVATION
    // ========================================

    public EmailReservation(
            User user,
            String email
    ) {

        if (user == null || user.getId() == null) {

            throw new IllegalArgumentException(
                "A valid customer is required."
            );
        }

        String normalizedEmail =
                User.normalizeEmail(email);

        if (normalizedEmail == null
                || normalizedEmail.isBlank()
                || normalizedEmail.length() > 254
                || !normalizedEmail.matches(
                    "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                )) {

            throw new IllegalArgumentException(
                "Invalid email address."
            );
        }

        this.user = user;

        this.email = normalizedEmail;

        this.reservationStatus =
                ReservationStatus.ACTIVE;

        this.reservedAt = LocalDateTime.now();

        this.retiredAt = null;
    }

    // ========================================
    // 10. ENTITY LIFECYCLE
    // ========================================

    @PrePersist
    protected void onCreate() {

        if (reservedAt == null) {

            reservedAt = LocalDateTime.now();
        }

        validateReservation();
    }

    @PreUpdate
    protected void onUpdate() {

        validateReservation();
    }

    // ========================================
    // 11. PREVENT ENTITY DELETION
    // ========================================

    @PreRemove
    protected void preventDeletion() {

        throw new IllegalStateException(
            "Permanent email reservations cannot be deleted."
        );
    }

    // ========================================
    // 12. SECURITY VALIDATION
    // ========================================

    private void validateReservation() {

        if (user == null || user.getId() == null) {

            throw new IllegalStateException(
                "Reservation customer is required."
            );
        }

        if (email == null
                || email.isBlank()
                || email.length() > 254) {

            throw new IllegalStateException(
                "Reservation email is invalid."
            );
        }

        if (!Objects.equals(
                email,
                User.normalizeEmail(email)
        )) {

            throw new IllegalStateException(
                "Reservation email must be normalized."
            );
        }

        if (reservationStatus == null) {

            throw new IllegalStateException(
                "Reservation status is required."
            );
        }

        if (reservedAt == null) {

            throw new IllegalStateException(
                "Reservation timestamp is required."
            );
        }

        if (reservationStatus ==
                ReservationStatus.ACTIVE
                && retiredAt != null) {

            throw new IllegalStateException(
                "Active reservation cannot have a retirement timestamp."
            );
        }

        if (reservationStatus ==
                ReservationStatus.RETIRED
                && retiredAt == null) {

            throw new IllegalStateException(
                "Retired reservation requires a retirement timestamp."
            );
        }

        if (retiredAt != null
                && retiredAt.isBefore(reservedAt)) {

            throw new IllegalStateException(
                "Invalid retirement timestamp."
            );
        }
    }

    // ========================================
    // 13. PERMANENTLY RETIRE EMAIL
    // ========================================

    public void retire() {

        if (reservationStatus !=
                ReservationStatus.ACTIVE) {

            throw new IllegalStateException(
                "Email reservation is not active."
            );
        }

        LocalDateTime now = LocalDateTime.now();

        if (reservedAt == null
                || now.isBefore(reservedAt)) {

            throw new IllegalStateException(
                "Invalid reservation timestamp."
            );
        }

        this.reservationStatus =
                ReservationStatus.RETIRED;

        this.retiredAt = now;
    }

    // ========================================
    // 14. RESERVATION STATUS CHECK
    // ========================================

    public boolean isActive() {

        return reservationStatus ==
                ReservationStatus.ACTIVE;
    }

    public boolean isRetired() {

        return reservationStatus ==
                ReservationStatus.RETIRED;
    }

    // ========================================
    // 15. CUSTOMER OWNERSHIP CHECK
    // ========================================

    public boolean belongsTo(Long customerId) {

        return customerId != null

                && user != null

                && customerId.equals(user.getId());
    }

    // ========================================
    // 16. GETTERS
    // ========================================

    public Long getId() {

        return id;
    }

    public String getEmail() {

        return email;
    }

    public User getUser() {

        return user;
    }

    public Long getUserId() {

        return user == null
                ? null
                : user.getId();
    }

    public ReservationStatus getReservationStatus() {

        return reservationStatus;
    }

    public LocalDateTime getReservedAt() {

        return reservedAt;
    }

    public LocalDateTime getRetiredAt() {

        return retiredAt;
    }

    public Long getActiveUserId() {

        return activeUserId;
    }

    // ========================================
    // 17. SECURE LOGGING
    // ========================================

    @Override
    public String toString() {

        return "EmailReservation{" +

                "id=" + id +

                ", reservationStatus=" +
                reservationStatus +

                ", email=[REDACTED]" +

                '}';
    }
}

// ============================================
// END OF NEXA BANK EMAIL RESERVATION ENTITY
// ============================================

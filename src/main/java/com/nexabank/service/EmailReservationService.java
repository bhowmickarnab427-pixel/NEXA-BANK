package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.EmailReservation;
import com.nexabank.model.EmailReservation.ReservationStatus;

import com.nexabank.repository.UserRepository;
import com.nexabank.repository.EmailReservationRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.Objects;

// ============================================
// NEXA BANK - PERMANENT EMAIL SECURITY SERVICE
// ============================================

@Service
public class EmailReservationService {

    // ========================================
    // 1. DEPENDENCIES
    // ========================================

    private final UserRepository userRepository;

    private final EmailReservationRepository
            reservationRepository;

    private final EmailOtpService emailOtpService;

    private final EntityManager entityManager;

    // ========================================
    // 2. CONSTRUCTOR
    // ========================================

    public EmailReservationService(

            UserRepository userRepository,

            EmailReservationRepository
                    reservationRepository,

            EmailOtpService emailOtpService,

            EntityManager entityManager

    ) {

        this.userRepository = userRepository;

        this.reservationRepository =
                reservationRepository;

        this.emailOtpService = emailOtpService;

        this.entityManager = entityManager;
    }

    // ========================================
    // 3. EMAIL NORMALIZATION AND VALIDATION
    // ========================================

    private String validateEmail(String email) {

        String normalizedEmail =
                User.normalizeEmail(email);

        if (normalizedEmail == null

                || normalizedEmail.isBlank()

                || normalizedEmail.length() > 254

                || !emailOtpService.isValidEmail(
                        normalizedEmail
                )) {

            throw new IllegalArgumentException(
                "Invalid email address."
            );
        }

        return normalizedEmail;
    }

    // ========================================
    // 4. LOCK CUSTOMER RECORD
    // ========================================

    private User lockCustomer(Long customerId) {

        if (customerId == null || customerId <= 0) {

            throw new IllegalArgumentException(
                "Invalid customer identity."
            );
        }

        User user = userRepository
                .findByIdForUpdate(customerId)
                .orElseThrow(() ->
                    new IllegalStateException(
                        "Customer unavailable."
                    )
                );

        entityManager.refresh(
                user,
                LockModeType.PESSIMISTIC_WRITE
        );

        return user;
    }

    // ========================================
    // 5. CHECK EMAIL AVAILABILITY
    // ========================================

    @Transactional(readOnly = true)
    public boolean isEmailAvailable(String email) {

        String normalizedEmail =
                validateEmail(email);

        return !reservationRepository
                    .existsByEmailIgnoreCase(
                        normalizedEmail
                    )

                && !userRepository
                    .existsByEmailIgnoreCase(
                        normalizedEmail
                    );
    }

    // ========================================
    // 6. CHECK RETIRED EMAIL
    // ========================================

    @Transactional(readOnly = true)
    public boolean isRetiredEmail(String email) {

        String normalizedEmail =
                validateEmail(email);

        return reservationRepository
                .findByEmailIgnoreCaseAndReservationStatus(

                    normalizedEmail,

                    ReservationStatus.RETIRED

                )
                .isPresent();
    }

    // ========================================
    // 7. CHECK ACTIVE EMAIL OWNERSHIP
    // ========================================

    @Transactional(readOnly = true)
    public boolean isActiveEmailOwner(

            Long customerId,

            String email

    ) {

        if (customerId == null || customerId <= 0) {

            return false;
        }

        String normalizedEmail =
                validateEmail(email);

        return reservationRepository
                .findByEmailIgnoreCaseAndReservationStatus(

                    normalizedEmail,

                    ReservationStatus.ACTIVE

                )
                .filter(reservation ->
                    reservation.belongsTo(customerId)
                )
                .isPresent();
    }

    // ========================================
    // 8. REQUIRE EMAIL AVAILABLE FOR REGISTRATION
    // ========================================

    @Transactional(
        propagation = Propagation.MANDATORY
    )
    public void requireAvailableForRegistration(
            String email
    ) {

        String normalizedEmail =
                validateEmail(email);

        if (reservationRepository
                .findByEmailForUpdate(
                    normalizedEmail
                )
                .isPresent()

                || userRepository
                    .existsByEmailIgnoreCase(
                        normalizedEmail
                    )) {

            throw new IllegalStateException(
                "Unable to register with this email address."
            );
        }
    }

    // ========================================
    // 9. RESERVE NEW CUSTOMER EMAIL
    // ========================================

    @Transactional(
        propagation = Propagation.MANDATORY
    )
    public EmailReservation reserveNewCustomerEmail(

            Long customerId,

            String email

    ) {

        String normalizedEmail =
                validateEmail(email);

        User user = lockCustomer(customerId);

        if (!Objects.equals(

                normalizedEmail,

                User.normalizeEmail(
                    user.getEmail()
                )

        )) {

            throw new IllegalStateException(
                "Customer email identity mismatch."
            );
        }

        if (!user.canLogin()) {

            throw new IllegalStateException(
                "Customer verification is incomplete."
            );
        }

        if (reservationRepository
                .findByEmailForUpdate(
                    normalizedEmail
                )
                .isPresent()) {

            throw new IllegalStateException(
                "Email address is already reserved."
            );
        }

        if (reservationRepository
                .findByUserIdAndStatusForUpdate(

                    customerId,

                    ReservationStatus.ACTIVE

                )
                .isPresent()) {

            throw new IllegalStateException(
                "Customer already has an active email reservation."
            );
        }

        EmailReservation reservation =
                new EmailReservation(
                    user,
                    normalizedEmail
                );

        return reservationRepository
                .saveAndFlush(reservation);
    }

    // ========================================
    // 10. VALIDATE ACTIVE EMAIL UNDER WRITE LOCK
    // ========================================

    @Transactional(
        propagation = Propagation.MANDATORY
    )
    public void requireActiveEmailOwnership(

            Long customerId,

            String email

    ) {

        String normalizedEmail =
                validateEmail(email);

        User user = lockCustomer(customerId);

        if (!Objects.equals(

                normalizedEmail,

                User.normalizeEmail(
                    user.getEmail()
                )

        )) {

            throw new IllegalStateException(
                "Customer email identity mismatch."
            );
        }

        if (!user.canLogin()) {

            throw new IllegalStateException(
                "Customer account is unavailable."
            );
        }

        EmailReservation reservation =
                reservationRepository
                    .findByUserIdAndStatusForUpdate(

                        customerId,

                        ReservationStatus.ACTIVE

                    )
                    .orElseThrow(() ->
                        new IllegalStateException(
                            "Active email reservation unavailable."
                        )
                    );

        entityManager.refresh(
                reservation,
                LockModeType.PESSIMISTIC_WRITE
        );

        if (!reservation.isActive()

                || !reservation.belongsTo(customerId)

                || !normalizedEmail.equals(
                        reservation.getEmail()
                )) {

            throw new IllegalStateException(
                "Email reservation verification failed."
            );
        }
    }

    // ========================================
    // 11. CHECK NEW EMAIL BEFORE OTP REQUEST
    // ========================================

    @Transactional(readOnly = true)
    public void validateNewEmailCandidate(

            String currentEmail,

            String newEmail

    ) {

        String normalizedCurrentEmail =
                validateEmail(currentEmail);

        String normalizedNewEmail =
                validateEmail(newEmail);

        if (normalizedCurrentEmail.equals(
                normalizedNewEmail
        )) {

            throw new IllegalArgumentException(
                "New email must be different from current email."
            );
        }

        if (reservationRepository
                .existsByEmailIgnoreCase(
                    normalizedNewEmail
                )

                || userRepository
                    .existsByEmailIgnoreCase(
                        normalizedNewEmail
                    )) {

            throw new IllegalStateException(
                "This email address is unavailable."
            );
        }
    }

}

// ============================================
// END OF NEXA BANK EMAIL SECURITY SERVICE
// ============================================

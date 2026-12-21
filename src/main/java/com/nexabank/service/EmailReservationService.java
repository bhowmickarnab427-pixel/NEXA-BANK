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

import org.springframework.security.access.AccessDeniedException;

import java.util.Objects;

// ============================================
// NEXA BANK - PERMANENT EMAIL SECURITY SERVICE
// EDUCATIONAL BANKING SIMULATION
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

    // ========================================
    // 12. ATOMIC VERIFIED EMAIL REPLACEMENT
    // ========================================
    //
    // INTERNAL SERVICE USE ONLY.
    //
    // The calling service MUST verify and consume
    // both current and new email OTP challenges.
    //
    // This method does not perform OTP verification.
    //
    // Never expose this method directly through
    // a REST controller.
    //
    // An existing database transaction is required.
    //
    // ========================================

    @Transactional(
        propagation = Propagation.MANDATORY,
        rollbackFor = Exception.class
    )
    User replaceVerifiedEmail(

            Long customerId,

            String expectedCurrentEmail,

            String verifiedNewEmail,

            long expectedSessionVersion

    ) {

        // ====================================
        // 12.1 VALIDATE CUSTOMER IDENTITY
        // ====================================

        if (customerId == null

                || customerId <= 0

                || expectedSessionVersion < 0) {

            throw new AccessDeniedException(
                "Invalid email change identity."
            );
        }

        // ====================================
        // 12.2 NORMALIZE EMAIL ADDRESSES
        // ====================================

        String currentEmail =
                validateEmail(
                    expectedCurrentEmail
                );

        String newEmail =
                validateEmail(
                    verifiedNewEmail
                );

        if (currentEmail.equals(newEmail)) {

            throw new IllegalArgumentException(
                "New email must be different from current email."
            );
        }

        // ====================================
        // 12.3 LOCK CUSTOMER RECORD
        // ====================================

        User user = lockCustomer(customerId);

        // ====================================
        // 12.4 VALIDATE CUSTOMER ACCOUNT
        // ====================================

        if (!user.canLogin()

                || !user.isEmailVerified()

                || user.getRole() != User.Role.USER) {

            throw new AccessDeniedException(
                "Customer account is unavailable."
            );
        }

        // ====================================
        // 12.5 VALIDATE SESSION VERSION
        // ====================================

        if (!user.matchesSessionVersion(
                expectedSessionVersion
        )) {

            throw new AccessDeniedException(
                "Email change session has expired."
            );
        }

        // ====================================
        // 12.6 VALIDATE CURRENT EMAIL IDENTITY
        // ====================================

        if (!Objects.equals(

                currentEmail,

                User.normalizeEmail(
                    user.getEmail()
                )

        )) {

            throw new AccessDeniedException(
                "Customer email identity has changed."
            );
        }

        // ====================================
        // 12.7 LOCK CURRENT EMAIL RESERVATION
        // ====================================

        EmailReservation currentReservation =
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

            currentReservation,

            LockModeType.PESSIMISTIC_WRITE
        );

        // ====================================
        // 12.8 VALIDATE RESERVATION OWNERSHIP
        // ====================================

        if (!currentReservation.isActive()

                || !currentReservation.belongsTo(
                        customerId
                )

                || !currentEmail.equals(
                        currentReservation.getEmail()
                )) {

            throw new AccessDeniedException(
                "Current email ownership verification failed."
            );
        }

        // ====================================
        // 12.9 CHECK NEW EMAIL RESERVATION
        // ====================================

        if (reservationRepository
                .findByEmailForUpdate(
                    newEmail
                )
                .isPresent()) {

            throw new IllegalArgumentException(
                "This email address is unavailable."
            );
        }

        // ====================================
        // 12.10 CHECK EXISTING CUSTOMER EMAIL
        // ====================================

        if (userRepository
                .existsByEmailIgnoreCase(
                    newEmail
                )) {

            throw new IllegalArgumentException(
                "This email address is unavailable."
            );
        }

        // ====================================
        // 12.11 CALCULATE NEXT SESSION VERSION
        // ====================================

        long nextSessionVersion =
                Math.incrementExact(
                    expectedSessionVersion
                );

        // ====================================
        // 12.12 PERMANENTLY RETIRE OLD EMAIL
        // ====================================

        currentReservation.retire();

        reservationRepository.saveAndFlush(
            currentReservation
        );

        // The old active reservation must be
        // flushed before inserting a new one.

        // ====================================
        // 12.13 UPDATE CUSTOMER EMAIL
        // ====================================

        // setEmail() automatically increments
        // the existing customer's session version
        // and resets email verification.

        user.setEmail(newEmail);

        // Both email OTP challenges must already
        // have been verified by the calling service.

        user.setEmailVerified(true);

        // ====================================
        // 12.14 VERIFY SESSION REVOCATION
        // ====================================

        if (!user.matchesSessionVersion(
                nextSessionVersion
        )) {

            throw new IllegalStateException(
                "Email change session revocation failed."
            );
        }

        // ====================================
        // 12.15 SAVE CUSTOMER RECORD
        // ====================================

        User updatedUser =
                userRepository.saveAndFlush(
                    user
                );

        // ====================================
        // 12.16 CREATE NEW ACTIVE RESERVATION
        // ====================================

        EmailReservation newReservation =
                new EmailReservation(

                    updatedUser,

                    newEmail
                );

        EmailReservation savedReservation =
                reservationRepository.saveAndFlush(
                    newReservation
                );

        // ====================================
        // 12.17 FINAL SECURITY VERIFICATION
        // ====================================

        if (!savedReservation.isActive()

                || !savedReservation.belongsTo(
                        customerId
                )

                || !newEmail.equals(
                        savedReservation.getEmail()
                )

                || !newEmail.equals(
                        updatedUser.getEmail()
                )

                || !updatedUser.isEmailVerified()

                || !updatedUser.canLogin()

                || !updatedUser.matchesSessionVersion(
                        nextSessionVersion
                )

                || !currentReservation.isRetired()) {

            throw new IllegalStateException(
                "Email replacement verification failed."
            );
        }

        // ====================================
        // 12.18 FLUSH ALL DATABASE CHANGES
        // ====================================

        entityManager.flush();

        // Transaction commit is managed by
        // the calling transactional service.

        return updatedUser;
    }

}

// ============================================
// END OF NEXA BANK EMAIL SECURITY SERVICE
// ============================================

package com.nexabank.event;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

// ============================================
// NEXA BANK - EMAIL CHANGED SECURITY EVENT
// EDUCATIONAL BANKING SIMULATION
// ============================================

public record EmailChangedEvent(

        Long customerId,

        String fullName,

        String oldEmail,

        String newEmail,

        long previousSessionVersion,

        long newSessionVersion,

        Instant changedAt

) {

    // ========================================
    // 1. VALIDATE IMMUTABLE EVENT DATA
    // ========================================

    public EmailChangedEvent {

        Objects.requireNonNull(customerId);
        Objects.requireNonNull(fullName);
        Objects.requireNonNull(oldEmail);
        Objects.requireNonNull(newEmail);
        Objects.requireNonNull(changedAt);

        // ====================================
        // VALIDATE CUSTOMER ID
        // ====================================

        if (customerId <= 0) {

            throw new IllegalArgumentException(
                "Invalid customer ID."
            );
        }

        // ====================================
        // VALIDATE CUSTOMER NAME
        // ====================================

        fullName = fullName.trim();

        if (fullName.length() < 2

                || fullName.length() > 100

                || fullName.codePoints()
                    .anyMatch(Character::isISOControl)) {

            throw new IllegalArgumentException(
                "Invalid customer name."
            );
        }

        // ====================================
        // VALIDATE EMAIL ADDRESSES
        // ====================================

        oldEmail = validateEmail(oldEmail);

        newEmail = validateEmail(newEmail);

        if (oldEmail.equals(newEmail)) {

            throw new IllegalArgumentException(
                "Old and new email must be different."
            );
        }

        // ====================================
        // VALIDATE SESSION REVOCATION
        // ====================================

        if (previousSessionVersion < 0

                || previousSessionVersion == Long.MAX_VALUE

                || newSessionVersion !=
                    previousSessionVersion + 1) {

            throw new IllegalArgumentException(
                "Invalid session security version."
            );
        }
    }

    // ========================================
    // 2. EMAIL VALIDATION
    // ========================================

    private static String validateEmail(String email) {

        if (email.codePoints()
                .anyMatch(Character::isISOControl)) {

            throw new IllegalArgumentException(
                "Invalid notification email."
            );
        }

        String normalizedEmail = email.trim()
                .toLowerCase(Locale.ROOT);

        if (normalizedEmail.isBlank()

                || normalizedEmail.length() > 254

                || !normalizedEmail.matches(
                    "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                )) {

            throw new IllegalArgumentException(
                "Invalid notification email."
            );
        }

        return normalizedEmail;
    }

    // ========================================
    // 3. MASK OLD EMAIL
    // ========================================

    public String maskedOldEmail() {

        return maskEmail(oldEmail);
    }

    // ========================================
    // 4. MASK NEW EMAIL
    // ========================================

    public String maskedNewEmail() {

        return maskEmail(newEmail);
    }

    // ========================================
    // 5. EMAIL MASKING
    // ========================================

    private static String maskEmail(String email) {

        int separator = email.indexOf('@');

        if (separator <= 0) {

            return "***";
        }

        return email.substring(0, 1)

                + "***"

                + email.substring(separator);
    }

    // ========================================
    // 6. PROTECT SENSITIVE EVENT DATA
    // ========================================

    @Override
    public String toString() {

        return "EmailChangedEvent[REDACTED]";
    }
}

// ============================================
// END OF NEXA BANK EMAIL CHANGED EVENT
// ============================================

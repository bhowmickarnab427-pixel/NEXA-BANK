package com.nexabank.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;

// ============================================
// NEXA BANK - SECURE USER ENTITY
// ============================================

@Entity
@Table(name = "users")
public class User {

    // ========================================
    // 1. USER ID
    // ========================================

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ========================================
    // 2. FULL NAME
    // ========================================

    @NotBlank(message = "Full name is required")
    @Size(min = 2, max = 100)
    @Column(
        name = "full_name",
        nullable = false,
        length = 100
    )
    private String fullName;

    // ========================================
    // 3. EMAIL ADDRESS
    // ========================================

    @NotBlank(message = "Email address is required")
    @Email(message = "Enter a valid email address")
    @Size(max = 254)
    @Column(
        name = "email",
        nullable = false,
        length = 254
    )
    private String email;

    // ========================================
    // 4. MOBILE NUMBER
    // ========================================

    @NotBlank(message = "Mobile number is required")
    @Pattern(
        regexp = "^\\+91[6-9][0-9]{9}$",
        message = "Enter a valid Indian mobile number"
    )
    @Column(
        name = "mobile",
        nullable = false,
        unique = true,
        length = 13
    )
    private String mobile;

    // ========================================
    // 5. VERIFICATION STATUS
    // ========================================

    @Column(
        name = "email_verified",
        nullable = false
    )
    private boolean emailVerified = false;

    @Column(
        name = "mobile_verified",
        nullable = false
    )
    private boolean mobileVerified = false;

    // ========================================
    // 6. USER ROLE
    // ========================================

    @Enumerated(EnumType.STRING)
    @Column(
        name = "role",
        nullable = false,
        length = 20
    )
    private Role role = Role.USER;

    // ========================================
    // 7. ACCOUNT STATUS
    // ========================================

    @Enumerated(EnumType.STRING)
    @Column(
        name = "account_status",
        nullable = false,
        length = 20
    )
    private AccountStatus accountStatus =
            AccountStatus.ACTIVE;

    // ========================================
    // 8. TERMS AND CONDITIONS
    // ========================================

    @Column(
        name = "terms_accepted",
        nullable = false
    )
    private boolean termsAccepted = false;

    // ========================================
    // 9. SESSION SECURITY VERSION
    // ========================================

    @PositiveOrZero
    @Column(
        name = "session_version",
        nullable = false
    )
    private long sessionVersion = 0L;

    // ========================================
    // 10. DATE AND TIME
    // ========================================

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime createdAt;

    @Column(
        name = "updated_at",
        nullable = false
    )
    private LocalDateTime updatedAt;

    @Column(name = "last_login")
    private LocalDateTime lastLogin;

    // ========================================
    // 11. ENUMS
    // ========================================

    public enum Role {
        USER,
        ADMIN
    }

    public enum AccountStatus {
        ACTIVE,
        INACTIVE,
        SUSPENDED,
        BLOCKED
    }

    // ========================================
    // 12. CONSTRUCTORS
    // ========================================

    public User() {
    }

    public User(
            String fullName,
            String email,
            String mobile
    ) {

        setFullName(fullName);
        setEmail(email);
        setMobile(mobile);
    }

    // ========================================
    // 13. ENTITY LIFECYCLE
    // ========================================

    @PrePersist
    protected void onCreate() {

        LocalDateTime now = LocalDateTime.now();

        this.createdAt = now;
        this.updatedAt = now;

        validateVerificationState();
    }

    @PreUpdate
    protected void onUpdate() {

        this.updatedAt = LocalDateTime.now();

        validateVerificationState();
    }

    // ========================================
    // 14. SECURITY STATE VALIDATION
    // ========================================

    private void validateVerificationState() {

        if (role == null) {

            throw new IllegalStateException(
                "User role is required."
            );
        }

        if (accountStatus == null) {

            throw new IllegalStateException(
                "Account status is required."
            );
        }

        if (sessionVersion < 0) {

            throw new IllegalStateException(
                "Invalid session security version."
            );
        }
    }

    // ========================================
    // 15. CUSTOMER ID
    // ========================================

    public Long getId() {

        return id;
    }

    // ========================================
    // 16. FULL NAME
    // ========================================

    public String getFullName() {

        return fullName;
    }

    public void setFullName(String fullName) {

        this.fullName = fullName == null

                ? null

                : fullName.trim();
    }

    // ========================================
    // 17. EMAIL ADDRESS
    // ========================================

    public String getEmail() {

        return email;
    }

    public void setEmail(String email) {

        String normalizedEmail =
                normalizeEmail(email);

        if (!Objects.equals(
                this.email,
                normalizedEmail
        )) {

            // Revoke existing sessions when an
            // existing customer's email changes.

            if (this.id != null) {

                incrementSessionVersion();
            }

            this.emailVerified = false;
        }

        this.email = normalizedEmail;
    }

    public static String normalizeEmail(
            String email
    ) {

        if (email == null) {

            return null;
        }

        return email.trim()
                .toLowerCase(Locale.ROOT);
    }

    // ========================================
    // 18. MOBILE NUMBER
    // ========================================

    public String getMobile() {

        return mobile;
    }

    public void setMobile(String mobile) {

        String normalizedMobile = mobile == null

                ? null

                : mobile.trim();

        if (normalizedMobile != null

                && normalizedMobile.matches(
                    "^[6-9][0-9]{9}$"
                )) {

            normalizedMobile =
                    "+91" + normalizedMobile;
        }

        if (!Objects.equals(
                this.mobile,
                normalizedMobile
        )) {

            this.mobileVerified = false;
        }

        this.mobile = normalizedMobile;
    }

    // ========================================
    // 19. EMAIL VERIFICATION
    // ========================================

    public boolean isEmailVerified() {

        return emailVerified;
    }

    public void setEmailVerified(
            boolean emailVerified
    ) {

        // Revoke existing sessions when email
        // verification is removed.

        if (this.id != null

                && this.emailVerified

                && !emailVerified) {

            incrementSessionVersion();
        }

        this.emailVerified = emailVerified;
    }

    // ========================================
    // 20. MOBILE VERIFICATION
    // ========================================

    public boolean isMobileVerified() {

        return mobileVerified;
    }

    public void setMobileVerified(
            boolean mobileVerified
    ) {

        this.mobileVerified = mobileVerified;
    }

    // ========================================
    // 21. USER ROLE
    // ========================================

    public Role getRole() {

        return role;
    }

    public void setRole(Role role) {

        if (role == null) {

            throw new IllegalArgumentException(
                "User role cannot be null."
            );
        }

        // Revoke existing sessions when
        // customer permissions change.

        if (this.id != null

                && this.role != role) {

            incrementSessionVersion();
        }

        this.role = role;
    }

    // ========================================
    // 22. ACCOUNT STATUS
    // ========================================

    public AccountStatus getAccountStatus() {

        return accountStatus;
    }

    public void setAccountStatus(
            AccountStatus accountStatus
    ) {

        if (accountStatus == null) {

            throw new IllegalArgumentException(
                "Account status cannot be null."
            );
        }

        // Revoke old sessions whenever the
        // customer's account status changes.

        if (this.id != null

                && this.accountStatus != accountStatus) {

            incrementSessionVersion();
        }

        this.accountStatus = accountStatus;
    }

    // ========================================
    // 23. TERMS AND CONDITIONS
    // ========================================

    public boolean isTermsAccepted() {

        return termsAccepted;
    }

    public void setTermsAccepted(
            boolean termsAccepted
    ) {

        if (this.id != null

                && this.termsAccepted

                && !termsAccepted) {

            incrementSessionVersion();
        }

        this.termsAccepted = termsAccepted;
    }

    // ========================================
    // 24. SESSION SECURITY
    // ========================================

    public long getSessionVersion() {

        return sessionVersion;
    }

    public void incrementSessionVersion() {

        if (sessionVersion < 0

                || sessionVersion == Long.MAX_VALUE) {

            throw new IllegalStateException(
                "Unable to update session security version."
            );
        }

        this.sessionVersion =
                Math.incrementExact(sessionVersion);
    }

    public boolean matchesSessionVersion(
            long authenticatedVersion
    ) {

        return authenticatedVersion >= 0

                && this.sessionVersion
                    == authenticatedVersion;
    }

    // ========================================
    // 25. DATE AND TIME
    // ========================================

    public LocalDateTime getCreatedAt() {

        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {

        return updatedAt;
    }

    public LocalDateTime getLastLogin() {

        return lastLogin;
    }

    public void setLastLogin(
            LocalDateTime lastLogin
    ) {

        this.lastLogin = lastLogin;
    }

    public void updateLastLogin() {

        this.lastLogin = LocalDateTime.now();
    }

    // ========================================
    // 26. ACCOUNT SECURITY
    // ========================================

    public boolean isAccountActive() {

        return accountStatus
                == AccountStatus.ACTIVE;
    }

    public boolean isFullyVerified() {

        return emailVerified
                && mobileVerified;
    }

    public boolean requiresEmailVerification() {

        return !emailVerified;
    }

    // ========================================
    // 27. EMAIL OTP LOGIN ELIGIBILITY
    // ========================================

    public boolean canLogin() {

        return emailVerified

                && termsAccepted

                && isAccountActive()

                && sessionVersion >= 0;
    }

    // ========================================
    // 28. ADMIN CHECK
    // ========================================

    public boolean isAdmin() {

        return role == Role.ADMIN;
    }

    // ========================================
    // 29. MASK MOBILE NUMBER
    // ========================================

    public String getMaskedMobile() {

        if (mobile == null

                || mobile.length() != 13) {

            return "Unavailable";
        }

        return "+91******"

                + mobile.substring(
                    mobile.length() - 4
                );
    }

    // ========================================
    // 30. MASK EMAIL ADDRESS
    // ========================================

    public String getMaskedEmail() {

        if (email == null) {

            return "Unavailable";
        }

        int separator = email.indexOf('@');

        if (separator <= 0) {

            return "Unavailable";
        }

        return email.substring(0, 1)

                + "***"

                + email.substring(separator);
    }

}

// ============================================
// END OF NEXA BANK SECURE USER ENTITY
// ============================================

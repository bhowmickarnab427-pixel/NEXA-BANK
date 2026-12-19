
package com.nexabank.model;

// ==========================================
// NEXA BANK - SECURE USER ENTITY
// ==========================================

import jakarta.persistence.*;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;
import java.util.Locale;

@Entity
@Table(name = "users")
public class User {

    // ======================================
    // USER ID
    // ======================================

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ======================================
    // FULL NAME
    // ======================================

    @NotBlank(message = "Full name is required")

    @Size(
        min = 2,
        max = 100,
        message = "Full name must contain 2 to 100 characters"
    )

    @Column(
        name = "full_name",
        nullable = false,
        length = 100
    )

    private String fullName;

    // ======================================
    // EMAIL ADDRESS
    // ======================================

    @NotBlank(message = "Email address is required")

    @Email(message = "Enter a valid email address")

    @Size(max = 254)

    @Column(
        name = "email",
        nullable = false,
        length = 254
    )

    private String email;

    // ======================================
    // MOBILE NUMBER
    // ======================================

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

    // ======================================
    // EMAIL VERIFICATION STATUS
    // ======================================

    @Column(
        name = "email_verified",
        nullable = false
    )

    private boolean emailVerified = false;

    // ======================================
    // MOBILE VERIFICATION STATUS
    // ======================================

    @Column(
        name = "mobile_verified",
        nullable = false
    )

    private boolean mobileVerified = false;

    // ======================================
    // USER ROLE
    // ======================================

    @Enumerated(EnumType.STRING)

    @Column(
        name = "role",
        nullable = false,
        length = 20
    )

    private Role role = Role.USER;

    // ======================================
    // ACCOUNT STATUS
    // ======================================

    @Enumerated(EnumType.STRING)

    @Column(
        name = "account_status",
        nullable = false,
        length = 20
    )

    private AccountStatus accountStatus =
        AccountStatus.ACTIVE;

    // ======================================
    // TERMS AND CONDITIONS
    // ======================================

    @Column(
        name = "terms_accepted",
        nullable = false
    )

    private boolean termsAccepted = false;

    // ======================================
    // ACCOUNT CREATION TIME
    // ======================================

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )

    private LocalDateTime createdAt;

    // ======================================
    // LAST UPDATE TIME
    // ======================================

    @Column(
        name = "updated_at",
        nullable = false
    )

    private LocalDateTime updatedAt;

    // ======================================
    // LAST LOGIN TIME
    // ======================================

    @Column(name = "last_login")

    private LocalDateTime lastLogin;

    // ======================================
    // USER ROLE ENUM
    // ======================================

    public enum Role {

        USER,

        ADMIN

    }

    // ======================================
    // ACCOUNT STATUS ENUM
    // ======================================

    public enum AccountStatus {

        ACTIVE,

        INACTIVE,

        SUSPENDED,

        BLOCKED

    }

    // ======================================
    // DEFAULT CONSTRUCTOR
    // ======================================

    public User() {

    }

    // ======================================
    // PARAMETERIZED CONSTRUCTOR
    // ======================================

    public User(
        String fullName,
        String email,
        String mobile
    ) {

        setFullName(fullName);

        setEmail(email);

        setMobile(mobile);

        this.role = Role.USER;

        this.accountStatus =
            AccountStatus.ACTIVE;

        this.emailVerified = false;

        this.mobileVerified = false;

        this.termsAccepted = false;

    }

    // ======================================
    // ENTITY LIFECYCLE - BEFORE INSERT
    // ======================================

    @PrePersist
    protected void onCreate() {

        LocalDateTime now =
            LocalDateTime.now();

        this.createdAt = now;

        this.updatedAt = now;

        validateVerificationState();

    }

    // ======================================
    // ENTITY LIFECYCLE - BEFORE UPDATE
    // ======================================

    @PreUpdate
    protected void onUpdate() {

        this.updatedAt =
            LocalDateTime.now();

        validateVerificationState();

    }

    // ======================================
    // VALIDATE ACCOUNT VERIFICATION STATE
    // ======================================

    private void validateVerificationState() {

        if (emailVerified && !mobileVerified) {

            throw new IllegalStateException(

                "Mobile verification must be completed before email verification."

            );

        }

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

    }

    // ======================================
    // ID GETTER
    // ======================================

    public Long getId() {

        return id;

    }

    // ======================================
    // FULL NAME GETTER AND SETTER
    // ======================================

    public String getFullName() {

        return fullName;

    }

    public void setFullName(String fullName) {

        this.fullName = fullName == null

            ? null

            : fullName.trim();

    }

    // ======================================
    // EMAIL GETTER AND SETTER
    // ======================================

    public String getEmail() {

        return email;

    }

    public void setEmail(String email) {

        String normalizedEmail = email == null

            ? null

            : email.trim();

        // Normalize only the email domain.

        if (normalizedEmail != null) {

            int separator =
                normalizedEmail.lastIndexOf('@');

            if (separator > 0) {

                normalizedEmail =

                    normalizedEmail.substring(
                        0,
                        separator + 1
                    )

                    +

                    normalizedEmail.substring(
                        separator + 1
                    ).toLowerCase(Locale.ROOT);

            }

        }

        // Changing email invalidates verification.

        if (
            this.email != null &&
            !this.email.equals(normalizedEmail)
        ) {

            this.emailVerified = false;

        }

        this.email = normalizedEmail;

    }

    // ======================================
    // MOBILE GETTER AND SETTER
    // ======================================

    public String getMobile() {

        return mobile;

    }

    public void setMobile(String mobile) {

        String normalizedMobile = mobile == null

            ? null

            : mobile.trim();

        if (
            normalizedMobile != null &&
            normalizedMobile.matches(
                "^[6-9][0-9]{9}$"
            )
        ) {

            normalizedMobile =
                "+91" + normalizedMobile;

        }

        // Changing mobile invalidates verification.

        if (
            this.mobile != null &&
            !this.mobile.equals(normalizedMobile)
        ) {

            this.mobileVerified = false;

            this.emailVerified = false;

        }

        this.mobile = normalizedMobile;

    }

    // ======================================
    // EMAIL VERIFICATION GETTER AND SETTER
    // ======================================

    public boolean isEmailVerified() {

        return emailVerified;

    }

    public void setEmailVerified(
        boolean emailVerified
    ) {

        if (emailVerified && !mobileVerified) {

            throw new IllegalStateException(

                "Mobile number must be verified first."

            );

        }

        this.emailVerified = emailVerified;

    }

    // ======================================
    // MOBILE VERIFICATION GETTER AND SETTER
    // ======================================

    public boolean isMobileVerified() {

        return mobileVerified;

    }

    public void setMobileVerified(
        boolean mobileVerified
    ) {

        this.mobileVerified = mobileVerified;

        if (!mobileVerified) {

            this.emailVerified = false;

        }

    }

    // ======================================
    // ROLE GETTER AND SETTER
    // ======================================

    public Role getRole() {

        return role;

    }

    public void setRole(Role role) {

        if (role == null) {

            throw new IllegalArgumentException(

                "User role cannot be null."

            );

        }

        this.role = role;

    }

    // ======================================
    // ACCOUNT STATUS GETTER AND SETTER
    // ======================================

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

        this.accountStatus = accountStatus;

    }

    // ======================================
    // TERMS ACCEPTANCE GETTER AND SETTER
    // ======================================

    public boolean isTermsAccepted() {

        return termsAccepted;

    }

    public void setTermsAccepted(
        boolean termsAccepted
    ) {

        this.termsAccepted = termsAccepted;

    }

    // ======================================
    // DATE AND TIME GETTERS
    // ======================================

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

    // ======================================
    // CHECK ACTIVE ACCOUNT
    // ======================================

    public boolean isAccountActive() {

        return accountStatus ==
            AccountStatus.ACTIVE;

    }

    // ======================================
    // CHECK COMPLETE VERIFICATION
    // ======================================

    public boolean isFullyVerified() {

        return mobileVerified &&
               emailVerified;

    }

    // ======================================
    // CHECK EMAIL VERIFICATION REQUIREMENT
    // ======================================

    public boolean requiresEmailVerification() {

        return mobileVerified &&
               !emailVerified;

    }

    // ======================================
    // CHECK LOGIN ELIGIBILITY
    // ======================================

    public boolean canLogin() {

        return mobileVerified &&

               emailVerified &&

               termsAccepted &&

               isAccountActive();

    }

    // ======================================
    // UPDATE LAST LOGIN TIME
    // ======================================

    public void updateLastLogin() {

        this.lastLogin =
            LocalDateTime.now();

    }

    // ======================================
    // CHECK ADMIN ROLE
    // ======================================

    public boolean isAdmin() {

        return role == Role.ADMIN;

    }

    // ======================================
    // MASK MOBILE NUMBER
    // ======================================

    public String getMaskedMobile() {

        if (mobile == null || mobile.length() != 13) {

            return "Unavailable";

        }

        return "+91******" +

            mobile.substring(
                mobile.length() - 4
            );

    }

    // ======================================
    // MASK EMAIL ADDRESS
    // ======================================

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

// ==========================================
// END OF NEXA BANK USER ENTITY
// ==========================================

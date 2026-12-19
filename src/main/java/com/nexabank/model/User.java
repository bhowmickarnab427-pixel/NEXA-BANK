
package com.nexabank.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;

@Entity
@Table(name = "users")
public class User {

    // USER ID

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // FULL NAME

    @NotBlank(message = "Full name is required")
    @Size(min = 2, max = 100)
    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    // EMAIL ADDRESS

    @NotBlank(message = "Email address is required")
    @Email(message = "Enter a valid email address")
    @Size(max = 254)
    @Column(name = "email", nullable = false, length = 254)
    private String email;

    // MOBILE NUMBER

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

    // VERIFICATION STATUS

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified = false;

    @Column(name = "mobile_verified", nullable = false)
    private boolean mobileVerified = false;

    // USER ROLE

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private Role role = Role.USER;

    // ACCOUNT STATUS

    @Enumerated(EnumType.STRING)
    @Column(
        name = "account_status",
        nullable = false,
        length = 20
    )
    private AccountStatus accountStatus =
            AccountStatus.ACTIVE;

    // TERMS AND CONDITIONS

    @Column(name = "terms_accepted", nullable = false)
    private boolean termsAccepted = false;

    // DATE AND TIME

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "last_login")
    private LocalDateTime lastLogin;

    // ENUMS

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

    // CONSTRUCTORS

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

    // ENTITY LIFECYCLE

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
    }

    // ID

    public Long getId() {
        return id;
    }

    // FULL NAME

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {

        this.fullName = fullName == null
                ? null
                : fullName.trim();
    }

    // EMAIL ADDRESS

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {

        String normalizedEmail = normalizeEmail(email);

        if (!Objects.equals(this.email, normalizedEmail)) {
            this.emailVerified = false;
        }

        this.email = normalizedEmail;
    }

    public static String normalizeEmail(String email) {

        if (email == null) {
            return null;
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }

    // MOBILE NUMBER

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

            normalizedMobile = "+91" + normalizedMobile;
        }

        if (!Objects.equals(this.mobile, normalizedMobile)) {
            this.mobileVerified = false;
        }

        this.mobile = normalizedMobile;
    }

    // EMAIL VERIFICATION

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public void setEmailVerified(boolean emailVerified) {
        this.emailVerified = emailVerified;
    }

    // MOBILE VERIFICATION

    public boolean isMobileVerified() {
        return mobileVerified;
    }

    public void setMobileVerified(boolean mobileVerified) {
        this.mobileVerified = mobileVerified;
    }

    // USER ROLE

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

    // ACCOUNT STATUS

    public AccountStatus getAccountStatus() {
        return accountStatus;
    }

    public void setAccountStatus(AccountStatus accountStatus) {

        if (accountStatus == null) {
            throw new IllegalArgumentException(
                    "Account status cannot be null."
            );
        }

        this.accountStatus = accountStatus;
    }

    // TERMS AND CONDITIONS

    public boolean isTermsAccepted() {
        return termsAccepted;
    }

    public void setTermsAccepted(boolean termsAccepted) {
        this.termsAccepted = termsAccepted;
    }

    // DATE AND TIME

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public LocalDateTime getLastLogin() {
        return lastLogin;
    }

    public void setLastLogin(LocalDateTime lastLogin) {
        this.lastLogin = lastLogin;
    }

    public void updateLastLogin() {
        this.lastLogin = LocalDateTime.now();
    }

    // ACCOUNT SECURITY

    public boolean isAccountActive() {
        return accountStatus == AccountStatus.ACTIVE;
    }

    public boolean isFullyVerified() {
        return emailVerified && mobileVerified;
    }

    public boolean requiresEmailVerification() {
        return !emailVerified;
    }

    // EMAIL OTP LOGIN ELIGIBILITY

    public boolean canLogin() {

        return emailVerified
                && termsAccepted
                && isAccountActive();
    }

    // ADMIN CHECK

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    // MASK MOBILE NUMBER

    public String getMaskedMobile() {

        if (mobile == null || mobile.length() != 13) {
            return "Unavailable";
        }

        return "+91******"
                + mobile.substring(mobile.length() - 4);
    }

    // MASK EMAIL ADDRESS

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

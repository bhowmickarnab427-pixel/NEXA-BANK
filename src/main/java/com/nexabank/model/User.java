
package com.nexabank.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

// ==========================================
// NEXA BANK - USER ENTITY
// ==========================================

@Entity
@Table(name = "users")
public class User {

    // User ID

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Full Name

    @NotBlank
    @Size(min = 2, max = 100)
    @Column(name = "full_name",
            nullable = false,
            length = 100)
    private String fullName;

    // Email Address

    @NotBlank
    @Email
    @Size(max = 254)
    @Column(name = "email",
            nullable = false,
            length = 254)
    private String email;

    // Mobile Number

    @NotBlank
    @Pattern(regexp = "^\\+91[6-9][0-9]{9}$")
    @Column(name = "mobile",
            nullable = false,
            unique = true,
            length = 13)
    private String mobile;

    // Mobile Verification Status

    @Column(name = "mobile_verified",
            nullable = false)
    private boolean mobileVerified = false;

    // User Role

    @Enumerated(EnumType.STRING)
    @Column(name = "role",
            nullable = false,
            length = 20)
    private Role role = Role.USER;

    // Account Status

    @Enumerated(EnumType.STRING)
    @Column(name = "account_status",
            nullable = false,
            length = 20)
    private AccountStatus accountStatus =
            AccountStatus.ACTIVE;

    // Terms Acceptance

    @Column(name = "terms_accepted",
            nullable = false)
    private boolean termsAccepted = false;

    // Account Creation Date

    @Column(name = "created_at",
            nullable = false,
            updatable = false)
    private LocalDateTime createdAt;

    // Last Updated Date

    @Column(name = "updated_at",
            nullable = false)
    private LocalDateTime updatedAt;

    // Last Login Date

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

    public User(String fullName,
                String email,
                String mobile) {

        this.fullName = fullName;
        this.email = email;
        this.mobile = mobile;

    }

    // ======================================
    // AUTOMATIC DATE MANAGEMENT
    // ======================================

    @PrePersist
    protected void onCreate() {

        LocalDateTime now = LocalDateTime.now();

        this.createdAt = now;
        this.updatedAt = now;

    }

    @PreUpdate
    protected void onUpdate() {

        this.updatedAt = LocalDateTime.now();

    }

    // ======================================
    // GETTERS AND SETTERS
    // ======================================

    public Long getId() {

        return id;

    }

    public String getFullName() {

        return fullName;

    }

    public void setFullName(String fullName) {

        this.fullName = fullName;

    }

    public String getEmail() {

        return email;

    }

    public void setEmail(String email) {

        this.email = email;

    }

    public String getMobile() {

        return mobile;

    }

    public void setMobile(String mobile) {

        this.mobile = mobile;

    }

    public boolean isMobileVerified() {

        return mobileVerified;

    }

    public void setMobileVerified(
            boolean mobileVerified) {

        this.mobileVerified = mobileVerified;

    }

    public Role getRole() {

        return role;

    }

    public void setRole(Role role) {

        this.role = role;

    }

    public AccountStatus getAccountStatus() {

        return accountStatus;

    }

    public void setAccountStatus(
            AccountStatus accountStatus) {

        this.accountStatus = accountStatus;

    }

    public boolean isTermsAccepted() {

        return termsAccepted;

    }

    public void setTermsAccepted(
            boolean termsAccepted) {

        this.termsAccepted = termsAccepted;

    }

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
            LocalDateTime lastLogin) {

        this.lastLogin = lastLogin;

    }

    // ======================================
    // ACCOUNT STATUS CHECK
    // ======================================

    public boolean isAccountActive() {

        return accountStatus == AccountStatus.ACTIVE;

    }

    // ======================================
    // UPDATE LAST LOGIN TIME
    // ======================================

    public void updateLastLogin() {

        this.lastLogin = LocalDateTime.now();

    }

    // ======================================
    // CHECK LOGIN ELIGIBILITY
    // ======================================

    public boolean canLogin() {

        return mobileVerified
                && termsAccepted
                && isAccountActive();

    }

}


package com.nexabank.model;

// ==========================================
// NEXA BANK - EMAIL VERIFICATION TOKEN ENTITY
// ==========================================

import jakarta.persistence.*;
import jakarta.validation.constraints.*;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

@Entity
@Table(name = "email_verification_tokens")
public class EmailVerificationToken {

    // ======================================
    // TOKEN CONFIGURATION
    // ======================================

    public static final int TOKEN_EXPIRY_MINUTES = 15;

    // ======================================
    // TOKEN ID
    // ======================================

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ======================================
    // USER RELATIONSHIP
    // ======================================

    @JsonIgnore
    @NotNull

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

    // ======================================
    // EMAIL ADDRESS
    // ======================================

    @JsonIgnore
    @NotBlank
    @Email
    @Size(max = 254)

    @Column(
        name = "email",
        nullable = false,
        updatable = false,
        length = 254
    )

    private String email;

    // ======================================
    // SHA-256 TOKEN HASH
    // ======================================

    @JsonIgnore
    @NotBlank

    @Pattern(
        regexp = "^[0-9a-f]{64}$",
        message = "Invalid SHA-256 token hash"
    )

    @Column(
        name = "token_hash",
        nullable = false,
        unique = true,
        updatable = false,
        length = 64,
        columnDefinition = "CHAR(64)"
    )

    private String tokenHash;

    // ======================================
    // TOKEN CREATION TIME
    // ======================================

    @NotNull

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )

    private LocalDateTime createdAt;

    // ======================================
    // TOKEN EXPIRATION TIME
    // ======================================

    @NotNull

    @Column(
        name = "expires_at",
        nullable = false,
        updatable = false
    )

    private LocalDateTime expiresAt;

    // ======================================
    // TOKEN USED STATUS
    // ======================================

    @Column(
        name = "used",
        nullable = false
    )

    private boolean used = false;

    // ======================================
    // TOKEN USED TIMESTAMP
    // ======================================

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    // ======================================
    // TOKEN REVOKED STATUS
    // ======================================

    @Column(
        name = "revoked",
        nullable = false
    )

    private boolean revoked = false;

    // ======================================
    // TOKEN REVOCATION TIMESTAMP
    // ======================================

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    // ======================================
    // TOKEN STATUS ENUM
    // ======================================

    public enum TokenStatus {

        ACTIVE,

        EXPIRED,

        USED,

        REVOKED

    }

    // ======================================
    // DEFAULT JPA CONSTRUCTOR
    // ======================================

    protected EmailVerificationToken() {

    }

    // ======================================
    // PARAMETERIZED CONSTRUCTOR
    // ======================================

    public EmailVerificationToken(
        User user,
        String tokenHash
    ) {

        if (user == null || user.getId() == null) {

            throw new IllegalArgumentException(
                "A persisted user is required."
            );

        }

        if (!user.isMobileVerified()) {

            throw new IllegalStateException(
                "Mobile verification is required."
            );

        }

        if (!user.isAccountActive()) {

            throw new IllegalStateException(
                "User account is not active."
            );

        }

        if (user.isEmailVerified()) {

            throw new IllegalStateException(
                "Email is already verified."
            );

        }

        if (
            user.getEmail() == null ||
            user.getEmail().isBlank()
        ) {

            throw new IllegalArgumentException(
                "User email is required."
            );

        }

        validateTokenHash(tokenHash);

        this.user = user;

        this.email = user.getEmail();

        this.tokenHash = tokenHash;

        this.createdAt = currentUtcTime();

        this.expiresAt = this.createdAt.plusMinutes(
            TOKEN_EXPIRY_MINUTES
        );

        this.used = false;

        this.revoked = false;

        this.usedAt = null;

        this.revokedAt = null;

    }

    // ======================================
    // CURRENT UTC TIME
    // ======================================

    private static LocalDateTime currentUtcTime() {

        LocalDateTime now =
            LocalDateTime.now(ZoneOffset.UTC);

        // Match MySQL DATETIME(6) precision.

        return now.withNano(
            (now.getNano() / 1000) * 1000
        );

    }

    // ======================================
    // SHA-256 HASH VALIDATION
    // ======================================

    private static void validateTokenHash(
        String tokenHash
    ) {

        if (
            tokenHash == null ||
            !tokenHash.matches("^[0-9a-f]{64}$")
        ) {

            throw new IllegalArgumentException(
                "Invalid SHA-256 token hash."
            );

        }

    }

    // ======================================
    // ENTITY LIFECYCLE - BEFORE INSERT
    // ======================================

    @PrePersist
    protected void onCreate() {

        validateLifecycle();

    }

    // ======================================
    // ENTITY LIFECYCLE - BEFORE UPDATE
    // ======================================

    @PreUpdate
    protected void onUpdate() {

        validateLifecycle();

    }

    // ======================================
    // TOKEN LIFECYCLE VALIDATION
    // ======================================

    private void validateLifecycle() {

        validateTokenHash(tokenHash);

        if (user == null) {

            throw new IllegalStateException(
                "Token user is required."
            );

        }

        if (email == null || email.isBlank()) {

            throw new IllegalStateException(
                "Token email is required."
            );

        }

        if (
            createdAt == null ||
            expiresAt == null
        ) {

            throw new IllegalStateException(
                "Token timestamps are required."
            );

        }

        if (!expiresAt.isAfter(createdAt)) {

            throw new IllegalStateException(
                "Invalid token expiration time."
            );

        }

        if (used && revoked) {

            throw new IllegalStateException(
                "Token cannot be both used and revoked."
            );

        }

        if (used != (usedAt != null)) {

            throw new IllegalStateException(
                "Invalid token used timestamp."
            );

        }

        if (revoked != (revokedAt != null)) {

            throw new IllegalStateException(
                "Invalid token revocation timestamp."
            );

        }

        if (
            usedAt != null &&
            (
                usedAt.isBefore(createdAt) ||
                !usedAt.isBefore(expiresAt)
            )
        ) {

            throw new IllegalStateException(
                "Invalid token usage time."
            );

        }

        if (
            revokedAt != null &&
            revokedAt.isBefore(createdAt)
        ) {

            throw new IllegalStateException(
                "Invalid token revocation time."
            );

        }

    }

    // ======================================
    // CHECK TOKEN EXPIRATION
    // ======================================

    @Transient
    @JsonIgnore
    public boolean isExpired() {

        return expiresAt == null ||

            !currentUtcTime().isBefore(expiresAt);

    }

    // ======================================
    // CHECK ACTIVE TOKEN
    // ======================================

    @Transient
    @JsonIgnore
    public boolean isActive() {

        return !used &&

               !revoked &&

               !isExpired();

    }

    // ======================================
    // CHECK EMAIL OWNERSHIP
    // ======================================

    @Transient
    @JsonIgnore
    public boolean matchesCurrentEmail() {

        return user != null &&

            Objects.equals(
                email,
                user.getEmail()
            );

    }

    // ======================================
    // CHECK USER ELIGIBILITY
    // ======================================

    @Transient
    @JsonIgnore
    public boolean isUserEligible() {

        return user != null &&

               user.isAccountActive() &&

               user.isMobileVerified() &&

               !user.isEmailVerified() &&

               user.isTermsAccepted() &&

               matchesCurrentEmail();

    }

    // ======================================
    // CHECK TOKEN USABILITY
    // ======================================

    @Transient
    @JsonIgnore
    public boolean canBeUsed() {

        return isActive() &&

               isUserEligible();

    }

    // ======================================
    // MARK TOKEN AS USED
    // ======================================

    public void markAsUsed() {

        LocalDateTime now =
            currentUtcTime();

        if (used) {

            throw new IllegalStateException(
                "Token has already been used."
            );

        }

        if (revoked) {

            throw new IllegalStateException(
                "Token has been revoked."
            );

        }

        if (
            expiresAt == null ||
            !now.isBefore(expiresAt)
        ) {

            throw new IllegalStateException(
                "Token has expired."
            );

        }

        if (!isUserEligible()) {

            throw new IllegalStateException(
                "User is not eligible for verification."
            );

        }

        this.used = true;

        this.usedAt = now;

        validateLifecycle();

    }

    // ======================================
    // REVOKE TOKEN
    // ======================================

    public void revoke() {

        if (used) {

            throw new IllegalStateException(
                "A used token cannot be revoked."
            );

        }

        if (revoked) {

            return;

        }

        this.revoked = true;

        this.revokedAt = currentUtcTime();

        validateLifecycle();

    }

    // ======================================
    // GET TOKEN STATUS
    // ======================================

    @Transient
    @JsonIgnore
    public TokenStatus getStatus() {

        if (used) {

            return TokenStatus.USED;

        }

        if (revoked) {

            return TokenStatus.REVOKED;

        }

        if (isExpired()) {

            return TokenStatus.EXPIRED;

        }

        return TokenStatus.ACTIVE;

    }

    // ======================================
    // ID GETTER
    // ======================================

    public Long getId() {

        return id;

    }

    // ======================================
    // USER GETTER
    // ======================================

    @JsonIgnore
    public User getUser() {

        return user;

    }

    // ======================================
    // EMAIL GETTER
    // ======================================

    @JsonIgnore
    public String getEmail() {

        return email;

    }

    // ======================================
    // TOKEN HASH GETTER
    // ======================================

    @JsonIgnore
    public String getTokenHash() {

        return tokenHash;

    }

    // ======================================
    // CREATED TIME GETTER
    // ======================================

    public LocalDateTime getCreatedAt() {

        return createdAt;

    }

    // ======================================
    // EXPIRATION TIME GETTER
    // ======================================

    public LocalDateTime getExpiresAt() {

        return expiresAt;

    }

    // ======================================
    // USED STATUS GETTER
    // ======================================

    public boolean isUsed() {

        return used;

    }

    // ======================================
    // USED TIME GETTER
    // ======================================

    public LocalDateTime getUsedAt() {

        return usedAt;

    }

    // ======================================
    // REVOKED STATUS GETTER
    // ======================================

    public boolean isRevoked() {

        return revoked;

    }

    // ======================================
    // REVOKED TIME GETTER
    // ======================================

    public LocalDateTime getRevokedAt() {

        return revokedAt;

    }

    // ======================================
    // SAFE STRING REPRESENTATION
    // ======================================

    @Override
    public String toString() {

        return "EmailVerificationToken{" +

            "id=" + id +

            ", status=" + getStatus() +

            ", createdAt=" + createdAt +

            ", expiresAt=" + expiresAt +

            '}';

    }

}

// ==========================================
// END OF EMAIL VERIFICATION TOKEN ENTITY
// ==========================================

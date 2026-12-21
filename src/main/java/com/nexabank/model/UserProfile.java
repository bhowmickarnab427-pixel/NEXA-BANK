package com.nexabank.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

// ============================================
// NEXA BANK - USER PROFILE ENTITY
// ============================================

@Entity
@Table(name = "user_profiles")
public class UserProfile {

    // ========================================
    // 1. USER ID AND RELATIONSHIP
    // ========================================

    @Id
    @Column(name = "user_id")
    private Long userId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    // ========================================
    // 2. PERSONAL INFORMATION
    // ========================================

    @Past
    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Size(max = 20)
    @Column(name = "gender", length = 20)
    private String gender;

    @Size(max = 100)
    @Column(name = "occupation", length = 100)
    private String occupation;

    // ========================================
    // 3. ADDRESS INFORMATION
    // ========================================

    @Size(max = 500)
    @Column(name = "address", length = 500)
    private String address;

    @Size(max = 100)
    @Column(name = "city", length = 100)
    private String city;

    @Size(max = 100)
    @Column(name = "state", length = 100)
    private String state;

    @Size(max = 10)
    @Column(name = "pin_code", length = 10)
    private String pinCode;

    @Size(max = 100)
    @Column(name = "country", length = 100)
    private String country = "India";

    // ========================================
    // 4. PROFILE PHOTO
    // ========================================

    @Size(max = 255)
    @Column(name = "profile_photo", length = 255)
    private String profilePhoto;

    // ========================================
    // 5. DATE AND TIME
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

    // ========================================
    // PROFILE VERSION - OPTIMISTIC LOCKING
    // ========================================

    @Version
    @Column(name = "profile_version", nullable = false)
    private Long profileVersion;

    // ========================================
    // 6. CONSTRUCTORS
    // ========================================

    public UserProfile() {
    }

    public UserProfile(User user) {

        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException(
                "A valid existing user is required."
            );
        }

        this.user = user;
        this.country = "India";
    }

    // ========================================
    // 7. ENTITY LIFECYCLE
    // ========================================

    @PrePersist
    protected void onCreate() {

        LocalDateTime now = LocalDateTime.now();

        this.createdAt = now;
        this.updatedAt = now;

        validateProfile();
    }

    @PreUpdate
    protected void onUpdate() {

        this.updatedAt = LocalDateTime.now();

        validateProfile();
    }

    // ========================================
    // 8. PROFILE VALIDATION
    // ========================================

    private void validateProfile() {

        if (user == null || user.getId() == null) {
            throw new IllegalStateException(
                "Profile must belong to an existing user."
            );
        }

        if (dateOfBirth != null &&
            !dateOfBirth.isBefore(LocalDate.now())) {

            throw new IllegalArgumentException(
                "Date of birth must be in the past."
            );
        }

        if ("India".equalsIgnoreCase(country)
                && pinCode != null
                && !pinCode.matches("^[1-9][0-9]{5}$")) {

            throw new IllegalArgumentException(
                "Enter a valid Indian PIN code."
            );
        }
    }

    // ========================================
    // 9. USER INFORMATION
    // ========================================

    public Long getUserId() {
        return userId;
    }

    public User getUser() {
        return user;
    }

    // ========================================
    // 10. DATE OF BIRTH
    // ========================================

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public void setDateOfBirth(LocalDate dateOfBirth) {

        if (dateOfBirth != null &&
            !dateOfBirth.isBefore(LocalDate.now())) {

            throw new IllegalArgumentException(
                "Invalid date of birth."
            );
        }

        this.dateOfBirth = dateOfBirth;
    }

    // ========================================
    // 11. GENDER
    // ========================================

    public String getGender() {
        return gender;
    }

    public void setGender(String gender) {
        this.gender = normalize(gender);
    }

    // ========================================
    // 12. OCCUPATION
    // ========================================

    public String getOccupation() {
        return occupation;
    }

    public void setOccupation(String occupation) {
        this.occupation = normalize(occupation);
    }

    // ========================================
    // 13. ADDRESS
    // ========================================

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = normalize(address);
    }

    // ========================================
    // 14. CITY
    // ========================================

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = normalize(city);
    }

    // ========================================
    // 15. STATE
    // ========================================

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = normalize(state);
    }

    // ========================================
    // 16. PIN CODE
    // ========================================

    public String getPinCode() {
        return pinCode;
    }

    public void setPinCode(String pinCode) {
        this.pinCode = normalize(pinCode);
    }

    // ========================================
    // 17. COUNTRY
    // ========================================

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = normalize(country);
    }

    // ========================================
    // 18. PROFILE PHOTO
    // ========================================

    public String getProfilePhoto() {
        return profilePhoto;
    }

    public void setProfilePhoto(String profilePhoto) {
        this.profilePhoto = normalize(profilePhoto);
    }

    // ========================================
    // 19. TIMESTAMPS
    // ========================================

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public Long getProfileVersion() {
        return profileVersion;
    }

    // ========================================
    // 20. STRING NORMALIZATION
    // ========================================

    private static String normalize(String value) {

        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        return normalized.isEmpty()
                ? null
                : normalized;
    }

    // ========================================
    // 21. SECURE STRING REPRESENTATION
    // ========================================

    @Override
    public String toString() {

        return "UserProfile{personalData=REDACTED}";
    }
}

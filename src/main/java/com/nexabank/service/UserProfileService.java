package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.UserProfile;
import com.nexabank.repository.UserRepository;
import com.nexabank.repository.UserProfileRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.validation.constraints.*;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

// ============================================
// NEXA BANK - SECURE USER PROFILE SERVICE
// ============================================

@Service
public class UserProfileService {

    // ========================================
    // 1. CONSTANTS
    // ========================================

    private static final Set<String> ALLOWED_GENDERS =
            Set.of(
                "MALE",
                "FEMALE",
                "OTHER",
                "PREFER_NOT_TO_SAY"
            );

    private static final String DEFAULT_COUNTRY = "India";

    // ========================================
    // 2. DEPENDENCIES
    // ========================================

    private final UserRepository userRepository;

    private final UserProfileRepository profileRepository;

    private final EntityManager entityManager;

    // ========================================
    // 3. CONSTRUCTOR
    // ========================================

    public UserProfileService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            EntityManager entityManager
    ) {

        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.entityManager = entityManager;
    }

    // ========================================
    // 4. GET MY PROFILE
    // ========================================

    @Transactional(
        readOnly = true,
        isolation = Isolation.READ_COMMITTED
    )
    public ProfileResponse getMyProfile() {

        User user = getAuthenticatedUser();

        UserProfile profile = profileRepository
                .findByUserId(user.getId())
                .orElse(null);

        return buildProfileResponse(
            user,
            profile
        );
    }

    // ========================================
    // 5. DIRECT PROFILE UPDATE
    // NON-SENSITIVE INFORMATION ONLY
    // ========================================

    @Transactional(
        isolation = Isolation.READ_COMMITTED,
        rollbackFor = Exception.class
    )
    public ProfileResponse updateMyProfile(
            ProfileUpdateRequest request
    ) {

        ProfileUpdateRequest validated =
                validateProfileRequest(request);

        User user = getLockedAuthenticatedUser();

        UserProfile profile = profileRepository
                .findByUserIdForUpdate(user.getId())
                .orElseGet(() ->
                    new UserProfile(user)
                );

        // Reject sensitive changes without OTP.

        if (requiresOtp(profile, validated)) {

            throw new AccessDeniedException(
                "OTP verification is required for sensitive profile changes."
            );
        }

        // Only non-sensitive fields can be
        // modified through this method.

        profile.setGender(validated.gender());

        profile.setOccupation(
            validated.occupation()
        );

        UserProfile savedProfile =
                profileRepository.saveAndFlush(
                    profile
                );

        return buildProfileResponse(
            user,
            savedProfile
        );
    }

    // ========================================
    // 6. VALIDATE COMPLETE PROFILE REQUEST
    // ========================================

    ProfileUpdateRequest validateProfileRequest(
            ProfileUpdateRequest request
    ) {

        if (request == null) {

            throw new IllegalArgumentException(
                "Profile information is required."
            );
        }

        LocalDate dateOfBirth =
                validateDateOfBirth(
                    request.dateOfBirth()
                );

        String gender =
                validateGender(
                    request.gender()
                );

        String occupation =
                validateText(
                    request.occupation(),
                    100,
                    "Occupation"
                );

        String address =
                validateText(
                    request.address(),
                    500,
                    "Address"
                );

        String city =
                validateText(
                    request.city(),
                    100,
                    "City"
                );

        String state =
                validateText(
                    request.state(),
                    100,
                    "State"
                );

        String country =
                validateCountry(
                    request.country()
                );

        String pinCode =
                validatePinCode(
                    request.pinCode(),
                    country
                );

        return new ProfileUpdateRequest(

            dateOfBirth,

            gender,

            occupation,

            address,

            city,

            state,

            pinCode,

            country
        );
    }

    // ========================================
    // 7. DETECT SENSITIVE PROFILE CHANGES
    // ========================================

    private boolean requiresOtp(
            UserProfile profile,
            ProfileUpdateRequest request
    ) {

        String existingCountry =
                profile.getCountry() == null
                ? DEFAULT_COUNTRY
                : profile.getCountry();

        return

            !Objects.equals(
                profile.getDateOfBirth(),
                request.dateOfBirth()
            )

            || !Objects.equals(
                profile.getAddress(),
                request.address()
            )

            || !Objects.equals(
                profile.getCity(),
                request.city()
            )

            || !Objects.equals(
                profile.getState(),
                request.state()
            )

            || !Objects.equals(
                profile.getPinCode(),
                request.pinCode()
            )

            || !Objects.equals(
                existingCountry,
                request.country()
            );
    }

    // ========================================
    // 8. LOCK AUTHENTICATED CUSTOMER
    // ========================================

    private User getLockedAuthenticatedUser() {

        User authenticatedUser =
                getAuthenticatedUser();

        User user = userRepository
                .findByIdForUpdate(
                    authenticatedUser.getId()
                )
                .orElseThrow(() ->
                    new AccessDeniedException(
                        "Customer is unavailable."
                    )
                );

        // Refresh current database state
        // while holding the write lock.

        entityManager.refresh(
            user,
            LockModeType.PESSIMISTIC_WRITE
        );

        validateAuthenticatedUser(user);

        return user;
    }

    // ========================================
    // 9. AUTHENTICATED CUSTOMER
    // ========================================

    private User getAuthenticatedUser() {

        Authentication authentication =
                SecurityContextHolder
                    .getContext()
                    .getAuthentication();

        if (authentication == null

                || !authentication.isAuthenticated()

                || authentication instanceof
                    AnonymousAuthenticationToken) {

            throw new AccessDeniedException(
                "Authentication is required."
            );
        }

        String email = User.normalizeEmail(
            authentication.getName()
        );

        if (email == null || email.isBlank()) {

            throw new AccessDeniedException(
                "Invalid authenticated customer."
            );
        }

        List<User> users =
                userRepository.findByEmailIgnoreCase(
                    email
                );

        if (users.size() != 1) {

            throw new AccessDeniedException(
                "Customer is unavailable."
            );
        }

        User user = users.get(0);

        validateAuthenticatedUser(user);

        return user;
    }

    // ========================================
    // 10. CUSTOMER SECURITY VALIDATION
    // ========================================

    private void validateAuthenticatedUser(
            User user
    ) {

        if (user == null

                || user.getId() == null

                || user.getId() <= 0

                || !user.canLogin()

                || user.getRole() == null) {

            throw new AccessDeniedException(
                "Customer access is unavailable."
            );
        }

        Authentication authentication =
                SecurityContextHolder
                    .getContext()
                    .getAuthentication();

        if (authentication == null

                || !authentication.isAuthenticated()

                || authentication instanceof
                    AnonymousAuthenticationToken) {

            throw new AccessDeniedException(
                "Authentication is required."
            );
        }

        String authenticatedEmail =
                User.normalizeEmail(
                    authentication.getName()
                );

        String customerEmail =
                User.normalizeEmail(
                    user.getEmail()
                );

        if (authenticatedEmail == null

                || !authenticatedEmail.equals(
                    customerEmail
                )) {

            throw new AccessDeniedException(
                "Customer verification failed."
            );
        }

        String requiredAuthority =
                "ROLE_" + user.getRole().name();

        boolean validRole =

                authentication.getAuthorities()
                    .size() == 1

                && authentication.getAuthorities()
                    .stream()
                    .anyMatch(authority ->
                        requiredAuthority.equals(
                            authority.getAuthority()
                        )
                    );

        if (!validRole) {

            throw new AccessDeniedException(
                "Invalid customer permissions."
            );
        }
    }

    // ========================================
    // 11. DATE OF BIRTH VALIDATION
    // ========================================

    private LocalDate validateDateOfBirth(
            LocalDate dateOfBirth
    ) {

        if (dateOfBirth == null) {
            return null;
        }

        LocalDate today = LocalDate.now();

        if (!dateOfBirth.isBefore(today)) {

            throw new IllegalArgumentException(
                "Date of birth must be in the past."
            );
        }

        if (dateOfBirth.isBefore(
                today.minusYears(120)
        )) {

            throw new IllegalArgumentException(
                "Enter a valid date of birth."
            );
        }

        return dateOfBirth;
    }

    // ========================================
    // 12. GENDER VALIDATION
    // ========================================

    private String validateGender(
            String gender
    ) {

        String value = validateText(
            gender,
            20,
            "Gender"
        );

        if (value == null) {
            return null;
        }

        value = value.toUpperCase(
            Locale.ROOT
        );

        if (!ALLOWED_GENDERS.contains(value)) {

            throw new IllegalArgumentException(
                "Invalid gender selection."
            );
        }

        return value;
    }

    // ========================================
    // 13. COUNTRY VALIDATION
    // ========================================

    private String validateCountry(
            String country
    ) {

        String value = validateText(
            country,
            100,
            "Country"
        );

        if (value == null) {
            return DEFAULT_COUNTRY;
        }

        if ("India".equalsIgnoreCase(value)) {
            return DEFAULT_COUNTRY;
        }

        return value;
    }

    // ========================================
    // 14. PIN CODE VALIDATION
    // ========================================

    private String validatePinCode(
            String pinCode,
            String country
    ) {

        String value = validateText(
            pinCode,
            10,
            "PIN code"
        );

        if (value == null) {
            return null;
        }

        if ("India".equalsIgnoreCase(country)) {

            if (!value.matches(
                    "^[1-9][0-9]{5}$"
            )) {

                throw new IllegalArgumentException(
                    "Enter a valid 6-digit Indian PIN code."
                );
            }

        } else {

            if (!value.matches(
                    "^[A-Za-z0-9 -]{2,10}$"
            )) {

                throw new IllegalArgumentException(
                    "Enter a valid postal code."
                );
            }
        }

        return value;
    }

    // ========================================
    // 15. GENERAL TEXT VALIDATION
    // ========================================

    private String validateText(
            String value,
            int maximumLength,
            String fieldName
    ) {

        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        if (normalized.isEmpty()) {
            return null;
        }

        if (normalized.length() > maximumLength) {

            throw new IllegalArgumentException(
                fieldName + " exceeds maximum length."
            );
        }

        boolean containsControlCharacters =
                normalized.codePoints()
                    .anyMatch(
                        Character::isISOControl
                    );

        if (containsControlCharacters) {

            throw new IllegalArgumentException(
                fieldName + " contains invalid characters."
            );
        }

        return normalized;
    }

    // ========================================
    // 16. CUSTOMER ID GENERATION
    // ========================================

    private String buildCustomerId(
            Long userId
    ) {

        if (userId == null || userId <= 0) {

            throw new IllegalStateException(
                "Invalid customer ID."
            );
        }

        return String.format(

            Locale.ROOT,

            "NEXA-CUST-%08d",

            userId
        );
    }

    // ========================================
    // 17. PROFILE COMPLETION PERCENTAGE
    // ========================================

    private int calculateProfileCompletion(
            User user,
            UserProfile profile
    ) {

        int completedFields = 0;

        int totalFields = 11;

        if (hasValue(user.getFullName())) {
            completedFields++;
        }

        if (user.isEmailVerified()) {
            completedFields++;
        }

        if (hasValue(user.getMobile())) {
            completedFields++;
        }

        if (profile != null) {

            if (profile.getDateOfBirth() != null) {
                completedFields++;
            }

            if (hasValue(profile.getGender())) {
                completedFields++;
            }

            if (hasValue(profile.getOccupation())) {
                completedFields++;
            }

            if (hasValue(profile.getAddress())) {
                completedFields++;
            }

            if (hasValue(profile.getCity())) {
                completedFields++;
            }

            if (hasValue(profile.getState())) {
                completedFields++;
            }

            if (hasValue(profile.getPinCode())) {
                completedFields++;
            }

            if (hasValue(profile.getCountry())) {
                completedFields++;
            }
        }

        return (completedFields * 100)
                / totalFields;
    }

    private boolean hasValue(
            String value
    ) {

        return value != null
                && !value.isBlank();
    }

    // ========================================
    // 18. BUILD PROFILE RESPONSE
    // ========================================

    ProfileResponse buildProfileResponse(
            User user,
            UserProfile profile
    ) {

        return new ProfileResponse(

            true,

            "Profile information retrieved successfully.",

            buildCustomerId(user.getId()),

            user.getFullName(),

            user.getMaskedEmail(),

            user.getMaskedMobile(),

            user.isEmailVerified(),

            user.isMobileVerified(),

            user.getRole().name(),

            user.getAccountStatus().name(),

            user.isTermsAccepted(),

            profile != null
                ? profile.getDateOfBirth()
                : null,

            profile != null
                ? profile.getGender()
                : null,

            profile != null
                ? profile.getOccupation()
                : null,

            profile != null
                ? profile.getAddress()
                : null,

            profile != null
                ? profile.getCity()
                : null,

            profile != null
                ? profile.getState()
                : null,

            profile != null
                ? profile.getPinCode()
                : null,

            profile != null
                && profile.getCountry() != null
                ? profile.getCountry()
                : DEFAULT_COUNTRY,

            profile != null
                && hasValue(
                    profile.getProfilePhoto()
                ),

            calculateProfileCompletion(
                user,
                profile
            ),

            user.getCreatedAt(),

            user.getLastLogin(),

            profile != null
                ? profile.getUpdatedAt()
                : null
        );
    }

    // ========================================
    // 19. PROFILE UPDATE REQUEST DTO
    // ========================================

    public record ProfileUpdateRequest(

        @Past
        LocalDate dateOfBirth,

        @Size(max = 20)
        String gender,

        @Size(max = 100)
        String occupation,

        @Size(max = 500)
        String address,

        @Size(max = 100)
        String city,

        @Size(max = 100)
        String state,

        @Size(max = 10)
        String pinCode,

        @Size(max = 100)
        String country

    ) {

        @Override
        public String toString() {

            return "ProfileUpdateRequest{data=REDACTED}";
        }
    }

    // ========================================
    // 20. PROFILE RESPONSE DTO
    // ========================================

    public record ProfileResponse(

        boolean success,

        String message,

        String customerId,

        String fullName,

        String maskedEmail,

        String maskedMobile,

        boolean emailVerified,

        boolean mobileVerified,

        String role,

        String accountStatus,

        boolean termsAccepted,

        LocalDate dateOfBirth,

        String gender,

        String occupation,

        String address,

        String city,

        String state,

        String pinCode,

        String country,

        boolean profilePhotoAvailable,

        int profileCompletion,

        LocalDateTime memberSince,

        LocalDateTime lastLogin,

        LocalDateTime profileUpdatedAt

    ) {

        @Override
        public String toString() {

            return "ProfileResponse{data=REDACTED}";
        }
    }

}

// ============================================
// END OF SECURE USER PROFILE SERVICE
// ============================================

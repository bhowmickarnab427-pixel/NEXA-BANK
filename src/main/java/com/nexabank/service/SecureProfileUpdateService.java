package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.UserProfile;
import com.nexabank.repository.UserRepository;
import com.nexabank.repository.UserProfileRepository;

import com.nexabank.service.ProfileOtpEmailService.VerificationPurpose;
import com.nexabank.service.ProfileOtpService.OtpResponse;
import com.nexabank.service.ProfileOtpService.VerifiedProfileChange;
import com.nexabank.service.UserProfileService.ProfileResponse;
import com.nexabank.service.UserProfileService.ProfileUpdateRequest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.util.List;
import java.util.Objects;

// ============================================
// NEXA BANK - SECURE PROFILE UPDATE SERVICE
// ============================================

@Service
public class SecureProfileUpdateService {

    // ========================================
    // 1. DEPENDENCIES
    // ========================================

    private final UserRepository userRepository;

    private final UserProfileRepository profileRepository;

    private final UserProfileService profileService;

    private final ProfileOtpService otpService;

    private final ObjectMapper objectMapper;

    private final EntityManager entityManager;

    private final SessionIdentityService sessionIdentityService;

    // ========================================
    // 2. CONSTRUCTOR
    // ========================================

    public SecureProfileUpdateService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserProfileService profileService,
            ProfileOtpService otpService,
            ObjectMapper objectMapper,
            EntityManager entityManager,
            SessionIdentityService sessionIdentityService
    ) {

        this.userRepository = userRepository;

        this.profileRepository = profileRepository;

        this.profileService = profileService;

        this.otpService = otpService;

        this.objectMapper = objectMapper;

        this.entityManager = entityManager;

        this.sessionIdentityService = sessionIdentityService;
    }

    // ========================================
    // 3. REQUEST PERSONAL INFORMATION OTP
    // ========================================

    public OtpResponse requestProfileUpdateOtp(

            HttpServletRequest request,

            ProfileUpdateRequest updateRequest

    ) {

        SessionIdentityService.SessionIdentity identity =
                sessionIdentityService.getCurrentIdentity();

        User user = getAuthenticatedUser();

        ProfileUpdateRequest validated =
                profileService.validateProfileRequest(updateRequest);

        UserProfile currentProfile =
                profileRepository.findByUserId(
                    user.getId()
                ).orElse(null);

        profileService.validateClientProfileVersion(
            currentProfile,
            validated.profileVersion()
        );

        Long expectedProfileVersion =
                currentProfile == null
                    ? null
                    : currentProfile.getProfileVersion();

        if (currentProfile != null
                && expectedProfileVersion == null) {

            throw new IllegalStateException(
                "Profile version is unavailable."
            );
        }

        String payload = serialize(
            new VersionedProfilePayload(
                expectedProfileVersion,
                validated
            )
        );

        sessionIdentityService.requireSameSession(identity);

        return otpService.requestOtp(

            request,

            VerificationPurpose.PERSONAL_INFORMATION_UPDATE,

            payload
        );
    }

    // ========================================
    // 4. REQUEST FULL NAME UPDATE OTP
    // ========================================

    public OtpResponse requestFullNameUpdateOtp(

            HttpServletRequest request,

            String fullName

    ) {

        User user = getAuthenticatedUser();

        String validatedName =
                validateFullName(fullName);

        if (validatedName.equals(
                user.getFullName()
        )) {

            throw new IllegalArgumentException(
                "The new name is the same as your current name."
            );
        }

        return otpService.requestOtp(

            request,

            VerificationPurpose.FULL_NAME_UPDATE,

            serialize(
                new FullNamePayload(
                    validatedName,
                    user.getFullName()
                )
            )
        );
    }

    // ========================================
    // 5. REQUEST MOBILE NUMBER UPDATE OTP
    // ========================================

    public OtpResponse requestMobileUpdateOtp(

            HttpServletRequest request,

            String mobile

    ) {

        User user = getAuthenticatedUser();

        String validatedMobile =
                validateMobile(mobile);

        if (validatedMobile.equals(
                user.getMobile()
        )) {

            throw new IllegalArgumentException(
                "The new mobile number is the same as your current number."
            );
        }

        if (userRepository.existsByMobile(
                validatedMobile
        )) {

            throw new IllegalArgumentException(
                "This mobile number is unavailable."
            );
        }

        return otpService.requestOtp(

            request,

            VerificationPurpose.MOBILE_NUMBER_UPDATE,

            serialize(
                new MobilePayload(
                    validatedMobile,
                    user.getMobile()
                )
            )
        );
    }

    // ========================================
    // 6. RESEND PROFILE UPDATE OTP
    // ========================================

    public OtpResponse resendOtp(

            HttpServletRequest request,

            String challengeId

    ) {

        getAuthenticatedUser();

        return otpService.resendOtp(

            request,

            challengeId
        );
    }

    // ========================================
    // 7. CANCEL PROFILE UPDATE OTP
    // ========================================

    public void cancelOtp(

            HttpServletRequest request,

            String challengeId

    ) {

        getAuthenticatedUser();

        otpService.cancelOtp(

            request,

            challengeId
        );
    }

    // ========================================
    // 8. VERIFY OTP AND UPDATE DATABASE
    // ========================================

    @Transactional(
        isolation = Isolation.READ_COMMITTED,
        rollbackFor = Exception.class
    )
    public ProfileResponse verifyAndUpdate(

            HttpServletRequest request,

            String challengeId,

            String otp

    ) {

        // Verify and consume OTP.
        // The verified payload comes from
        // the server-side OTP challenge.

        SessionIdentityService.SessionIdentity identity =
                sessionIdentityService.getCurrentIdentity();

        getAuthenticatedUser();

        sessionIdentityService.requireSameSession(identity);

        VerifiedProfileChange verified =
                otpService.verifyAndConsumeOtp(

                    request,

                    challengeId,

                    otp
                );

        // ====================================
        // LOCK AND REFRESH CUSTOMER
        // ====================================

        sessionIdentityService.requireSameSession(identity);

        User user =
                sessionIdentityService.requireLockedAuthenticatedUser();

        sessionIdentityService.requireSameSession(identity);

        if (!Objects.equals(user.getId(), verified.userId())) {

            throw new AccessDeniedException(
                    "Profile verification customer mismatch."
            );
        }

        validateVerifiedCustomer(

            request,

            user,

            verified
        );

        if (verified.sessionVersion()
                != identity.sessionVersion()

                || !user.matchesSessionVersion(
                    verified.sessionVersion()
                )) {

            throw new AccessDeniedException(
                "Profile verification session has expired."
            );
        }

        // ====================================
        // FIND EXISTING PROFILE
        // ====================================

        UserProfile profile = profileRepository

                .findByUserIdForUpdate(
                    user.getId()
                )

                .orElse(null);

        // ====================================
        // EXECUTE VERIFIED UPDATE
        // ====================================

        sessionIdentityService.requireSameSession(identity);

        if (verified.sessionVersion()
                != identity.sessionVersion()

                || !user.matchesSessionVersion(
                    verified.sessionVersion()
                )) {

            throw new AccessDeniedException(
                "Profile verification session has expired."
            );
        }

        switch (verified.purpose()) {

            case PERSONAL_INFORMATION_UPDATE,
                 ADDRESS_UPDATE -> {

                VersionedProfilePayload payload =
                        deserialize(

                            verified.updatePayload(),

                            VersionedProfilePayload.class
                        );

                validateExpectedProfileVersion(
                    profile,
                    payload.expectedProfileVersion()
                );

                ProfileUpdateRequest validated =
                        profileService.validateProfileRequest(
                            payload.updateRequest()
                        );

                if (profile == null) {

                    profile = new UserProfile(user);
                }

                updatePersonalInformation(

                    profile,

                    validated
                );

                profile = profileRepository
                        .saveAndFlush(profile);
            }

            case FULL_NAME_UPDATE -> {

                FullNamePayload payload =
                        deserialize(

                            verified.updatePayload(),

                            FullNamePayload.class
                        );

                String fullName =
                        validateFullName(
                            payload.fullName()
                        );

                if (payload.expectedFullName() == null
                        || !Objects.equals(
                            payload.expectedFullName(),
                            user.getFullName()
                        )) {

                    throw new IllegalArgumentException(
                        "Your full name has changed. Refresh your profile and request a new OTP."
                    );
                }

                sessionIdentityService.requireSameSession(identity);

                user.setFullName(fullName);

                userRepository.saveAndFlush(user);
            }

            case MOBILE_NUMBER_UPDATE -> {

                MobilePayload payload =
                        deserialize(

                            verified.updatePayload(),

                            MobilePayload.class
                        );

                String mobile =
                        validateMobile(
                            payload.mobile()
                        );

                if (payload.expectedMobile() == null
                        || !Objects.equals(
                            payload.expectedMobile(),
                            user.getMobile()
                        )) {

                    throw new IllegalArgumentException(
                        "Your mobile number has changed. Refresh your profile and request a new OTP."
                    );
                }

                sessionIdentityService.requireSameSession(identity);

                updateMobileNumber(

                    user,

                    mobile
                );

                userRepository.saveAndFlush(user);
            }

            default -> {

                throw new AccessDeniedException(
                    "This verification purpose requires a separate security flow."
                );
            }
        }

        // Ensure database constraints are
        // checked before returning success.

        entityManager.flush();

        return profileService.buildProfileResponse(

            user,

            profile
        );
    }

    // ========================================
    // 9. UPDATE PERSONAL INFORMATION
    // ========================================

    private void validateExpectedProfileVersion(
            UserProfile profile,
            Long expectedVersion
    ) {

        if (expectedVersion != null
                && expectedVersion < 0) {

            throw new IllegalArgumentException(
                "Invalid profile version."
            );
        }

        if (profile != null
                && profile.getProfileVersion() == null) {

            throw new IllegalStateException(
                "Profile version is unavailable."
            );
        }

        Long currentVersion =
                profile == null
                    ? null
                    : profile.getProfileVersion();

        if (!Objects.equals(
                expectedVersion,
                currentVersion
        )) {

            throw new IllegalArgumentException(
                "Your profile has changed. Refresh your profile and request a new OTP."
            );
        }
    }

    private void updatePersonalInformation(

            UserProfile profile,

            ProfileUpdateRequest request

    ) {

        profile.setDateOfBirth(
            request.dateOfBirth()
        );

        profile.setGender(
            request.gender()
        );

        profile.setOccupation(
            request.occupation()
        );

        profile.setAddress(
            request.address()
        );

        profile.setCity(
            request.city()
        );

        profile.setState(
            request.state()
        );

        profile.setPinCode(
            request.pinCode()
        );

        profile.setCountry(
            request.country()
        );
    }

    // ========================================
    // 10. SECURE MOBILE NUMBER UPDATE
    // ========================================

    private void updateMobileNumber(

            User user,

            String mobile

    ) {

        if (mobile.equals(user.getMobile())) {

            return;
        }

        // Recheck uniqueness after OTP
        // verification.

        if (userRepository.existsByMobile(
                mobile
        )) {

            throw new IllegalArgumentException(
                "This mobile number is unavailable."
            );
        }

        user.setMobile(mobile);

        // Gmail OTP does not verify ownership
        // of the new mobile number.

        user.setMobileVerified(false);
    }

    // ========================================
    // 11. AUTHENTICATED CUSTOMER
    // ========================================

    private User getAuthenticatedUser() {

        User user =
                sessionIdentityService.requireAuthenticatedUser();

        validateCustomer(user, requireAuthentication());

        return user;
    }

    // ========================================
    // 12. REQUIRE AUTHENTICATION
    // ========================================

    private Authentication requireAuthentication() {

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

        return authentication;
    }

    // ========================================
    // 13. VALIDATE CUSTOMER PERMISSIONS
    // ========================================

    private void validateCustomer(

            User user,

            Authentication authentication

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
                "Customer identity verification failed."
            );
        }

        String requiredRole =
                "ROLE_" + user.getRole().name();

        boolean validRole =

                authentication.getAuthorities()
                    .size() == 1

                && authentication.getAuthorities()
                    .stream()
                    .anyMatch(authority ->

                        requiredRole.equals(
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
    // 14. VALIDATE VERIFIED OTP CUSTOMER
    // ========================================

    private void validateVerifiedCustomer(

            HttpServletRequest request,

            User user,

            VerifiedProfileChange verified

    ) {

        Authentication authentication =
                requireAuthentication();

        validateCustomer(

            user,

            authentication
        );

        HttpSession session =
                request.getSession(false);

        if (session == null

                || !Objects.equals(
                    session.getId(),
                    verified.sessionId()
                )

                || !Objects.equals(
                    user.getId(),
                    verified.userId()
                )

                || !Objects.equals(
                    User.normalizeEmail(
                        user.getEmail()
                    ),
                    verified.email()
                )) {

            throw new AccessDeniedException(
                "Profile verification session is invalid."
            );
        }
    }

    // ========================================
    // 15. FULL NAME VALIDATION
    // ========================================

    private String validateFullName(
            String fullName
    ) {

        if (fullName == null) {

            throw new IllegalArgumentException(
                "Full name is required."
            );
        }

        String value = fullName.trim();

        if (value.length() < 2

                || value.length() > 100) {

            throw new IllegalArgumentException(
                "Full name must contain 2 to 100 characters."
            );
        }

        if (value.codePoints().anyMatch(
                Character::isISOControl
        )) {

            throw new IllegalArgumentException(
                "Full name contains invalid characters."
            );
        }

        if (!value.matches(
                "[\\p{L}\\p{M} .'-]+"
        )

                || value.codePoints().noneMatch(
                    Character::isLetter
                )) {

            throw new IllegalArgumentException(
                "Please enter a valid full name."
            );
        }

        return value;
    }

    // ========================================
    // 16. MOBILE NUMBER VALIDATION
    // ========================================

    private String validateMobile(
            String mobile
    ) {

        if (mobile == null) {

            throw new IllegalArgumentException(
                "Mobile number is required."
            );
        }

        String value = mobile.trim();

        if (value.matches("[6-9][0-9]{9}")) {

            value = "+91" + value;
        }

        if (!value.matches(
                "^\\+91[6-9][0-9]{9}$"
        )) {

            throw new IllegalArgumentException(
                "Enter a valid Indian mobile number."
            );
        }

        return value;
    }

    // ========================================
    // 17. SECURE PAYLOAD SERIALIZATION
    // ========================================

    private String serialize(Object payload) {

        try {

            String json =
                    objectMapper.writeValueAsString(
                        payload
                    );

            if (json.length() > 4096) {

                throw new IllegalArgumentException(
                    "Profile update request is too large."
                );
            }

            return json;

        } catch (JsonProcessingException exception) {

            throw new IllegalStateException(
                "Unable to prepare profile update."
            );
        }
    }

    // ========================================
    // 18. SECURE PAYLOAD DESERIALIZATION
    // ========================================

    private <T> T deserialize(

            String payload,

            Class<T> type

    ) {

        try {

            T result = objectMapper.readValue(

                payload,

                type
            );

            if (result == null) {

                throw new IllegalArgumentException(
                    "Invalid verified profile information."
                );
            }

            return result;

        } catch (JsonProcessingException exception) {

            throw new IllegalStateException(
                "Unable to process verified profile information."
            );
        }
    }

    // ========================================
    // 19. INTERNAL FULL NAME PAYLOAD
    // ========================================

    public record VersionedProfilePayload(

        Long expectedProfileVersion,

        ProfileUpdateRequest updateRequest

    ) {

        public VersionedProfilePayload {

            if (updateRequest == null) {

                throw new IllegalArgumentException(
                    "Profile update information is required."
                );
            }

            if (expectedProfileVersion != null
                    && expectedProfileVersion < 0) {

                throw new IllegalArgumentException(
                    "Invalid profile version."
                );
            }
        }

        @Override
        public String toString() {

            return "VersionedProfilePayload{data=REDACTED}";
        }
    }

    public record FullNamePayload(

        String fullName,

        String expectedFullName

    ) {

        @Override
        public String toString() {

            return "FullNamePayload{data=REDACTED}";
        }
    }

    // ========================================
    // 20. INTERNAL MOBILE PAYLOAD
    // ========================================

    public record MobilePayload(

        String mobile,

        String expectedMobile

    ) {

        @Override
        public String toString() {

            return "MobilePayload{data=REDACTED}";
        }
    }

}

// ============================================
// END OF SECURE PROFILE UPDATE SERVICE
// ============================================

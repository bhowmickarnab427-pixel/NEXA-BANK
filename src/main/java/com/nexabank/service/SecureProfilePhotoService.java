package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.model.UserProfile;
import com.nexabank.repository.UserProfileRepository;

import com.nexabank.service.SessionIdentityService.SessionIdentity;
import com.nexabank.service.UserProfileService.ProfileResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import org.springframework.web.multipart.MultipartFile;

// ============================================
// NEXA BANK - SECURE PROFILE PHOTO SERVICE
// ============================================

@Service
public class SecureProfilePhotoService {

    // ========================================
    // 1. LOGGER
    // ========================================

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                SecureProfilePhotoService.class
            );

    // ========================================
    // 2. DEPENDENCIES
    // ========================================

    private final SessionIdentityService
            sessionIdentityService;

    private final UserProfileRepository
            profileRepository;

    private final UserProfileService
            userProfileService;

    private final SecureProfilePhotoStorageService
            storageService;

    private final SecureProfilePhotoValidationService
            validationService;

    // ========================================
    // 3. CONSTRUCTOR
    // ========================================

    public SecureProfilePhotoService(

        SessionIdentityService sessionIdentityService,

        UserProfileRepository profileRepository,

        UserProfileService userProfileService,

        SecureProfilePhotoStorageService storageService,

        SecureProfilePhotoValidationService validationService

    ) {

        this.sessionIdentityService =
                sessionIdentityService;

        this.profileRepository =
                profileRepository;

        this.userProfileService =
                userProfileService;

        this.storageService =
                storageService;

        this.validationService =
                validationService;
    }

    // ========================================
    // 4. UPLOAD OR REPLACE PROFILE PHOTO
    // ========================================

    @Transactional(
        isolation = Isolation.READ_COMMITTED,
        rollbackFor = Exception.class
    )
    public ProfileResponse uploadPhoto(

            MultipartFile file,

            Long expectedProfileVersion

    ) {

        requireActiveTransaction();

        SessionIdentity identity =
                sessionIdentityService
                    .getCurrentIdentity();

        sessionIdentityService
                .requireAuthenticatedUser();

        sessionIdentityService
                .requireSameSession(identity);

        // Validate image before acquiring
        // database write locks.

        byte[] normalizedPhoto =
                validationService
                    .validateAndNormalize(file);

        // Lock authenticated customer.

        User user =
                sessionIdentityService
                    .requireLockedAuthenticatedUser();

        sessionIdentityService
                .requireSameSession(identity);

        UserProfile profile =
                profileRepository
                    .findByUserIdForUpdate(
                        user.getId()
                    )
                    .orElse(null);

        // Reject stale profile updates.

        userProfileService
                .validateClientProfileVersion(
                    profile,
                    expectedProfileVersion
                );

        if (profile == null) {

            profile = new UserProfile(user);
        }

        String previousPhoto =
                profile.getProfilePhoto();

        sessionIdentityService
                .requireSameSession(identity);

        // Save normalized photo using
        // a generated private filename.

        String newPhoto =
                storageService
                    .storeValidatedPhoto(
                        normalizedPhoto
                    );

        // Register cleanup before modifying
        // the database reference.

        registerUploadCleanup(
            newPhoto,
            previousPhoto
        );

        sessionIdentityService
                .requireSameSession(identity);

        profile.setProfilePhoto(newPhoto);

        UserProfile savedProfile =
                profileRepository
                    .saveAndFlush(profile);

        sessionIdentityService
                .requireSameSession(identity);

        return userProfileService
                .buildProfileResponse(
                    user,
                    savedProfile
                );
    }

    // ========================================
    // 5. GET AUTHENTICATED CUSTOMER PHOTO
    // ========================================

    @Transactional(
        isolation = Isolation.READ_COMMITTED,
        rollbackFor = Exception.class
    )
    public byte[] getMyPhoto() {

        SessionIdentity identity =
                sessionIdentityService
                    .getCurrentIdentity();

        // Use the same customer lock as
        // upload and removal operations.

        User user =
                sessionIdentityService
                    .requireLockedAuthenticatedUser();

        sessionIdentityService
                .requireSameSession(identity);

        UserProfile profile =
                profileRepository
                    .findByUserIdForUpdate(
                        user.getId()
                    )
                    .orElseThrow(
                        ProfilePhotoNotFoundException::new
                    );

        String photoReference =
                profile.getProfilePhoto();

        if (photoReference == null ||
            photoReference.isBlank()) {

            throw new ProfilePhotoNotFoundException();
        }

        byte[] photoBytes =
                storageService.readPhoto(
                    photoReference
                );

        sessionIdentityService
                .requireSameSession(identity);

        return photoBytes;
    }

    // ========================================
    // 6. REMOVE PROFILE PHOTO
    // ========================================

    @Transactional(
        isolation = Isolation.READ_COMMITTED,
        rollbackFor = Exception.class
    )
    public ProfileResponse removePhoto(
            Long expectedProfileVersion
    ) {

        requireActiveTransaction();

        SessionIdentity identity =
                sessionIdentityService
                    .getCurrentIdentity();

        User user =
                sessionIdentityService
                    .requireLockedAuthenticatedUser();

        sessionIdentityService
                .requireSameSession(identity);

        UserProfile profile =
                profileRepository
                    .findByUserIdForUpdate(
                        user.getId()
                    )
                    .orElse(null);

        userProfileService
                .validateClientProfileVersion(
                    profile,
                    expectedProfileVersion
                );

        // Removal is safe when no photo exists.

        if (profile == null) {

            return userProfileService
                    .buildProfileResponse(
                        user,
                        null
                    );
        }

        String previousPhoto =
                profile.getProfilePhoto();

        if (previousPhoto == null ||
            previousPhoto.isBlank()) {

            return userProfileService
                    .buildProfileResponse(
                        user,
                        profile
                    );
        }

        // Delete the actual file only after
        // successful database commit.

        registerRemovalCleanup(previousPhoto);

        sessionIdentityService
                .requireSameSession(identity);

        profile.setProfilePhoto(null);

        UserProfile savedProfile =
                profileRepository
                    .saveAndFlush(profile);

        sessionIdentityService
                .requireSameSession(identity);

        return userProfileService
                .buildProfileResponse(
                    user,
                    savedProfile
                );
    }

    // ========================================
    // 7. REQUIRE ACTIVE DATABASE TRANSACTION
    // ========================================

    private void requireActiveTransaction() {

        if (!TransactionSynchronizationManager
                .isActualTransactionActive()

            || !TransactionSynchronizationManager
                .isSynchronizationActive()) {

            throw new IllegalStateException(
                "An active profile photo transaction is required."
            );
        }
    }

    // ========================================
    // 8. UPLOAD TRANSACTION CLEANUP
    // ========================================

    private void registerUploadCleanup(

            String newPhoto,

            String previousPhoto

    ) {

        try {

            TransactionSynchronizationManager
                .registerSynchronization(

                    new TransactionSynchronization() {

                        @Override
                        public void afterCompletion(
                                int status
                        ) {

                            if (status ==
                                TransactionSynchronization
                                    .STATUS_COMMITTED) {

                                if (previousPhoto != null
                                    && !previousPhoto.equals(
                                        newPhoto
                                    )) {

                                    safeDelete(
                                        previousPhoto
                                    );
                                }

                            } else if (status ==
                                TransactionSynchronization
                                    .STATUS_ROLLED_BACK) {

                                safeDelete(newPhoto);

                            } else {

                                LOGGER.warn(
                                    "Profile photo transaction outcome is unknown. Storage reconciliation is required."
                                );
                            }
                        }
                    }
                );

        } catch (RuntimeException exception) {

            safeDelete(newPhoto);

            throw exception;
        }
    }

    // ========================================
    // 9. REMOVAL TRANSACTION CLEANUP
    // ========================================

    private void registerRemovalCleanup(
            String previousPhoto
    ) {

        TransactionSynchronizationManager
            .registerSynchronization(

                new TransactionSynchronization() {

                    @Override
                    public void afterCompletion(
                            int status
                    ) {

                        if (status ==
                            TransactionSynchronization
                                .STATUS_COMMITTED) {

                            safeDelete(
                                previousPhoto
                            );

                        } else if (status ==
                            TransactionSynchronization
                                .STATUS_UNKNOWN) {

                            LOGGER.warn(
                                "Profile photo removal outcome is unknown. Storage reconciliation is required."
                            );
                        }
                    }
                }
            );
    }

    // ========================================
    // 10. SAFE FILE CLEANUP
    // ========================================

    private void safeDelete(
            String photoReference
    ) {

        if (photoReference == null ||
            photoReference.isBlank()) {

            return;
        }

        try {

            storageService.deletePhoto(
                photoReference
            );

        } catch (RuntimeException exception) {

            LOGGER.warn(

                "Profile photo cleanup failed. Error type: {}",

                exception.getClass()
                    .getSimpleName()
            );
        }
    }

    // ========================================
    // 11. PHOTO NOT FOUND EXCEPTION
    // ========================================

    public static class ProfilePhotoNotFoundException
            extends RuntimeException {

        public ProfilePhotoNotFoundException() {

            super(
                "Profile photo is not available."
            );
        }
    }
}

// ============================================
// END OF SECURE PROFILE PHOTO SERVICE
// ============================================

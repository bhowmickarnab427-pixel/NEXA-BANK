package com.nexabank.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.regex.Pattern;

// ============================================
// NEXA BANK - SECURE PROFILE PHOTO STORAGE
// ============================================

@Service
public class SecureProfilePhotoStorageService {

    // ========================================
    // 1. STORAGE CONFIGURATION
    // ========================================

    private static final Pattern SAFE_FILE_NAME =
            Pattern.compile("^[a-f0-9]{32}\\.png$");

    private final Path storageDirectory;

    private final long maxSizeBytes;

    // ========================================
    // 2. CONSTRUCTOR
    // ========================================

    public SecureProfilePhotoStorageService(

            @Value("${nexa.profile.photo.storage-directory}")
            String storagePath,

            @Value("${nexa.profile.photo.max-size-bytes:2097152}")
            long maxSizeBytes

    ) {

        if (storagePath == null || storagePath.isBlank()) {
            throw new IllegalArgumentException(
                "Profile photo storage directory is required."
            );
        }

        if (maxSizeBytes <= 0 ||
            maxSizeBytes > 2097152) {

            throw new IllegalArgumentException(
                "Invalid profile photo size configuration."
            );
        }

        this.maxSizeBytes = maxSizeBytes;

        try {

            Path directory = Path.of(storagePath)
                    .toAbsolutePath()
                    .normalize();

            Files.createDirectories(directory);

            if (Files.isSymbolicLink(directory) ||
                !Files.isDirectory(
                    directory,
                    LinkOption.NOFOLLOW_LINKS
                )) {

                throw new IllegalStateException(
                    "Invalid profile photo storage directory."
                );
            }

            this.storageDirectory =
                    directory.toRealPath();

        } catch (IOException exception) {

            throw new IllegalStateException(
                "Unable to initialize profile photo storage.",
                exception
            );
        }
    }

    // ========================================
    // 3. SAVE VALIDATED PHOTO
    // ========================================

    public String storeValidatedPhoto(byte[] imageBytes) {

        if (imageBytes == null ||
            imageBytes.length == 0) {

            throw new IllegalArgumentException(
                "Profile photo cannot be empty."
            );
        }

        if (imageBytes.length > maxSizeBytes) {

            throw new IllegalArgumentException(
                "Profile photo exceeds the allowed size."
            );
        }

        String fileName = UUID.randomUUID()
                .toString()
                .replace("-", "")
                + ".png";

        Path destination = resolveSafePath(fileName);

        boolean created = false;

        try {

            try (var output = Files.newOutputStream(
                    destination,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                created = true;

                output.write(imageBytes);
            }

            return fileName;

        } catch (IOException exception) {

            if (created) {

                try {
                    Files.deleteIfExists(destination);
                } catch (IOException cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
            }

            throw new IllegalStateException(
                "Unable to store profile photo.",
                exception
            );
        }
    }

    // ========================================
    // 4. READ STORED PHOTO
    // ========================================

    public byte[] readPhoto(String fileName) {

        Path photoPath = resolveSafePath(fileName);

        try {

            if (!Files.isRegularFile(
                    photoPath,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                throw new IllegalStateException(
                    "Profile photo is unavailable."
                );
            }

            try (InputStream input = Files.newInputStream(
                    photoPath,
                    StandardOpenOption.READ,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                byte[] imageBytes = input.readNBytes(
                    Math.toIntExact(maxSizeBytes + 1)
                );

                if (imageBytes.length == 0 ||
                    imageBytes.length > maxSizeBytes) {

                    throw new IllegalStateException(
                        "Stored profile photo is invalid."
                    );
                }

                return imageBytes;
            }

        } catch (IOException exception) {

            throw new IllegalStateException(
                "Unable to read profile photo.",
                exception
            );
        }
    }

    // ========================================
    // 5. DELETE STORED PHOTO
    // ========================================

    public void deletePhoto(String fileName) {

        if (fileName == null || fileName.isBlank()) {
            return;
        }

        Path photoPath = resolveSafePath(fileName);

        try {

            Files.deleteIfExists(photoPath);

        } catch (IOException exception) {

            throw new IllegalStateException(
                "Unable to delete profile photo.",
                exception
            );
        }
    }

    // ========================================
    // 6. CHECK PHOTO EXISTENCE
    // ========================================

    public boolean photoExists(String fileName) {

        if (fileName == null || fileName.isBlank()) {
            return false;
        }

        Path photoPath = resolveSafePath(fileName);

        return Files.isRegularFile(
            photoPath,
            LinkOption.NOFOLLOW_LINKS
        );
    }

    // ========================================
    // 7. SECURE PATH RESOLUTION
    // ========================================

    private Path resolveSafePath(String fileName) {

        if (fileName == null ||
            !SAFE_FILE_NAME.matcher(fileName).matches()) {

            throw new IllegalArgumentException(
                "Invalid profile photo reference."
            );
        }

        Path resolvedPath = storageDirectory
                .resolve(fileName)
                .normalize();

        if (!storageDirectory.equals(
                resolvedPath.getParent()
        )) {

            throw new SecurityException(
                "Invalid profile photo storage path."
            );
        }

        return resolvedPath;
    }
}

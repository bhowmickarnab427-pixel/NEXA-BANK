package com.nexabank.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import java.util.Iterator;
import java.util.Locale;

// ============================================
// NEXA BANK - SECURE PROFILE PHOTO VALIDATION
// ============================================

@Service
public class SecureProfilePhotoValidationService {

    // ========================================
    // 1. IMAGE CONFIGURATION
    // ========================================

    private static final int OUTPUT_MAX_DIMENSION = 512;

    private final long maxSizeBytes;

    private final int maxWidth;

    private final int maxHeight;

    private final long maxPixels;

    // ========================================
    // 2. CONSTRUCTOR
    // ========================================

    public SecureProfilePhotoValidationService(

        @Value("${nexa.profile.photo.max-size-bytes:2097152}")
        long maxSizeBytes,

        @Value("${nexa.profile.photo.max-width:4096}")
        int maxWidth,

        @Value("${nexa.profile.photo.max-height:4096}")
        int maxHeight,

        @Value("${nexa.profile.photo.max-pixels:16000000}")
        long maxPixels

    ) {

        if (maxSizeBytes <= 0 ||
            maxSizeBytes > 2097152 ||
            maxWidth <= 0 ||
            maxWidth > 4096 ||
            maxHeight <= 0 ||
            maxHeight > 4096 ||
            maxPixels <= 0 ||
            maxPixels > 16000000) {

            throw new IllegalArgumentException(
                "Invalid profile photo configuration."
            );
        }

        this.maxSizeBytes = maxSizeBytes;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.maxPixels = maxPixels;
    }

    // ========================================
    // 3. VALIDATE AND NORMALIZE IMAGE
    // ========================================

    public byte[] validateAndNormalize(
            MultipartFile file
    ) {

        validateUploadedFile(file);

        try {

            byte[] originalBytes;

            try (var input = file.getInputStream()) {

                originalBytes = input.readNBytes(
                    Math.toIntExact(maxSizeBytes + 1)
                );
            }

            if (originalBytes.length == 0 ||
                originalBytes.length > maxSizeBytes) {

                throw new IllegalArgumentException(
                    "Invalid profile photo size."
                );
            }

            String expectedFormat =
                    detectImageFormat(originalBytes);

            validateDeclaredContentType(
                file.getContentType(),
                expectedFormat
            );

            BufferedImage originalImage =
                    decodeImage(
                        originalBytes,
                        expectedFormat
                    );

            try {

                BufferedImage normalizedImage =
                        resizeImage(originalImage);

                try {

                    return encodeAsPng(
                        normalizedImage
                    );

                } finally {

                    normalizedImage.flush();
                }

            } finally {

                originalImage.flush();
            }

        } catch (IOException exception) {

            throw new IllegalArgumentException(
                "Unable to process the uploaded image."
            );
        }
    }

    // ========================================
    // 4. BASIC FILE VALIDATION
    // ========================================

    private void validateUploadedFile(
            MultipartFile file
    ) {

        if (file == null || file.isEmpty()) {

            throw new IllegalArgumentException(
                "Please select a profile photo."
            );
        }

        if (file.getSize() <= 0 ||
            file.getSize() > maxSizeBytes) {

            throw new IllegalArgumentException(
                "Profile photo must not exceed 2 MB."
            );
        }
    }

    // ========================================
    // 5. DETECT ACTUAL IMAGE FORMAT
    // ========================================

    private String detectImageFormat(
            byte[] bytes
    ) {

        // PNG file signature

        if (bytes.length >= 8 &&
            (bytes[0] & 0xFF) == 0x89 &&
            (bytes[1] & 0xFF) == 0x50 &&
            (bytes[2] & 0xFF) == 0x4E &&
            (bytes[3] & 0xFF) == 0x47 &&
            (bytes[4] & 0xFF) == 0x0D &&
            (bytes[5] & 0xFF) == 0x0A &&
            (bytes[6] & 0xFF) == 0x1A &&
            (bytes[7] & 0xFF) == 0x0A) {

            return "PNG";
        }

        // JPEG file signature

        if (bytes.length >= 3 &&
            (bytes[0] & 0xFF) == 0xFF &&
            (bytes[1] & 0xFF) == 0xD8 &&
            (bytes[2] & 0xFF) == 0xFF) {

            return "JPEG";
        }

        throw new IllegalArgumentException(
            "Only valid JPG, JPEG and PNG images are allowed."
        );
    }

    // ========================================
    // 6. CONTENT TYPE VALIDATION
    // ========================================

    private void validateDeclaredContentType(
            String contentType,
            String actualFormat
    ) {

        if (contentType == null ||
            contentType.isBlank()) {

            throw new IllegalArgumentException(
                "Image content type is required."
            );
        }

        String normalizedType = contentType
                .trim()
                .toLowerCase(Locale.ROOT);

        boolean valid = switch (actualFormat) {

            case "PNG" ->
                normalizedType.equals("image/png");

            case "JPEG" ->
                normalizedType.equals("image/jpeg") ||
                normalizedType.equals("image/jpg");

            default -> false;
        };

        if (!valid) {

            throw new IllegalArgumentException(
                "Image content type does not match its format."
            );
        }
    }

    // ========================================
    // 7. SECURE IMAGE DECODING
    // ========================================

    private BufferedImage decodeImage(
            byte[] bytes,
            String expectedFormat
    ) throws IOException {

        try (
            ByteArrayInputStream byteInput =
                    new ByteArrayInputStream(bytes);

            MemoryCacheImageInputStream imageInput =
                    new MemoryCacheImageInputStream(
                        byteInput
                    )
        ) {

            Iterator<ImageReader> readers =
                    ImageIO.getImageReaders(imageInput);

            if (!readers.hasNext()) {

                throw new IllegalArgumentException(
                    "Unsupported or corrupted image."
                );
            }

            ImageReader reader = readers.next();

            try {

                String actualFormat = reader
                        .getFormatName()
                        .toUpperCase(Locale.ROOT);

                if (!expectedFormat.equals(actualFormat)) {

                    throw new IllegalArgumentException(
                        "Invalid image format."
                    );
                }

                reader.setInput(
                    imageInput,
                    true,
                    true
                );

                // Validate dimensions before decoding.

                int width = reader.getWidth(0);

                int height = reader.getHeight(0);

                validateDimensions(width, height);

                BufferedImage image = reader.read(0);

                if (image == null) {

                    throw new IllegalArgumentException(
                        "Unable to decode image."
                    );
                }

                try {

                    validateDimensions(
                        image.getWidth(),
                        image.getHeight()
                    );

                    return image;

                } catch (RuntimeException exception) {

                    image.flush();

                    throw exception;
                }

            } finally {

                reader.dispose();
            }
        }
    }

    // ========================================
    // 8. IMAGE DIMENSION VALIDATION
    // ========================================

    private void validateDimensions(
            int width,
            int height
    ) {

        if (width <= 0 || height <= 0) {

            throw new IllegalArgumentException(
                "Invalid image dimensions."
            );
        }

        if (width > maxWidth ||
            height > maxHeight) {

            throw new IllegalArgumentException(
                "Image dimensions exceed the allowed limit."
            );
        }

        long totalPixels =
                (long) width * height;

        if (totalPixels > maxPixels) {

            throw new IllegalArgumentException(
                "Image contains too many pixels."
            );
        }
    }

    // ========================================
    // 9. RESIZE AND NORMALIZE IMAGE
    // ========================================

    private BufferedImage resizeImage(
            BufferedImage original
    ) {

        int originalWidth = original.getWidth();

        int originalHeight = original.getHeight();

        double scale = Math.min(
            1.0,
            Math.min(
                (double) OUTPUT_MAX_DIMENSION
                        / originalWidth,

                (double) OUTPUT_MAX_DIMENSION
                        / originalHeight
            )
        );

        int targetWidth = Math.max(
            1,
            (int) Math.round(originalWidth * scale)
        );

        int targetHeight = Math.max(
            1,
            (int) Math.round(originalHeight * scale)
        );

        BufferedImage normalized =
                new BufferedImage(
                    targetWidth,
                    targetHeight,
                    BufferedImage.TYPE_INT_ARGB
                );

        Graphics2D graphics =
                normalized.createGraphics();

        try {

            graphics.setRenderingHint(

                RenderingHints.KEY_INTERPOLATION,

                RenderingHints.VALUE_INTERPOLATION_BICUBIC
            );

            graphics.setRenderingHint(

                RenderingHints.KEY_RENDERING,

                RenderingHints.VALUE_RENDER_QUALITY
            );

            graphics.drawImage(
                original,
                0,
                0,
                targetWidth,
                targetHeight,
                null
            );

        } finally {

            graphics.dispose();
        }

        return normalized;
    }

    // ========================================
    // 10. ENCODE CLEAN PNG IMAGE
    // ========================================

    private byte[] encodeAsPng(
            BufferedImage image
    ) throws IOException {

        try (
            ByteArrayOutputStream output =
                    new ByteArrayOutputStream()
        ) {

            boolean encoded = ImageIO.write(
                image,
                "PNG",
                output
            );

            if (!encoded) {

                throw new IllegalStateException(
                    "PNG image encoder is unavailable."
                );
            }

            byte[] normalizedBytes =
                    output.toByteArray();

            if (normalizedBytes.length == 0 ||
                normalizedBytes.length > maxSizeBytes) {

                throw new IllegalArgumentException(
                    "Processed image exceeds the allowed size."
                );
            }

            return normalizedBytes;
        }
    }
}

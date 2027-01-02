package dev.turboism.adapter.cubism.editor.ow.texture;

import dev.turboism.core.io.AtomicMoves;
import dev.turboism.core.io.png.FastPngEncoder;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Off-EDT texture path validation and PNG/ARGB image I/O helpers for Original Workflow texture
 * settings and edge-color extension.
 */
public final class OwTextureImageSupport {

    private OwTextureImageSupport() {}

    /**
     * Computes a forward-slash relative path from {@code baseDir} to {@code targetFile}, rejecting
     * cross-root paths.
     *
     * @param baseDir project base directory
     * @param targetFile target texture file path
     * @return forward-slash relative path string
     */
    public static String relativizeToBaseDir(final Path baseDir, final Path targetFile) {
        Objects.requireNonNull(baseDir, "baseDir");
        Objects.requireNonNull(targetFile, "targetFile");
        final Path normalizedBase = baseDir.toAbsolutePath().normalize();
        final Path normalizedTarget = targetFile.toAbsolutePath().normalize();
        if (!Objects.equals(normalizedBase.getRoot(), normalizedTarget.getRoot())) {
            throw new IllegalArgumentException(
                    "Replacement texture path cannot be relativized against project baseDir (different root): "
                            + normalizedTarget
                            + " (baseDir="
                            + normalizedBase
                            + ")");
        }
        try {
            return normalizedBase.relativize(normalizedTarget).toString().replace('\\', '/');
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException(
                    "Replacement texture path cannot be relativized against project baseDir: "
                            + normalizedTarget
                            + " (baseDir="
                            + normalizedBase
                            + ")",
                    failure);
        }
    }

    /**
     * Resolves {@code textureFilePath} under {@code baseDir} and verifies that both normalized and
     * real filesystem paths remain contained within {@code baseDir}.
     *
     * @param baseDir project base directory
     * @param textureFilePath relative texture file path
     * @return verified canonical target file path
     */
    public static Path resolveVerifiedTextureFileUnderBaseDir(final Path baseDir, final String textureFilePath) {
        Objects.requireNonNull(baseDir, "baseDir");
        if (textureFilePath == null || textureFilePath.isBlank()) {
            throw new IllegalArgumentException("Texture filePath must not be blank.");
        }
        final Path normalizedBase = baseDir.toAbsolutePath().normalize();
        final Path resolved = new File(normalizedBase.toFile(), textureFilePath)
                .toPath()
                .toAbsolutePath()
                .normalize();
        if (!resolved.startsWith(normalizedBase)) {
            throw new IllegalArgumentException("Texture path resolves outside project baseDir: " + textureFilePath);
        }
        if (!Files.isRegularFile(resolved)) {
            throw new IllegalArgumentException("Texture file does not exist or is not a regular file: " + resolved);
        }
        try {
            final Path realBase = normalizedBase.toRealPath();
            final Path realTarget = resolved.toRealPath();
            if (!realTarget.startsWith(realBase)) {
                throw new IllegalArgumentException(
                        "Texture file real path escapes project baseDir: " + textureFilePath);
            }
            return realTarget;
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to verify texture path under baseDir: " + resolved, failure);
        }
    }

    /**
     * Returns {@code image} directly when already {@link BufferedImage#TYPE_INT_ARGB}, or converts
     * it once into a new {@code TYPE_INT_ARGB} image.
     *
     * @param image source image
     * @return image guaranteed to have type {@link BufferedImage#TYPE_INT_ARGB}
     */
    public static BufferedImage ensureIntArgb(final BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_ARGB) {
            return image;
        }
        final BufferedImage argb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = argb.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return argb;
    }

    /**
     * Reads a PNG texture file and normalizes it directly to {@link BufferedImage#TYPE_INT_ARGB}.
     *
     * @param textureFile verified texture PNG file
     * @return decoded {@code TYPE_INT_ARGB} image
     */
    public static BufferedImage readPngAsArgb(final Path textureFile) {
        final BufferedImage decoded = tryReadImageAsArgb(textureFile);
        if (decoded == null) {
            throw new IllegalStateException("Unsupported or unreadable texture image: " + textureFile);
        }
        return decoded;
    }

    /**
     * Attempts to decode an image file via {@link ImageIO} and normalize it to
     * {@link BufferedImage#TYPE_INT_ARGB}, returning {@code null} when no ImageIO reader recognizes
     * the format.
     *
     * @param textureFile texture image file
     * @return decoded {@code TYPE_INT_ARGB} image, or {@code null} if format is unsupported by ImageIO
     */
    public static BufferedImage tryReadImageAsArgb(final Path textureFile) {
        final BufferedImage decoded;
        try {
            decoded = ImageIO.read(textureFile.toFile());
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to read texture PNG: " + textureFile, failure);
        }
        if (decoded == null) {
            return null;
        }
        return ensureIntArgb(decoded);
    }

    /**
     * Encodes {@code image} as PNG to a sibling temp file and replaces {@code targetFile}
     * atomically (falling back to non-atomic replacement where the filesystem requires it).
     *
     * @param targetFile target PNG path
     * @param image image to write
     */
    public static void writePngAtomically(final Path targetFile, final BufferedImage image) {
        final Path parent = targetFile.getParent();
        if (parent == null) {
            throw new IllegalStateException("Texture target file has no parent directory: " + targetFile);
        }
        Path tempFile = null;
        try {
            tempFile = Files.createTempFile(parent, ".turboism-edge-color-", ".png");
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(tempFile))) {
                if (!FastPngEncoder.writeLosslessIfSupported(image, out) && !ImageIO.write(image, "png", out)) {
                    throw new IllegalStateException("No PNG ImageIO writer available for texture write-back.");
                }
            }
            AtomicMoves.move(
                    tempFile,
                    targetFile,
                    AtomicMoves.Atomicity.FALLBACK_NON_ATOMIC,
                    AtomicMoves.ExistingTarget.REPLACE_EXISTING);
            tempFile = null;
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to atomically write extended texture PNG: " + targetFile, failure);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp file after failure.
                }
            }
        }
    }
}

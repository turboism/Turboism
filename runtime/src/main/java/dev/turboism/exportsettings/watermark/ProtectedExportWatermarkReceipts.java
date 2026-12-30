package dev.turboism.exportsettings.watermark;

import dev.turboism.core.io.Sha256;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lightweight in-memory watermark pre-verification receipts shared between post-export hardening
 * and staging validation.
 *
 * <p>Allows staging validation to verify written artifacts via constant-byte PNG structural checks
 * and {@code .moc3} SHA-256 integrity checks without re-decoding full textures or re-parsing
 * {@code .moc3} geometry, while falling back to full disk decoding on any missing or mismatched
 * receipt.</p>
 */
public final class ProtectedExportWatermarkReceipts {

    /** Standard 8-byte PNG file signature. */
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    /** Standard 12-byte PNG trailing {@code IEND} chunk (length 0 + type IEND + CRC32). */
    private static final byte[] PNG_IEND_CHUNK = {
        0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, (byte) 0xAE, 0x42, 0x60, (byte) 0x82
    };

    private static final long PNG_MIN_STRUCTURAL_BYTES = PNG_SIGNATURE.length + PNG_IEND_CHUNK.length;

    private ProtectedExportWatermarkReceipts() {}

    /**
     * Pre-verified geometric watermark integrity receipt recorded when hardening wrote a {@code .moc3}.
     *
     * @param path normalized path of the staged {@code .moc3} file
     * @param fileSizeBytes exact written byte length
     * @param sha256Hex lowercase SHA-256 hex digest of the written bytes
     */
    public record MocReceipt(Path path, long fileSizeBytes, String sha256Hex) {
        /**
         * Validates and normalizes the receipt fields.
         *
         * @param path normalized path of the staged {@code .moc3} file
         * @param fileSizeBytes exact written byte length
         * @param sha256Hex lowercase SHA-256 hex digest of the written bytes
         */
        public MocReceipt {
            path = Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
            if (fileSizeBytes <= 0L) {
                throw new IllegalArgumentException("fileSizeBytes must be positive: " + fileSizeBytes);
            }
            sha256Hex = Objects.requireNonNull(sha256Hex, "sha256Hex");
            if (sha256Hex.isBlank()) {
                throw new IllegalArgumentException("sha256Hex must not be blank");
            }
        }
    }

    /**
     * Immutable bundle of pre-verified texture and {@code .moc3} receipts for one hardening pass.
     *
     * @param textureSizes map from normalized staged PNG path to exact written byte size
     * @param mocReceipts map from normalized staged {@code .moc3} path to integrity receipt
     */
    public record ReceiptSet(Map<Path, Long> textureSizes, Map<Path, MocReceipt> mocReceipts) {
        /** Empty receipt set requiring full disk verification. */
        public static final ReceiptSet EMPTY = new ReceiptSet(Map.of(), Map.of());

        /**
         * Normalizes map keys and defensively copies entries.
         *
         * @param textureSizes map from normalized staged PNG path to exact written byte size
         * @param mocReceipts map from normalized staged {@code .moc3} path to integrity receipt
         */
        public ReceiptSet {
            textureSizes = normalizeTextureSizes(textureSizes);
            mocReceipts = normalizeMocReceipts(mocReceipts);
        }

        private static Map<Path, Long> normalizeTextureSizes(final Map<Path, Long> input) {
            if (input == null || input.isEmpty()) {
                return Map.of();
            }
            final Map<Path, Long> normalized = new LinkedHashMap<>(input.size());
            for (Map.Entry<Path, Long> entry : input.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0L) {
                    normalized.put(entry.getKey().toAbsolutePath().normalize(), entry.getValue());
                }
            }
            return Map.copyOf(normalized);
        }

        private static Map<Path, MocReceipt> normalizeMocReceipts(final Map<Path, MocReceipt> input) {
            if (input == null || input.isEmpty()) {
                return Map.of();
            }
            final Map<Path, MocReceipt> normalized = new LinkedHashMap<>(input.size());
            for (Map.Entry<Path, MocReceipt> entry : input.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    normalized.put(entry.getKey().toAbsolutePath().normalize(), entry.getValue());
                }
            }
            return Map.copyOf(normalized);
        }
    }

    /**
     * Records final on-disk size and SHA-256 integrity receipts after textures and {@code .moc3} are flushed.
     *
     * @param mocPath staged {@code .moc3} path
     * @param expectedMocLength expected written {@code .moc3} byte length
     * @param mocSha256Hex SHA-256 hex digest of the written {@code .moc3} bytes, or {@code null} when not pre-verified
     * @param geoPreVerified whether geometric watermark pre-verification succeeded in memory
     * @param textureCandidates normalized paths of PNG textures pre-verified in memory
     * @return immutable receipt bundle for staging validation
     * @throws IOException if file metadata cannot be read
     */
    public static ReceiptSet recordWrittenReceipts(
            final Path mocPath,
            final long expectedMocLength,
            final String mocSha256Hex,
            final boolean geoPreVerified,
            final List<Path> textureCandidates)
            throws IOException {
        final Map<Path, Long> textureSizes = new LinkedHashMap<>();
        if (textureCandidates != null) {
            for (Path candidate : textureCandidates) {
                final Path normalized = candidate.toAbsolutePath().normalize();
                if (Files.isRegularFile(normalized)) {
                    final long size = Files.size(normalized);
                    if (size > 0L) {
                        textureSizes.put(normalized, size);
                    }
                }
            }
        }
        final Map<Path, MocReceipt> mocReceipts = new LinkedHashMap<>();
        if (geoPreVerified && mocPath != null && mocSha256Hex != null && !mocSha256Hex.isBlank()) {
            final Path normalizedMoc = mocPath.toAbsolutePath().normalize();
            if (expectedMocLength > 0L
                    && Files.isRegularFile(normalizedMoc)
                    && Files.size(normalizedMoc) == expectedMocLength) {
                mocReceipts.put(normalizedMoc, new MocReceipt(normalizedMoc, expectedMocLength, mocSha256Hex));
            }
        }
        return (textureSizes.isEmpty() && mocReceipts.isEmpty())
                ? ReceiptSet.EMPTY
                : new ReceiptSet(textureSizes, mocReceipts);
    }

    /**
     * Checks whether any staged {@code .png} matches a pre-verified texture receipt via exact file
     * size plus constant-byte 8-byte PNG signature and trailing 12-byte {@code IEND} verification.
     *
     * @param staged normalized staged file paths
     * @param receipts pre-verified watermark receipts
     * @return {@code true} if a staged PNG passes structural receipt verification
     */
    public static boolean hasVerifiedStagedTexture(final Set<Path> staged, final ReceiptSet receipts) {
        if (receipts == null || receipts.textureSizes().isEmpty()) {
            return false;
        }
        for (Path path : staged) {
            if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) {
                continue;
            }
            final Long expectedSize =
                    receipts.textureSizes().get(path.toAbsolutePath().normalize());
            if (expectedSize != null && verifyPngStructure(path, expectedSize)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether {@code bytes} at {@code path} match a recorded {@code .moc3} receipt.
     *
     * @param path staged {@code .moc3} path
     * @param bytes raw {@code .moc3} bytes read from disk
     * @param receipts pre-verified watermark receipts
     * @return {@code true} if length and SHA-256 digest match the recorded receipt
     */
    public static boolean matchesMocReceipt(final Path path, final byte[] bytes, final ReceiptSet receipts) {
        if (receipts == null || receipts.mocReceipts().isEmpty()) {
            return false;
        }
        final MocReceipt receipt =
                receipts.mocReceipts().get(path.toAbsolutePath().normalize());
        if (receipt == null || receipt.fileSizeBytes() != bytes.length) {
            return false;
        }
        return receipt.sha256Hex().equalsIgnoreCase(Sha256.hex(bytes));
    }

    private static boolean verifyPngStructure(final Path path, final long expectedSize) {
        if (expectedSize < PNG_MIN_STRUCTURAL_BYTES) {
            return false;
        }
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            if (channel.size() != expectedSize) {
                return false;
            }
            final byte[] header = new byte[PNG_SIGNATURE.length];
            if (!readFullyAt(channel, 0L, header) || !Arrays.equals(header, PNG_SIGNATURE)) {
                return false;
            }
            final byte[] trailer = new byte[PNG_IEND_CHUNK.length];
            return readFullyAt(channel, expectedSize - PNG_IEND_CHUNK.length, trailer)
                    && Arrays.equals(trailer, PNG_IEND_CHUNK);
        } catch (IOException failure) {
            return false;
        }
    }

    private static boolean readFullyAt(final FileChannel channel, final long position, final byte[] target)
            throws IOException {
        final ByteBuffer buffer = ByteBuffer.wrap(target);
        long offset = position;
        while (buffer.hasRemaining()) {
            final int read = channel.read(buffer, offset);
            if (read < 0) {
                return false;
            }
            offset += read;
        }
        return true;
    }
}

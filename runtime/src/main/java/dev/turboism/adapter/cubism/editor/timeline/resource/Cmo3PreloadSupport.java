package dev.turboism.adapter.cubism.editor.timeline.resource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Off-EDT {@code .cmo3} CAFF archive validation, file fingerprinting, per-version off-EDT preload
 * fallback tracking, and weak-keyed loaded-resource fingerprint registry.
 */
public final class Cmo3PreloadSupport {

    private static final byte[] CAFF_MAGIC = {'C', 'A', 'F', 'F'};
    private static final long MIN_CAFF_HEADER_BYTES = 58L;
    private static final String CMO3_EXTENSION = ".cmo3";

    private static final Set<String> OFF_EDT_PRELOAD_FALLBACK_VERSIONS = ConcurrentHashMap.newKeySet();
    private static final Map<Object, Object> LOADED_FINGERPRINTS = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Validated {@code .cmo3} file metadata captured off-EDT.
     *
     * @param file validated replacement file
     * @param normalizedPath absolute normalized file path
     * @param size file size in bytes
     * @param lastModifiedMillis last modification timestamp in epoch milliseconds
     */
    public record ValidatedCmo3(File file, Path normalizedPath, long size, long lastModifiedMillis) {
        /**
         * Validates that {@code file} and {@code normalizedPath} are non-null.
         *
         * @param file validated replacement file
         * @param normalizedPath absolute normalized file path
         * @param size file size in bytes
         * @param lastModifiedMillis last modification timestamp in epoch milliseconds
         */
        public ValidatedCmo3 {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(normalizedPath, "normalizedPath");
        }
    }

    private Cmo3PreloadSupport() {}

    /**
     * Validates that {@code file} is an existing, readable {@code .cmo3} CAFF archive and captures
     * its off-EDT metadata.
     *
     * @param file candidate {@code .cmo3} model file path
     * @return prevalidated file metadata
     */
    public static ValidatedCmo3 validateCmo3File(final Path file) {
        if (file == null) {
            throw new IllegalArgumentException("Replacement .cmo3 model file must not be null.");
        }
        final Path fileName = file.getFileName();
        if (fileName == null || !fileName.toString().toLowerCase(Locale.ROOT).endsWith(CMO3_EXTENSION)) {
            throw new IllegalArgumentException("Replacement model file must have .cmo3 extension: " + fileName);
        }
        if (!Files.exists(file) || !Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IllegalArgumentException(
                    "Replacement .cmo3 model file does not exist or is unreadable: " + fileName);
        }
        try {
            final long size = Files.size(file);
            if (size < MIN_CAFF_HEADER_BYTES) {
                throw new IllegalArgumentException("Replacement .cmo3 model file is empty or truncated: " + fileName);
            }
            final byte[] header = new byte[CAFF_MAGIC.length];
            try (InputStream in = Files.newInputStream(file)) {
                int offset = 0;
                while (offset < header.length) {
                    final int read = in.read(header, offset, header.length - offset);
                    if (read < 0) {
                        throw new IllegalArgumentException(
                                "Replacement .cmo3 model file has an incomplete header: " + fileName);
                    }
                    offset += read;
                }
            }
            for (int i = 0; i < CAFF_MAGIC.length; i++) {
                if (header[i] != CAFF_MAGIC[i]) {
                    throw new IllegalArgumentException(
                            "Replacement .cmo3 model file does not have a valid CAFF archive header: " + fileName);
                }
            }
            final long lastModifiedMillis = Files.getLastModifiedTime(file).toMillis();
            return new ValidatedCmo3(file.toFile(), file.toAbsolutePath().normalize(), size, lastModifiedMillis);
        } catch (IOException ioError) {
            throw new IllegalArgumentException("Unable to read replacement .cmo3 model file: " + fileName, ioError);
        }
    }

    /**
     * Clears recorded per-version off-EDT preload fallbacks and cached resource fingerprints for
     * isolated unit test runs.
     */
    public static void resetOffEdtPreloadCapabilityForTests() {
        OFF_EDT_PRELOAD_FALLBACK_VERSIONS.clear();
        LOADED_FINGERPRINTS.clear();
    }

    /**
     * Returns whether off-EDT preloading has been marked as requiring EDT fallback for the given
     * Cubism version.
     *
     * @param cubismVersion host Cubism version string
     * @return {@code true} if fallback has been recorded for {@code cubismVersion}
     */
    public static boolean isOffEdtPreloadFallbackRecorded(final String cubismVersion) {
        return cubismVersion != null && OFF_EDT_PRELOAD_FALLBACK_VERSIONS.contains(cubismVersion);
    }

    /**
     * Records that the given Cubism version rejected off-EDT preloading and should fall back to
     * EDT construction/reloading on subsequent operations.
     *
     * @param cubismVersion host Cubism version string
     * @param ignoredFailure runtime failure observed during off-EDT preload
     */
    public static void recordOffEdtPreloadFallbackVersion(
            final String cubismVersion, final RuntimeException ignoredFailure) {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            OFF_EDT_PRELOAD_FALLBACK_VERSIONS.add(cubismVersion);
        }
    }

    /**
     * Returns whether off-EDT preloading is still enabled for the given Cubism version.
     *
     * @param cubismVersion host Cubism version string
     * @return {@code true} when off-EDT preloading has not fallen back for this version
     */
    public static boolean isOffEdtPreloadAllowed(final String cubismVersion) {
        return cubismVersion == null || !OFF_EDT_PRELOAD_FALLBACK_VERSIONS.contains(cubismVersion);
    }

    /**
     * Captures file metadata for {@code path}, returning {@code null} on I/O failure.
     *
     * @param path file path to measure
     * @return captured metadata, or {@code null} if attributes could not be read
     */
    public static ValidatedCmo3 captureMetadataQuietly(final Path path) {
        try {
            return new ValidatedCmo3(
                    path.toFile(),
                    path.toAbsolutePath().normalize(),
                    Files.size(path),
                    Files.getLastModifiedTime(path).toMillis());
        } catch (IOException ignored) {
            return null;
        }
    }

    /**
     * Returns the last loaded fingerprint token tracked for {@code resourceRef}.
     *
     * @param resourceRef host resource reference
     * @return last recorded fingerprint token, or {@code null} if unknown
     */
    public static Object getLoadedFingerprint(final Object resourceRef) {
        if (resourceRef == null) {
            return null;
        }
        return LOADED_FINGERPRINTS.get(resourceRef);
    }

    /**
     * Records {@code fingerprint} as the loaded fingerprint token for {@code resourceRef}.
     *
     * @param resourceRef host resource reference
     * @param fingerprint loaded file fingerprint token
     */
    public static void recordLoadedFingerprint(final Object resourceRef, final Object fingerprint) {
        if (resourceRef != null && fingerprint != null) {
            LOADED_FINGERPRINTS.put(resourceRef, fingerprint);
        }
    }

    /**
     * Updates or removes the loaded fingerprint token tracked for {@code resourceRef}.
     *
     * @param resourceRef host resource reference
     * @param fingerprint loaded file fingerprint token, or {@code null} to remove any tracked entry
     */
    public static void updateLoadedFingerprint(final Object resourceRef, final Object fingerprint) {
        if (resourceRef == null) {
            return;
        }
        if (fingerprint != null) {
            LOADED_FINGERPRINTS.put(resourceRef, fingerprint);
        } else {
            LOADED_FINGERPRINTS.remove(resourceRef);
        }
    }
}

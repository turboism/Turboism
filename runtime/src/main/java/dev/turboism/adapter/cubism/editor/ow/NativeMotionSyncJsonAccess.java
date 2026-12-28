package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reusable standalone {@code .motionsync3.json} formatting and parsing accessor decoupled from
 * {@code EditorMocExportAccess}'s full MOC3 export flow.
 *
 * <p>Uses {@link MotionSyncPresetsOwHostProfile} for all host codec symbols, handling both the
 * legacy 2-argument parser ({@code 5.0.00–5.3.03}) and the logger-aware 3-argument parser
 * ({@code 5.3.04–5.3.05}) without opening modal UI dialogs.</p>
 */
public final class NativeMotionSyncJsonAccess {

    private static final int MAX_JSON_BYTES = CubismMocExport.MAX_MOTION_SYNC_JSON_CHARS * 2;

    private NativeMotionSyncJsonAccess() {}

    /**
     * Validates a formatted {@code .motionsync3.json} string produced by Cubism's native formatter.
     *
     * @param rawValue return value from the host formatter
     * @return validated non-blank JSON text, or empty when the host returned blank/null
     */
    public static Optional<String> validateFormattedMotionSyncJson(final Object rawValue) {
        if (!(rawValue instanceof String json) || json.isBlank()) {
            return Optional.empty();
        }
        if (json.length() > CubismMocExport.MAX_MOTION_SYNC_JSON_CHARS) {
            throw new IllegalStateException("Official exporter returned oversized MotionSync JSON.");
        }
        return Optional.of(json);
    }

    /**
     * Formats a list of host {@code CMotionSyncSettingSource} instances into standard
     * {@code .motionsync3.json} text using the externalized host codec singleton.
     *
     * @param profile reviewed host profile
     * @param hostLoader class loader containing Cubism host classes
     * @param nativeSources list of host {@code CMotionSyncSettingSource} instances
     * @return formatted JSON text, or empty if the source list is empty or formatter returned blank
     */
    static Optional<String> formatSources(
            final MotionSyncPresetsOwHostProfile profile, final ClassLoader hostLoader, final List<?> nativeSources) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(nativeSources, "nativeSources");
        if (nativeSources.isEmpty()) {
            return Optional.empty();
        }
        try {
            final Class<?> codecClass = loadHostClass(profile.jsonCodecClass(), hostLoader);
            final Object singleton = readStaticField(codecClass, profile.jsonCodecSingletonField());
            final Method formatMethod =
                    HostHandleBinder.publicMethod(codecClass, profile.jsonCodecFormatMethod(), List.class);
            final Object formatted = HostHandleBinder.invokeMethod(formatMethod, singleton, nativeSources);
            return validateFormattedMotionSyncJson(formatted);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to format standalone .motionsync3.json via host codec.", failure);
        }
    }

    /**
     * Validates raw UTF-8 {@code .motionsync3.json} bytes and stages them into a temporary file on
     * the calling thread so host-thread parsing never performs temp-file I/O on the Swing EDT.
     *
     * @param jsonBytes UTF-8 {@code .motionsync3.json} payload
     * @return path to the newly written temporary {@code .motionsync3.json} file (caller must delete)
     */
    static Path stageJsonBytesToTempFile(final byte[] jsonBytes) {
        Objects.requireNonNull(jsonBytes, "jsonBytes");
        if (jsonBytes.length == 0) {
            throw new IllegalArgumentException("MotionSync JSON payload must not be empty.");
        }
        if (jsonBytes.length > MAX_JSON_BYTES) {
            throw new IllegalArgumentException(
                    "MotionSync JSON payload exceeds maximum size of " + MAX_JSON_BYTES + " bytes.");
        }
        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("turboism-motionsync-import-", ".motionsync3.json");
            Files.write(tempFile, jsonBytes);
            return tempFile;
        } catch (IOException io) {
            deleteQuietly(tempFile);
            throw new IllegalStateException("Failed to stage standalone .motionsync3.json for parsing.", io);
        }
    }

    /**
     * Parses raw UTF-8 {@code .motionsync3.json} bytes into host {@code CMotionSyncSettingSource}
     * objects without opening modal UI dialogs.
     *
     * @param profile reviewed host profile
     * @param hostLoader class loader containing Cubism host classes
     * @param jsonBytes UTF-8 {@code .motionsync3.json} payload
     * @return parsed list of host {@code CMotionSyncSettingSource} objects
     */
    static List<?> parseJsonBytes(
            final MotionSyncPresetsOwHostProfile profile, final ClassLoader hostLoader, final byte[] jsonBytes) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(hostLoader, "hostLoader");
        final Path tempFile = stageJsonBytesToTempFile(jsonBytes);
        try {
            return parseJsonFile(profile, hostLoader, tempFile);
        } finally {
            deleteQuietly(tempFile);
        }
    }

    static void deleteQuietly(final Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // Best-effort cleanup of temp staging file.
            }
        }
    }

    /**
     * Parses a {@code .motionsync3.json} file on disk into host {@code CMotionSyncSettingSource}
     * objects without opening modal UI dialogs.
     *
     * @param profile reviewed host profile
     * @param hostLoader class loader containing Cubism host classes
     * @param jsonFile path to the {@code .motionsync3.json} file
     * @return parsed list of host {@code CMotionSyncSettingSource} objects
     */
    static List<?> parseJsonFile(
            final MotionSyncPresetsOwHostProfile profile, final ClassLoader hostLoader, final Path jsonFile) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(jsonFile, "jsonFile");
        if (!Files.isRegularFile(jsonFile)) {
            throw new IllegalArgumentException("MotionSync JSON file does not exist: " + jsonFile);
        }
        try {
            final Class<?> codecClass = loadHostClass(profile.jsonCodecClass(), hostLoader);
            final Object singleton = readStaticField(codecClass, profile.jsonCodecSingletonField());
            final Object rawResult;
            if (profile.usesParseLogger()) {
                final Class<?> loggerType = loadHostClass(profile.jsonParseLoggerType(), hostLoader);
                final Class<?> loggerHolderClass = loadHostClass(profile.jsonParseLoggerHolderClass(), hostLoader);
                final Object loggerHolder = readStaticField(loggerHolderClass, profile.jsonParseLoggerHolderField());
                final Method loggerGetter =
                        HostHandleBinder.publicMethod(loggerHolderClass, profile.jsonParseLoggerGetter());
                final Object logger = HostHandleBinder.invokeMethod(loggerGetter, loggerHolder);
                final Method parseMethod = HostHandleBinder.publicMethod(
                        codecClass, profile.jsonCodecParseMethod(), File.class, loggerType, boolean.class);
                rawResult =
                        HostHandleBinder.invokeMethod(parseMethod, singleton, jsonFile.toFile(), logger, Boolean.FALSE);
            } else {
                final Method parseMethod = HostHandleBinder.publicMethod(
                        codecClass, profile.jsonCodecParseMethod(), File.class, boolean.class);
                rawResult = HostHandleBinder.invokeMethod(parseMethod, singleton, jsonFile.toFile(), Boolean.FALSE);
            }
            if (!(rawResult instanceof List<?> parsed)) {
                throw new IllegalArgumentException(
                        "Failed to parse .motionsync3.json; payload is invalid or unsupported.");
            }
            return parsed;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Failed to parse standalone .motionsync3.json via host codec.", failure);
        }
    }

    /**
     * Writes formatted JSON text atomically to a target path in UTF-8.
     *
     * @param outputPath destination path
     * @param json formatted JSON text
     */
    static void writeJsonFile(final Path outputPath, final String json) {
        Objects.requireNonNull(outputPath, "outputPath");
        Objects.requireNonNull(json, "json");
        try {
            final Path parent = outputPath.toAbsolutePath().getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            Files.writeString(outputPath, json, StandardCharsets.UTF_8);
        } catch (IOException io) {
            throw new IllegalStateException("Failed to write .motionsync3.json to " + outputPath, io);
        }
    }

    private static Class<?> loadHostClass(final String internalOrBinaryName, final ClassLoader hostLoader)
            throws ClassNotFoundException {
        return hostLoader.loadClass(internalOrBinaryName.replace('/', '.'));
    }

    private static Object readStaticField(final Class<?> owner, final String fieldName)
            throws ReflectiveOperationException {
        final Field field = HostHandleBinder.declaredField(owner, fieldName);
        field.setAccessible(true);
        return field.get(null);
    }
}

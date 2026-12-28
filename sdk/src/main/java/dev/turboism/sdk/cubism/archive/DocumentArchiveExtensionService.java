package dev.turboism.sdk.cubism.archive;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Event-driven service for reading and writing UTF-8 JSON extension entries stored under
 * {@code turboism/<namespace>.json} inside Cubism document archives ({@code .cmo3}, {@code .can3},
 * {@code .tcmo3}, {@code .tcan3}, and standalone runtime {@code .tmoc3} packages).
 *
 * <p>Extension entries never modify Cubism's native {@code main_xml} payload. When
 * {@link DocumentArchiveSettings#writeConfigToProjectFile()} is disabled, staged writes are not
 * embedded into saved project archives so plugins can cleanly fall back to external storage.</p>
 */
@CubismEditor(from = "5.0.00")
public interface DocumentArchiveExtensionService {

    /** Canonical archive entry prefix for all Turboism extension entries. */
    String ENTRY_PREFIX = "turboism/";

    /** Canonical archive entry suffix for all Turboism extension entries. */
    String ENTRY_SUFFIX = ".json";

    /** Maximum UTF-8 byte length permitted for a single archive extension entry (1 MiB). */
    int MAX_ENTRY_BYTES = 1024 * 1024;

    /** Pattern matching valid lowercase namespace identifiers. */
    Pattern NAMESPACE_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");

    /**
     * Validates a namespace and builds its canonical archive entry path {@code turboism/<namespace>.json}.
     *
     * @param namespace plugin extension namespace (for example {@code "mirror-relation"})
     * @return validated archive entry path
     * @throws IllegalArgumentException when {@code namespace} is null, blank, or contains illegal characters
     */
    static String entryPathForNamespace(final String namespace) {
        final String validated = validateNamespace(namespace);
        return ENTRY_PREFIX + validated + ENTRY_SUFFIX;
    }

    /**
     * Validates a namespace identifier for {@code turboism/<namespace>.json}.
     *
     * @param namespace candidate namespace
     * @return the validated namespace
     * @throws IllegalArgumentException when {@code namespace} is invalid
     */
    static String validateNamespace(final String namespace) {
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalArgumentException("Archive extension namespace must not be null or blank.");
        }
        if (namespace.contains("..") || namespace.contains("/") || namespace.contains("\\")) {
            throw new IllegalArgumentException(
                    "Archive extension namespace must not contain path separators: " + namespace);
        }
        if (!NAMESPACE_PATTERN.matcher(namespace).matches()) {
            throw new IllegalArgumentException(
                    "Archive extension namespace must match " + NAMESPACE_PATTERN.pattern() + ": " + namespace);
        }
        return namespace;
    }

    /**
     * Validates an archive entry path against the canonical {@code turboism/<namespace>.json} format.
     *
     * @param entryPath candidate archive entry path
     * @return the validated entry path
     * @throws IllegalArgumentException when {@code entryPath} is invalid or attempts path traversal
     */
    static String validateEntryPath(final String entryPath) {
        if (entryPath == null || !entryPath.startsWith(ENTRY_PREFIX) || !entryPath.endsWith(ENTRY_SUFFIX)) {
            throw new IllegalArgumentException(
                    "Archive extension entry path must match turboism/<namespace>.json: " + entryPath);
        }
        final String namespace = entryPath.substring(ENTRY_PREFIX.length(), entryPath.length() - ENTRY_SUFFIX.length());
        validateNamespace(namespace);
        return entryPath;
    }

    /**
     * Validates that a UTF-8 JSON payload does not exceed {@link #MAX_ENTRY_BYTES}.
     *
     * @param jsonUtf8 UTF-8 JSON content
     * @return UTF-8 encoded bytes of {@code jsonUtf8}
     * @throws NullPointerException when {@code jsonUtf8} is null
     * @throws IllegalArgumentException when encoded bytes exceed {@link #MAX_ENTRY_BYTES}
     */
    static byte[] validatePayloadUtf8(final String jsonUtf8) {
        Objects.requireNonNull(jsonUtf8, "jsonUtf8");
        final byte[] bytes = jsonUtf8.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_ENTRY_BYTES) {
            throw new IllegalArgumentException("Archive extension entry exceeds maximum size of " + MAX_ENTRY_BYTES
                    + " bytes (actual: " + bytes.length + ").");
        }
        return bytes;
    }

    /**
     * Reads the UTF-8 JSON extension entry for {@code documentId} and {@code namespace}, if present.
     *
     * @param documentId active or open document/model identifier
     * @param namespace extension namespace (mapped to {@code turboism/<namespace>.json})
     * @return UTF-8 JSON content when present in the document archive or staged cache
     */
    Optional<String> readUtf8(String documentId, String namespace);

    /**
     * Stages UTF-8 JSON extension content for {@code documentId} under {@code turboism/<namespace>.json}.
     *
     * @param documentId active or open document/model identifier
     * @param namespace extension namespace (mapped to {@code turboism/<namespace>.json})
     * @param jsonUtf8 UTF-8 JSON payload (must not exceed {@link #MAX_ENTRY_BYTES})
     */
    void writeUtf8(String documentId, String namespace, String jsonUtf8);

    /**
     * Removes any staged or cached extension entry for {@code documentId} and {@code namespace}.
     *
     * @param documentId active or open document/model identifier
     * @param namespace extension namespace
     */
    void remove(String documentId, String namespace);

    /**
     * Returns the current document archive persistence settings snapshot.
     *
     * @return current settings
     */
    DocumentArchiveSettings settings();

    /**
     * Subscribes to immediate event-driven notifications when document archive settings change.
     *
     * @param listener consumer receiving the updated {@link DocumentArchiveSettings}
     * @return registration handle whose {@link Registration#close()} unsubscribes the listener
     */
    Registration onSettingsChanged(Consumer<DocumentArchiveSettings> listener);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton
     */
    static DocumentArchiveExtensionService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}. */
    enum Unavailable implements DocumentArchiveExtensionService {
        /** Shared unavailable instance. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Optional<String> readUtf8(final String documentId, final String namespace) {
            throw unavailable();
        }

        @Override
        public void writeUtf8(final String documentId, final String namespace, final String jsonUtf8) {
            throw unavailable();
        }

        @Override
        public void remove(final String documentId, final String namespace) {
            throw unavailable();
        }

        @Override
        public DocumentArchiveSettings settings() {
            return DocumentArchiveSettings.DEFAULT;
        }

        @Override
        public Registration onSettingsChanged(final Consumer<DocumentArchiveSettings> listener) {
            throw unavailable();
        }

        private static UnsupportedOperationException unavailable() {
            return new UnsupportedOperationException("documentArchiveExtensionService is not available");
        }
    }
}

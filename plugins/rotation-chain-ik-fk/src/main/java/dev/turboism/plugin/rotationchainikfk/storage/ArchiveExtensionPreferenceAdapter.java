package dev.turboism.plugin.rotationchainikfk.storage;

import java.util.Objects;
import java.util.Optional;

/**
 * Optional {@link PreferenceStorageAdapter} backed by project archive extension entries
 * ({@code turboism/rotation-chain-ik-fk.json} in {@code .cmo3}/{@code .can3}, PR #1668).
 *
 * <p>Decoupled via {@link ArchiveExtensionBridge} so this plugin compiles cleanly before PR #1668
 * merges and activates seamlessly once an archive extension bridge is provided at runtime.</p>
 */
public final class ArchiveExtensionPreferenceAdapter implements PreferenceStorageAdapter {

    /** Stable adapter ID for project archive extension storage. */
    public static final String ADAPTER_ID = "archive-extension";

    /** Standard extension entry namespace under {@code turboism/<namespace>.json}. */
    public static final String ARCHIVE_NAMESPACE = "rotation-chain-ik-fk";

    /**
     * Bridge interface abstracting the {@code .cmo3}/{@code .can3} archive extension entry API
     * (PR #1668 {@code DocumentArchiveExtensionService}).
     */
    public interface ArchiveExtensionBridge {

        /**
         * Reports whether archive extension entry persistence is currently available and enabled.
         *
         * @return {@code true} when archive extension entries can be read and written
         */
        boolean isAvailable();

        /**
         * Reads the UTF-8 JSON entry for {@code namespace} from the archive associated with
         * {@code modelGuid}.
         *
         * @param modelGuid owning model GUID
         * @param namespace archive entry namespace (for example {@value #ARCHIVE_NAMESPACE})
         * @return raw UTF-8 JSON text when present, or empty
         */
        Optional<String> readEntry(String modelGuid, String namespace);

        /**
         * Writes the UTF-8 JSON entry for {@code namespace} to the archive associated with
         * {@code modelGuid}.
         *
         * @param modelGuid owning model GUID
         * @param namespace archive entry namespace
         * @param json UTF-8 JSON payload
         * @return {@code true} when write succeeded
         */
        boolean writeEntry(String modelGuid, String namespace, String json);

        /**
         * Removes the UTF-8 JSON entry for {@code namespace} from the archive associated with
         * {@code modelGuid}.
         *
         * @param modelGuid owning model GUID
         * @param namespace archive entry namespace
         * @return {@code true} when removal succeeded
         */
        boolean removeEntry(String modelGuid, String namespace);
    }

    private final ArchiveExtensionBridge bridge;

    /**
     * Creates a new {@code ArchiveExtensionPreferenceAdapter} backed by {@code bridge}.
     *
     * @param bridge archive extension bridge implementation
     */
    public ArchiveExtensionPreferenceAdapter(final ArchiveExtensionBridge bridge) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
    }

    /**
     * Returns a fail-closed unavailable adapter used when PR #1668's archive extension service is
     * not present in the running host.
     *
     * @return unavailable archive adapter
     */
    public static ArchiveExtensionPreferenceAdapter unavailable() {
        return new ArchiveExtensionPreferenceAdapter(UnavailableBridge.INSTANCE);
    }

    @Override
    public String adapterId() {
        return ADAPTER_ID;
    }

    @Override
    public boolean isAvailable() {
        return bridge.isAvailable();
    }

    @Override
    public Optional<String> readJson(final String modelGuid) {
        if (!isAvailable() || modelGuid == null || modelGuid.isBlank()) {
            return Optional.empty();
        }
        return bridge.readEntry(modelGuid, ARCHIVE_NAMESPACE);
    }

    @Override
    public boolean writeJson(final String modelGuid, final String json) {
        if (!isAvailable() || modelGuid == null || modelGuid.isBlank() || json == null) {
            return false;
        }
        return bridge.writeEntry(modelGuid, ARCHIVE_NAMESPACE, json);
    }

    @Override
    public boolean delete(final String modelGuid) {
        if (!isAvailable() || modelGuid == null || modelGuid.isBlank()) {
            return false;
        }
        return bridge.removeEntry(modelGuid, ARCHIVE_NAMESPACE);
    }

    private enum UnavailableBridge implements ArchiveExtensionBridge {
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Optional<String> readEntry(final String modelGuid, final String namespace) {
            return Optional.empty();
        }

        @Override
        public boolean writeEntry(final String modelGuid, final String namespace, final String json) {
            return false;
        }

        @Override
        public boolean removeEntry(final String modelGuid, final String namespace) {
            return false;
        }
    }
}

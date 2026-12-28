package dev.turboism.plugin.rotationchainikfk.storage;

import java.util.Optional;

/**
 * Pluggable persistence backend adapter for per-model {@link RotationChainPreferences} JSON.
 *
 * <p>Default persistence writes to {@code StorageRoot.DATA} via
 * {@link ExternalDataPreferenceAdapter}. When the {@code .cmo3}/{@code .can3} archive extension
 * entry service (PR #1668) is available at runtime, {@link ArchiveExtensionPreferenceAdapter}
 * enables optional seamless switching to project-embedded extension entries.</p>
 */
public interface PreferenceStorageAdapter {

    /**
     * Returns the stable adapter identifier.
     *
     * @return non-blank adapter ID
     */
    String adapterId();

    /**
     * Reports whether this persistence backend is currently available in the running host.
     *
     * @return {@code true} when reads and writes are supported
     */
    boolean isAvailable();

    /**
     * Reads raw UTF-8 JSON preferences for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return raw UTF-8 JSON text when present, or empty
     */
    Optional<String> readJson(String modelGuid);

    /**
     * Writes raw UTF-8 JSON preferences atomically for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @param json UTF-8 JSON payload
     * @return {@code true} when the write succeeded
     */
    boolean writeJson(String modelGuid, String json);

    /**
     * Removes any persisted preference entry for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return {@code true} when removal succeeded or entry was already absent
     */
    boolean delete(String modelGuid);
}

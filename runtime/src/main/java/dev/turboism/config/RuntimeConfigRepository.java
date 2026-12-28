package dev.turboism.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.PathLocks;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Single Runtime-owned authority for the canonical global config document. */
public final class RuntimeConfigRepository {
    private static final ObjectMapper JSON = RuntimeJson.strict();
    private static final RuntimeConfigValidator VALIDATOR = new RuntimeConfigValidator();
    private static final ConcurrentHashMap<Path, CachedSnapshot> CACHE = new ConcurrentHashMap<>();
    private static final long MAX_BYTES = 64L * 1024L;
    private static final String CONFIG_FILE_NAME = "config.json";
    /** Document schema version this repository writes on first use. */
    private static final int CONFIG_SCHEMA_VERSION = 1;
    /** Plugin IDs are dotted segments of lowercase letters, digits, and dashes. */
    private static final String PLUGIN_ID_PATTERN = "^[a-z][a-z0-9-]*(?:\\.[a-z][a-z0-9-]*)+$";
    /** Fresh documents name the default runtime worktree explicitly. */
    private static final String DEFAULT_WORKTREE_ID = "turboism-runtime";

    private static final String DEFAULT_PLUGIN_DIRECTORY = "plugins";
    private static final String DEFAULT_LOG_LEVEL = "INFO";
    /** A fresh profile launches on the bundled Java; nothing provisions a GraalVM runtime. */
    private static final String DEFAULT_CUBISM_JVM = "bundled";

    /**
     * {@code config.json} keeps the pre-migration tolerance for file systems that refuse
     * {@code ATOMIC_MOVE} (removable and network homes), and inherits the home directory's
     * permission model.
     */
    private static final WriteOptions CONFIG_WRITE =
            WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED);

    private final Path home;
    private final Path configPath;
    private final Object lock;
    private final Consumer<String> diagnostic;
    private final ConfinedPaths.AncestorProbe probe;
    private final ConfinedPaths.AttributeReader attributeReader;

    /**
     * Creates a new {@code RuntimeConfigRepository} instance.
     *
     * @param requestedHome the requested home
     * @param diagnostic the diagnostic
     */
    public RuntimeConfigRepository(final Path requestedHome, final Consumer<String> diagnostic) {
        this(requestedHome, diagnostic, ConfinedPaths.SYSTEM_PROBE, null);
    }

    RuntimeConfigRepository(
            final Path requestedHome,
            final Consumer<String> diagnostic,
            final ConfinedPaths.AncestorProbe probe,
            final ConfinedPaths.AttributeReader attributeReader) {
        home = ConfinedPaths.normalize(Objects.requireNonNull(requestedHome, "requestedHome"));
        configPath = home.resolve(CONFIG_FILE_NAME).normalize();
        if (!configPath.startsWith(home)) throw new IllegalArgumentException("config path escapes Turboism home");
        lock = PathLocks.forPath(configPath);
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.probe = Objects.requireNonNull(probe, "probe");
        this.attributeReader = attributeReader;
    }

    /**
     * Reads the canonical config document, materializing the defaults on first use.
     *
     * <p>When {@code config.json} does not exist it is created from {@link #defaults()} through the
     * same bounded, symlink-rejecting atomic write path as {@link #update}; there is deliberately
     * no in-memory fallback, so a creation failure surfaces rather than being papered over. A
     * persisted locale the validator does not allow is dropped from the returned document and
     * reported as {@code RUNTIME_CONFIG_BAD_LOCALE}, leaving the file on disk untouched.</p>
     *
     * @return a detached document; mutating it does not affect the file or other readers
     * @throws IllegalStateException if the file is a symlink, not a regular file, larger than 64
     *     KiB, unparseable, schema-invalid, or could not be created
     */
    public ObjectNode read() {
        synchronized (lock) {
            if (!Files.exists(configPath, LinkOption.NOFOLLOW_LINKS)) {
                CACHE.remove(configPath);
                // First canonical read materializes the defaults through the same
                // bounded, pretty-JSON, symlink-rejecting atomic write path used by
                // update(); a creation failure stays observable as
                // RUNTIME_CONFIG_WRITE_FAILED with no in-memory fallback.
                final ObjectNode created = defaults();
                writeLocked(created);
                return created;
            }
            return readSnapshotLocked(null).document().deepCopy();
        }
    }

    /**
     * @return an immutable set of the plugin IDs the operator has switched off; empty when none
     *     are disabled. Reflects the file as of this call — it is not a live view.
     * @throws IllegalStateException under the same conditions as {@link #read()}
     */
    public Set<String> disabledPlugins() {
        synchronized (lock) {
            if (!Files.exists(configPath, LinkOption.NOFOLLOW_LINKS)) {
                CACHE.remove(configPath);
                final ObjectNode created = defaults();
                writeLocked(created);
                return extractDisabledPlugins(created);
            }
            return readSnapshotLocked(null).disabledPlugins();
        }
    }

    /**
     * @return whether {@code safeMode} is persisted as {@code true} in {@code config.json}
     * @throws IllegalStateException under the same conditions as {@link #read()}
     */
    public boolean safeMode() {
        return read().path(RuntimeConfigKeys.SAFE_MODE).asBoolean(false);
    }

    /**
     * Updates only {@code safeMode} in {@code config.json} without modifying {@code disabledPlugins}
     * or any other configured field.
     *
     * @param enabled desired persisted Safe Mode state
     * @throws IllegalStateException if the resulting document fails validation or cannot be written
     */
    public void setSafeMode(final boolean enabled) {
        update(root -> {
            root.put(RuntimeConfigKeys.SAFE_MODE, enabled);
            return root;
        });
    }

    /**
     * Adds or removes a plugin ID from the persisted disable list, rewriting the list in sorted
     * order so the file stays stable across edits. Enabling a plugin that was never disabled and
     * disabling one already disabled are both no-op writes rather than errors.
     *
     * @param pluginId dotted lowercase plugin ID, validated before anything is written
     * @param enabled true to remove the ID from the disable list, false to add it
     * @throws IllegalArgumentException if {@code pluginId} is null or not a well-formed plugin ID
     * @throws IllegalStateException if the resulting document fails validation or cannot be written
     */
    public void setPluginEnabled(final String pluginId, final boolean enabled) {
        update(root -> {
            final Set<String> ids = new HashSet<>();
            requirePluginId(pluginId);
            root.path(RuntimeConfigKeys.DISABLED_PLUGINS).forEach(value -> ids.add(value.textValue()));
            if (enabled) ids.remove(pluginId);
            else ids.add(pluginId);
            final ArrayNode values = root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS);
            ids.stream().sorted().forEach(values::add);
            return root;
        });
    }

    /**
     * Adds or removes all specified plugin IDs from the persisted disable list in a single atomic
     * config update, preserving sorted order and rejecting any invalid ID before writing.
     *
     * @param pluginIds dotted lowercase plugin IDs to enable or disable
     * @param enabled true to remove the IDs from the disable list, false to add them
     * @throws NullPointerException if {@code pluginIds} is null
     * @throws IllegalArgumentException if any plugin ID is null or malformed
     * @throws IllegalStateException if the resulting document fails validation or cannot be written
     */
    public void setPluginsEnabled(final Collection<String> pluginIds, final boolean enabled) {
        Objects.requireNonNull(pluginIds, "pluginIds");
        final Set<String> validated = new LinkedHashSet<>();
        for (final String pluginId : pluginIds) {
            requirePluginId(pluginId);
            validated.add(pluginId);
        }
        if (validated.isEmpty()) {
            return;
        }
        update(root -> {
            final Set<String> ids = new HashSet<>();
            root.path(RuntimeConfigKeys.DISABLED_PLUGINS).forEach(value -> ids.add(value.textValue()));
            if (enabled) {
                ids.removeAll(validated);
            } else {
                ids.addAll(validated);
            }
            final ArrayNode values = root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS);
            ids.stream().sorted().forEach(values::add);
            return root;
        });
    }

    /**
     * Adds all specified plugin IDs to the persisted disable list in a single atomic config update,
     * preserving sorted order and rejecting any invalid ID before writing.
     *
     * @param pluginIds dotted lowercase plugin IDs to disable
     * @throws NullPointerException if {@code pluginIds} is null
     * @throws IllegalArgumentException if any plugin ID is null or malformed
     * @throws IllegalStateException if the resulting document fails validation or cannot be written
     */
    public void disablePlugins(final Collection<String> pluginIds) {
        setPluginsEnabled(pluginIds, false);
    }

    /**
     * Applies a change to the config document under the per-path lock, so concurrent updaters in
     * this JVM serialize rather than clobber one another.
     *
     * <p>The operator is handed a deep copy of the current document and may mutate it freely. The
     * result is validated in strict write mode before any bytes are written, and the write itself
     * is a temp-file-plus-atomic-move, so the file is never left partially written.</p>
     *
     * <p>Values that read-mode tolerance drops (an unsupported {@code locale} or
     * {@code launcher.memoryProfile}) are written back unchanged when the change leaves them
     * untouched, so an unrelated edit cannot destroy a stored value that this build merely does not
     * understand. A change that replaces or removes such a field is treated like any other write:
     * the new value must pass strict validation, and removing the field (including its parent
     * object) still removes it from disk.</p>
     *
     * @param change transformation of the current document; must not return null
     * @return a detached copy of the document as persisted
     * @throws NullPointerException if {@code change} returns null
     * @throws IllegalStateException if the updated document is schema-invalid
     *     ({@code RUNTIME_CONFIG_WRITE_INVALID}), exceeds 64 KiB, or cannot be written
     */
    public ObjectNode update(final UnaryOperator<ObjectNode> change) {
        synchronized (lock) {
            final ToleratedValues tolerated = new ToleratedValues();
            final ObjectNode updated = Objects.requireNonNull(
                    change.apply(readSnapshotLocked(tolerated).document().deepCopy()), "updated");
            restoreToleratedValues(updated, tolerated);
            validateUpdate(updated, tolerated);
            writeLocked(updated);
            return updated.deepCopy();
        }
    }

    /**
     * Writes back the values read-mode tolerance removed, unless the change replaced or removed
     * them. The document handed to the caller never contains those values, so "left absent" and
     * "explicitly removed" are indistinguishable here; preservation wins, because an unrelated edit
     * silently deleting a stored value is the failure this guards against.
     */
    private static void restoreToleratedValues(final ObjectNode updated, final ToleratedValues tolerated) {
        if (tolerated.locale != null && !updated.has(RuntimeConfigKeys.LOCALE)) {
            updated.set(RuntimeConfigKeys.LOCALE, tolerated.locale);
        }
        if (tolerated.launcherGc != null
                && updated.path(RuntimeConfigKeys.LAUNCHER) instanceof ObjectNode launcher
                && !launcher.has(RuntimeConfigKeys.GC)) {
            launcher.set(RuntimeConfigKeys.GC, tolerated.launcherGc);
        }
        if (tolerated.launcherMemoryProfile != null
                && updated.path(RuntimeConfigKeys.LAUNCHER) instanceof ObjectNode launcher
                && !launcher.has(RuntimeConfigKeys.MEMORY_PROFILE)) {
            launcher.set(RuntimeConfigKeys.MEMORY_PROFILE, tolerated.launcherMemoryProfile);
        }
    }

    /**
     * Strict write validation, except that a value already on disk and written back unchanged is
     * exempt: rejecting it would leave installations with a tolerated value unable to save
     * anything. Every other field, including a tolerated field the change replaced, stays strict.
     */
    private void validateUpdate(final ObjectNode updated, final ToleratedValues tolerated) {
        final ObjectNode strict = updated.deepCopy();
        if (tolerated.locale != null && tolerated.locale.equals(strict.get(RuntimeConfigKeys.LOCALE))) {
            strict.remove(RuntimeConfigKeys.LOCALE);
        }
        if (tolerated.launcherGc != null
                && strict.path(RuntimeConfigKeys.LAUNCHER) instanceof ObjectNode launcher
                && tolerated.launcherGc.equals(launcher.get(RuntimeConfigKeys.GC))) {
            launcher.remove(RuntimeConfigKeys.GC);
        }
        if (tolerated.launcherMemoryProfile != null
                && strict.path(RuntimeConfigKeys.LAUNCHER) instanceof ObjectNode launcher
                && tolerated.launcherMemoryProfile.equals(launcher.get(RuntimeConfigKeys.MEMORY_PROFILE))) {
            launcher.remove(RuntimeConfigKeys.MEMORY_PROFILE);
        }
        validate(strict, "RUNTIME_CONFIG_WRITE_INVALID");
    }

    /**
     * @param tolerated when non-null, collects the values that read-mode tolerance removes so an
     *     update can write them back instead of destroying them
     */
    private CachedSnapshot readSnapshotLocked(final ToleratedValues tolerated) {
        if (!Files.exists(configPath, LinkOption.NOFOLLOW_LINKS)) {
            CACHE.remove(configPath);
            return CachedSnapshot.transientDefaults(defaults());
        }
        try {
            rejectSymlinkChain(configPath);
            final BasicFileAttributes attributes =
                    Files.readAttributes(configPath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.size() > MAX_BYTES) {
                CACHE.remove(configPath);
                throw failure("RUNTIME_CONFIG_FILE_REJECTED");
            }
            final ConfigFileFingerprint fingerprint = ConfigFileFingerprint.observe(attributes);
            final CachedSnapshot cached = CACHE.get(configPath);
            if (cached != null && cached.fingerprint().matchesSettled(fingerprint)) {
                replayToleranceDiagnostics(cached);
                if (tolerated != null) {
                    cached.copyToleratedInto(tolerated);
                }
                return cached;
            }
            final byte[] bytes = Files.readAllBytes(configPath);
            if (bytes.length > MAX_BYTES) {
                CACHE.remove(configPath);
                throw failure("RUNTIME_CONFIG_FILE_REJECTED");
            }
            final JsonNode parsed = JSON.readTree(bytes);
            if (!(parsed instanceof ObjectNode object)) {
                CACHE.remove(configPath);
                throw failure("RUNTIME_CONFIG_INVALID");
            }
            validateForRead(object);
            final CachedSnapshot snapshot = buildSnapshot(fingerprint, object);
            replayToleranceDiagnostics(snapshot);
            if (tolerated != null) {
                snapshot.copyToleratedInto(tolerated);
            }
            if (attributes.size() == bytes.length) {
                CACHE.put(configPath, snapshot);
            } else {
                CACHE.remove(configPath);
            }
            return snapshot;
        } catch (IOException failure) {
            CACHE.remove(configPath);
            throw failure("RUNTIME_CONFIG_UNREADABLE", failure);
        } catch (IllegalStateException failure) {
            CACHE.remove(configPath);
            throw failure;
        }
    }

    private void replayToleranceDiagnostics(final CachedSnapshot snapshot) {
        for (final String code : snapshot.toleranceDiagnostics()) {
            report(code);
        }
    }

    private static CachedSnapshot buildSnapshot(final ConfigFileFingerprint fingerprint, final ObjectNode object) {
        final List<String> diagnostics = new ArrayList<>(3);
        JsonNode toleratedLocale = null;
        JsonNode toleratedLauncherGc = null;
        JsonNode toleratedLauncherMemoryProfile = null;
        // Read-mode locale tolerance: an unsupported persisted locale reads as absent with a
        // structured diagnostic and stays on disk. An update keeps it unless the change
        // replaces or removes it; see restoreToleratedValues.
        if (object.has(RuntimeConfigKeys.LOCALE)
                && !RuntimeConfigValidator.isAllowedLocale(
                        object.path(RuntimeConfigKeys.LOCALE).asText(""))) {
            diagnostics.add("RUNTIME_CONFIG_BAD_LOCALE");
            toleratedLocale = object.get(RuntimeConfigKeys.LOCALE);
            object.remove(RuntimeConfigKeys.LOCALE);
        }
        // Same read-mode tolerance for the launcher GC mode: an unsupported persisted
        // choice reads as absent (fail-closed to g1) with a structured diagnostic and
        // stays on disk unless an update replaces or removes it.
        if (object.path(RuntimeConfigKeys.LAUNCHER) instanceof ObjectNode launcher
                && launcher.has(RuntimeConfigKeys.GC)
                && !RuntimeConfigValidator.isAllowedGc(
                        launcher.path(RuntimeConfigKeys.GC).asText(""))) {
            diagnostics.add("RUNTIME_CONFIG_BAD_GC");
            toleratedLauncherGc = launcher.get(RuntimeConfigKeys.GC);
            launcher.remove(RuntimeConfigKeys.GC);
        }
        // Same read-mode tolerance for the launcher memory profile: an unsupported persisted
        // tier reads as absent (fail-closed to the system default) with a structured
        // diagnostic and stays on disk unless an update replaces or removes it.
        if (object.path(RuntimeConfigKeys.LAUNCHER) instanceof ObjectNode launcher
                && launcher.has(RuntimeConfigKeys.MEMORY_PROFILE)
                && !RuntimeConfigValidator.isAllowedMemoryProfile(
                        launcher.path(RuntimeConfigKeys.MEMORY_PROFILE).asText(""))) {
            diagnostics.add("RUNTIME_CONFIG_BAD_MEMORY_PROFILE");
            toleratedLauncherMemoryProfile = launcher.get(RuntimeConfigKeys.MEMORY_PROFILE);
            launcher.remove(RuntimeConfigKeys.MEMORY_PROFILE);
        }
        return new CachedSnapshot(
                fingerprint,
                object,
                extractDisabledPlugins(object),
                List.copyOf(diagnostics),
                toleratedLocale,
                toleratedLauncherGc,
                toleratedLauncherMemoryProfile);
    }

    private static Set<String> extractDisabledPlugins(final ObjectNode object) {
        final JsonNode values = object.path(RuntimeConfigKeys.DISABLED_PLUGINS);
        final Set<String> result = new HashSet<>();
        values.forEach(value -> result.add(value.textValue()));
        return Set.copyOf(result);
    }

    private void writeLocked(final ObjectNode root) {
        final Path parent = configPath.getParent();
        try {
            Files.createDirectories(parent);
            final ConfinedPaths.ParentIdentity parentIdentity = attributeReader == null
                    ? ConfinedPaths.captureParent(home, parent, probe)
                    : ConfinedPaths.captureParent(home, parent, attributeReader);
            final byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
            if (bytes.length > MAX_BYTES) throw failure("RUNTIME_CONFIG_TOO_LARGE");
            // The chain and parent identity are re-checked while the previous document is still
            // visible and again after publication.
            DurableFile.at(configPath)
                    .withOptions(CONFIG_WRITE)
                    .guardedBy(ConfinedPaths.publishGuard(parentIdentity))
                    .replace(bytes);
            try {
                final BasicFileAttributes attributes =
                        Files.readAttributes(configPath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isRegularFile() && attributes.size() == bytes.length) {
                    CACHE.put(configPath, buildSnapshot(ConfigFileFingerprint.observe(attributes), root.deepCopy()));
                } else {
                    CACHE.remove(configPath);
                }
            } catch (IOException ignored) {
                CACHE.remove(configPath);
            }
        } catch (IOException failure) {
            CACHE.remove(configPath);
            throw failure("RUNTIME_CONFIG_WRITE_FAILED", failure);
        } catch (IllegalStateException failure) {
            CACHE.remove(configPath);
            throw failure;
        }
    }

    private record CachedSnapshot(
            ConfigFileFingerprint fingerprint,
            ObjectNode document,
            Set<String> disabledPlugins,
            List<String> toleranceDiagnostics,
            JsonNode toleratedLocale,
            JsonNode toleratedLauncherGc,
            JsonNode toleratedLauncherMemoryProfile) {

        private static CachedSnapshot transientDefaults(final ObjectNode defaults) {
            return new CachedSnapshot(null, defaults, extractDisabledPlugins(defaults), List.of(), null, null, null);
        }

        private void copyToleratedInto(final ToleratedValues target) {
            if (toleratedLocale != null) {
                target.locale = toleratedLocale.deepCopy();
            }
            if (toleratedLauncherGc != null) {
                target.launcherGc = toleratedLauncherGc.deepCopy();
            }
            if (toleratedLauncherMemoryProfile != null) {
                target.launcherMemoryProfile = toleratedLauncherMemoryProfile.deepCopy();
            }
        }
    }

    /**
     * Values read-mode tolerance removed from a document. Kept for the duration of one update so
     * the bytes on disk survive an unrelated edit; never persisted in this form.
     */
    private static final class ToleratedValues {
        private JsonNode locale;
        private JsonNode launcherGc;
        private JsonNode launcherMemoryProfile;
    }

    private void validate(final JsonNode root, final String code) {
        if (!VALIDATOR.validate(root, configPath.toString()).isEmpty()) throw failure(code);
    }

    /** Read-mode validation tolerates only the persisted-locale field; everything else fails closed. */
    private void validateForRead(final JsonNode root) {
        if (!VALIDATOR.validateForRead(root, configPath.toString()).isEmpty()) {
            throw failure("RUNTIME_CONFIG_INVALID");
        }
    }

    private void rejectSymlinkChain(final Path path) throws IOException {
        ConfinedPaths.rejectSymlinkChain(home, path, probe);
    }

    private IllegalStateException failure(final String code) {
        report(code);
        return new IllegalStateException(code);
    }

    private IllegalStateException failure(final String code, final Throwable cause) {
        report(code);
        return new IllegalStateException(code, cause);
    }

    private void report(final String code) {
        FatalErrors.reportSafely(diagnostic, code);
    }

    private static void requirePluginId(final String pluginId) {
        if (pluginId == null || !pluginId.matches(PLUGIN_ID_PATTERN)) {
            throw new IllegalArgumentException("invalid plugin ID");
        }
    }

    /**
     * Builds the factory-default config document: schema version 1, a single {@code plugins}
     * directory, nothing disabled, {@code INFO} logging, safe mode off, empty hook lists, and
     * the startup suppression switches explicitly on.
     *
     * @return a fresh mutable document each call; callers may modify it without affecting defaults
     *     handed to anyone else
     */
    public static ObjectNode defaults() {
        final ObjectNode root = JSON.createObjectNode();
        root.put(RuntimeConfigKeys.FORMAT_FIELD, RuntimeConfigKeys.FORMAT);
        root.put(RuntimeConfigKeys.SCHEMA_VERSION_FIELD, CONFIG_SCHEMA_VERSION);
        root.put(
                PerformanceSettingsConfig.OPTIMIZATION_DEFAULTS_VERSION_FIELD,
                PerformanceSettingsConfig.CURRENT_OPTIMIZATION_DEFAULTS_VERSION);
        root.put(RuntimeConfigKeys.WORKTREE_ID, DEFAULT_WORKTREE_ID);
        root.putArray(RuntimeConfigKeys.PLUGIN_DIRS).add(DEFAULT_PLUGIN_DIRECTORY);
        root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS);
        root.put(RuntimeConfigKeys.LOG_LEVEL, DEFAULT_LOG_LEVEL);
        root.put(
                RuntimeConfigKeys.MAX_LOG_STORAGE_MIB,
                dev.turboism.sdk.runtime.RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB);
        root.put(RuntimeConfigKeys.SAFE_MODE, false);
        root.put(RuntimeConfigKeys.USE_TEXT_ICON, false);
        final ObjectNode hooks = root.putObject(RuntimeConfigKeys.HOOKS);
        hooks.putArray(RuntimeConfigKeys.DISABLED_IDS);
        hooks.putArray(RuntimeConfigKeys.DENYLISTED_CLASSES);
        final ObjectNode startup = hooks.putObject(RuntimeConfigKeys.STARTUP);
        startup.put(RuntimeConfigKeys.SKIP_UPDATE_CHECK, true);
        startup.put(RuntimeConfigKeys.SKIP_SPLASH, true);
        startup.put(RuntimeConfigKeys.SKIP_INFORMATION, true);
        // Optional section: an absent value opens the one-time guide, exactly like an upgrade
        // from a build that predates it. The runtime records the dismissal here.
        root.putObject(RuntimeConfigKeys.GUIDE)
                .put(RuntimeConfigKeys.SHOW_ON_STARTUP, RuntimeGuidePreferences.DEFAULT_SHOW_ON_STARTUP);
        // Bundled Java keeps a fresh profile launchable: nothing provisions a GraalVM runtime,
        // so a GraalVM preference would only warn and fall back on every launch.
        root.putObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.CUBISM_JVM, DEFAULT_CUBISM_JVM);
        return root;
    }
}

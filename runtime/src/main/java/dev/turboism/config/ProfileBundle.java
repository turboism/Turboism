package dev.turboism.config;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable data model for portable Turboism profile bundles and import conflict previews.
 *
 * @param format canonical bundle format identifier ({@value #FORMAT})
 * @param schemaVersion bundle schema version ({@value #SCHEMA_VERSION})
 * @param runtimeConfig portable subset of {@code config.json} with machine-local fields stripped
 * @param keybindings user keybinding deltas
 * @param disabledPlugins sorted list of disabled plugin IDs
 * @param pluginFiles allowlisted non-secret plugin config/data documents keyed by relative path
 */
public record ProfileBundle(
        String format,
        int schemaVersion,
        ObjectNode runtimeConfig,
        KeybindingDelta keybindings,
        List<String> disabledPlugins,
        Map<String, String> pluginFiles) {

    /** Canonical bundle format identifier. */
    public static final String FORMAT = "turboism.profile.bundle";

    /** Supported bundle schema version. */
    public static final int SCHEMA_VERSION = 1;

    /**
     * Validates required bundle fields and defensively copies mutable collections.
     *
     * @param format canonical bundle format identifier
     * @param schemaVersion bundle schema version
     * @param runtimeConfig portable runtime config object
     * @param keybindings user keybinding deltas
     * @param disabledPlugins disabled plugin IDs
     * @param pluginFiles allowlisted non-secret plugin files
     */
    public ProfileBundle {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(runtimeConfig, "runtimeConfig");
        runtimeConfig = runtimeConfig.deepCopy();
        keybindings = keybindings == null ? KeybindingDelta.empty() : keybindings;
        disabledPlugins = disabledPlugins == null ? List.of() : List.copyOf(disabledPlugins);
        pluginFiles = pluginFiles == null ? Map.of() : Map.copyOf(pluginFiles);
    }

    /**
     * Portable user keybinding deltas matching {@code KeybindingStore.Snapshot}.
     *
     * @param pluginStates plugin action binding states keyed by {@code pluginId + '\0' + actionId}
     * @param nativeStates native shortcut binding states keyed by row id
     * @param nativeKeyOverrides native host keystroke overrides keyed by row id
     * @param customs custom native shortcut rows
     */
    public record KeybindingDelta(
            Map<String, String> pluginStates,
            Map<String, String> nativeStates,
            Map<String, String> nativeKeyOverrides,
            List<CustomNativeEntry> customs) {

        /**
         * Defensively copies keybinding delta maps and lists.
         *
         * @param pluginStates plugin binding states
         * @param nativeStates native binding states
         * @param nativeKeyOverrides native stroke overrides
         * @param customs custom native rows
         */
        public KeybindingDelta {
            pluginStates = pluginStates == null ? Map.of() : Map.copyOf(pluginStates);
            nativeStates = nativeStates == null ? Map.of() : Map.copyOf(nativeStates);
            nativeKeyOverrides = nativeKeyOverrides == null ? Map.of() : Map.copyOf(nativeKeyOverrides);
            customs = customs == null ? List.of() : List.copyOf(customs);
        }

        /**
         * Returns an empty keybinding delta.
         *
         * @return empty delta
         */
        public static KeybindingDelta empty() {
            return new KeybindingDelta(Map.of(), Map.of(), Map.of(), List.of());
        }
    }

    /**
     * One custom native keybinding row inside a portable profile.
     *
     * @param id stable custom row id
     * @param label user-supplied command label
     * @param nativeStroke canonical host keystroke
     * @param order display order
     */
    public record CustomNativeEntry(String id, String label, String nativeStroke, int order) {
        /**
         * Validates non-null custom native row fields.
         *
         * @param id stable custom row id
         * @param label user-supplied command label
         * @param nativeStroke canonical host keystroke
         * @param order display order
         */
        public CustomNativeEntry {
            Objects.requireNonNull(id, "id");
            label = label == null ? "" : label;
            Objects.requireNonNull(nativeStroke, "nativeStroke");
        }
    }

    /**
     * One runtime setting difference shown in the import conflict preview.
     *
     * @param key dotted config key path (e.g. {@code locale}, {@code hooks.startup.skipSplash})
     * @param currentValue current local value formatted for display
     * @param incomingValue incoming bundle value formatted for display
     * @param requiresRestart whether applying this setting requires a restart
     */
    public record SettingDiff(String key, String currentValue, String incomingValue, boolean requiresRestart) {
        /**
         * Validates non-null setting diff fields.
         *
         * @param key dotted config key path
         * @param currentValue current local value
         * @param incomingValue incoming bundle value
         * @param requiresRestart whether restart is required
         */
        public SettingDiff {
            Objects.requireNonNull(key, "key");
            currentValue = currentValue == null ? "" : currentValue;
            incomingValue = incomingValue == null ? "" : incomingValue;
        }
    }

    /**
     * One keybinding override difference shown in the import conflict preview.
     *
     * @param key human-readable keybinding target identifier
     * @param currentValue current local binding value
     * @param incomingValue incoming bundle binding value
     */
    public record KeybindingDiff(String key, String currentValue, String incomingValue) {
        /**
         * Validates non-null keybinding diff fields.
         *
         * @param key target identifier
         * @param currentValue current local value
         * @param incomingValue incoming bundle value
         */
        public KeybindingDiff {
            Objects.requireNonNull(key, "key");
            currentValue = currentValue == null ? "" : currentValue;
            incomingValue = incomingValue == null ? "" : incomingValue;
        }
    }

    /**
     * One installed plugin enablement state change shown in the import conflict preview.
     *
     * @param pluginId plugin identifier
     * @param displayName plugin display name
     * @param currentEnabled current desired enabled state
     * @param incomingEnabled incoming desired enabled state
     */
    public record PluginStateDiff(
            String pluginId, String displayName, boolean currentEnabled, boolean incomingEnabled) {
        /**
         * Validates non-null plugin state diff fields.
         *
         * @param pluginId plugin identifier
         * @param displayName plugin display name
         * @param currentEnabled current enabled state
         * @param incomingEnabled incoming enabled state
         */
        public PluginStateDiff {
            Objects.requireNonNull(pluginId, "pluginId");
            displayName = displayName == null || displayName.isBlank() ? pluginId : displayName;
        }
    }

    /**
     * Action taken on an allowlisted plugin config/data file during import.
     */
    public enum PluginFileAction {
        /** File does not exist locally and will be created. */
        ADD,
        /** File exists locally with different content and will be overwritten. */
        UPDATE
    }

    /**
     * One key-level change inside a portable plugin configuration file.
     *
     * @param key key name or dotted JSON path
     * @param currentValue current local value (empty when unset)
     * @param incomingValue incoming sanitized portable value (empty when unset)
     */
    public record PluginFileKeyDiff(String key, String currentValue, String incomingValue) {
        /**
         * Validates non-null plugin file key diff fields.
         *
         * @param key key name
         * @param currentValue current local value
         * @param incomingValue incoming bundle value
         */
        public PluginFileKeyDiff {
            Objects.requireNonNull(key, "key");
            currentValue = currentValue == null ? "" : currentValue;
            incomingValue = incomingValue == null ? "" : incomingValue;
        }
    }

    /**
     * One plugin configuration/data file difference shown in the import conflict preview.
     *
     * @param relativePath confined relative path under home ({@code config/<pluginId>/...} or {@code data/<pluginId>/...})
     * @param pluginId owning plugin id
     * @param action whether the file will be added or updated
     * @param keyChanges key-level diffs to be applied to this plugin file
     */
    public record PluginFileDiff(
            String relativePath, String pluginId, PluginFileAction action, List<PluginFileKeyDiff> keyChanges) {
        /**
         * Creates a plugin file diff without key-level details.
         *
         * @param relativePath confined relative path
         * @param pluginId owning plugin id
         * @param action file action
         */
        public PluginFileDiff(final String relativePath, final String pluginId, final PluginFileAction action) {
            this(relativePath, pluginId, action, List.of());
        }

        /**
         * Validates non-null plugin file diff fields and defensively copies key diffs.
         *
         * @param relativePath confined relative path
         * @param pluginId owning plugin id
         * @param action file action
         * @param keyChanges key-level diffs
         */
        public PluginFileDiff {
            Objects.requireNonNull(relativePath, "relativePath");
            Objects.requireNonNull(pluginId, "pluginId");
            Objects.requireNonNull(action, "action");
            keyChanges = keyChanges == null ? List.of() : List.copyOf(keyChanges);
        }
    }

    /**
     * One plugin file or configuration key skipped/blocked during import sanitization.
     *
     * @param relativePath confined plugin file relative path
     * @param key skipped key name, or empty string when the entire file was skipped
     * @param reason machine-readable skip reason code
     */
    public record SkippedPluginEntry(String relativePath, String key, String reason) {
        /** Entire file has no declared portable contract. */
        public static final String REASON_UNDECLARED_FILE = "UNDECLARED_FILE";
        /** Key is not declared portable by the plugin's contract. */
        public static final String REASON_NON_PORTABLE_KEY = "NON_PORTABLE_KEY";
        /** Key matched secret or high-risk sensitive key protection. */
        public static final String REASON_SENSITIVE_KEY = "SENSITIVE_KEY";
        /** File content could not be parsed cleanly and was skipped fail-closed. */
        public static final String REASON_MALFORMED_FILE = "MALFORMED_FILE";

        /**
         * Validates non-null skipped entry fields.
         *
         * @param relativePath confined plugin file path
         * @param key skipped key name or empty
         * @param reason machine-readable skip reason
         */
        public SkippedPluginEntry {
            Objects.requireNonNull(relativePath, "relativePath");
            key = key == null ? "" : key;
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Non-destructive conflict preview computed before writing any file on import.
     *
     * @param bundle validated and sanitized incoming bundle
     * @param settingChanges changed runtime configuration fields
     * @param keybindingChanges changed keybinding overrides
     * @param pluginStateChanges enablement changes for installed plugins
     * @param missingPlugins referenced plugin IDs not currently installed locally
     * @param pluginFileChanges non-secret portable plugin config/data files to write for installed plugins
     * @param restartRequired whether committing this preview requires restarting the host
     * @param skippedPluginEntries non-portable, undeclared, or sensitive plugin files/keys filtered out
     */
    public record ImportPreview(
            ProfileBundle bundle,
            List<SettingDiff> settingChanges,
            List<KeybindingDiff> keybindingChanges,
            List<PluginStateDiff> pluginStateChanges,
            List<String> missingPlugins,
            List<PluginFileDiff> pluginFileChanges,
            boolean restartRequired,
            List<SkippedPluginEntry> skippedPluginEntries) {

        /**
         * Creates an import preview with no skipped plugin entries.
         *
         * @param bundle validated incoming bundle
         * @param settingChanges changed runtime settings
         * @param keybindingChanges changed keybindings
         * @param pluginStateChanges installed plugin enablement changes
         * @param missingPlugins missing plugin IDs
         * @param pluginFileChanges plugin config/data file changes
         * @param restartRequired whether restart is required
         */
        public ImportPreview(
                final ProfileBundle bundle,
                final List<SettingDiff> settingChanges,
                final List<KeybindingDiff> keybindingChanges,
                final List<PluginStateDiff> pluginStateChanges,
                final List<String> missingPlugins,
                final List<PluginFileDiff> pluginFileChanges,
                final boolean restartRequired) {
            this(
                    bundle,
                    settingChanges,
                    keybindingChanges,
                    pluginStateChanges,
                    missingPlugins,
                    pluginFileChanges,
                    restartRequired,
                    List.of());
        }

        /**
         * Defensively copies preview lists.
         *
         * @param bundle validated incoming bundle
         * @param settingChanges changed runtime settings
         * @param keybindingChanges changed keybindings
         * @param pluginStateChanges installed plugin enablement changes
         * @param missingPlugins missing plugin IDs
         * @param pluginFileChanges plugin config/data file changes
         * @param restartRequired whether restart is required
         * @param skippedPluginEntries skipped non-portable or sensitive plugin entries
         */
        public ImportPreview {
            Objects.requireNonNull(bundle, "bundle");
            settingChanges = List.copyOf(Objects.requireNonNull(settingChanges, "settingChanges"));
            keybindingChanges = List.copyOf(Objects.requireNonNull(keybindingChanges, "keybindingChanges"));
            pluginStateChanges = List.copyOf(Objects.requireNonNull(pluginStateChanges, "pluginStateChanges"));
            missingPlugins = List.copyOf(Objects.requireNonNull(missingPlugins, "missingPlugins"));
            pluginFileChanges = List.copyOf(Objects.requireNonNull(pluginFileChanges, "pluginFileChanges"));
            skippedPluginEntries = skippedPluginEntries == null ? List.of() : List.copyOf(skippedPluginEntries);
        }

        /**
         * Returns {@code true} when committing this preview will modify at least one local setting,
         * keybinding, plugin state, or plugin file.
         *
         * @return {@code true} when any change will be applied
         */
        public boolean hasChanges() {
            return !settingChanges.isEmpty()
                    || !keybindingChanges.isEmpty()
                    || !pluginStateChanges.isEmpty()
                    || !pluginFileChanges.isEmpty();
        }
    }

    /**
     * Exception thrown when a profile bundle fails validation, size bounds, or security checks.
     */
    public static final class ValidationException extends IllegalArgumentException {

        /** Error code. */
        private final String errorCode;

        /**
         * Creates a validation exception carrying a machine-readable error code.
         *
         * @param errorCode machine-readable error code (used for localized error mapping)
         * @param message diagnostic detail message
         */
        public ValidationException(final String errorCode, final String message) {
            super(message);
            this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
        }

        /**
         * Creates a validation exception with an underlying cause.
         *
         * @param errorCode machine-readable error code
         * @param message diagnostic detail message
         * @param cause root cause
         */
        public ValidationException(final String errorCode, final String message, final Throwable cause) {
            super(message, cause);
            this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
        }

        /**
         * Returns the machine-readable validation error code.
         *
         * @return error code
         */
        public String errorCode() {
            return errorCode;
        }
    }
}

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
     * One plugin configuration/data file difference shown in the import conflict preview.
     *
     * @param relativePath confined relative path under home ({@code config/<pluginId>/...} or {@code data/<pluginId>/...})
     * @param pluginId owning plugin id
     * @param action whether the file will be added or updated
     */
    public record PluginFileDiff(String relativePath, String pluginId, PluginFileAction action) {
        /**
         * Validates non-null plugin file diff fields.
         *
         * @param relativePath confined relative path
         * @param pluginId owning plugin id
         * @param action file action
         */
        public PluginFileDiff {
            Objects.requireNonNull(relativePath, "relativePath");
            Objects.requireNonNull(pluginId, "pluginId");
            Objects.requireNonNull(action, "action");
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
     * @param pluginFileChanges non-secret plugin config/data files to write for installed plugins
     * @param restartRequired whether committing this preview requires restarting the host
     */
    public record ImportPreview(
            ProfileBundle bundle,
            List<SettingDiff> settingChanges,
            List<KeybindingDiff> keybindingChanges,
            List<PluginStateDiff> pluginStateChanges,
            List<String> missingPlugins,
            List<PluginFileDiff> pluginFileChanges,
            boolean restartRequired) {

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
         */
        public ImportPreview {
            Objects.requireNonNull(bundle, "bundle");
            settingChanges = List.copyOf(Objects.requireNonNull(settingChanges, "settingChanges"));
            keybindingChanges = List.copyOf(Objects.requireNonNull(keybindingChanges, "keybindingChanges"));
            pluginStateChanges = List.copyOf(Objects.requireNonNull(pluginStateChanges, "pluginStateChanges"));
            missingPlugins = List.copyOf(Objects.requireNonNull(missingPlugins, "missingPlugins"));
            pluginFileChanges = List.copyOf(Objects.requireNonNull(pluginFileChanges, "pluginFileChanges"));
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

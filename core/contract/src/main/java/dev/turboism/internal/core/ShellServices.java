package dev.turboism.internal.core;

import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime-owned service bundle handed to the framework shell at construction.
 *
 * @param settings the settings
 * @param cubismJvmSettings the cubism JVM settings
 * @param optimizationSettings the optimization settings
 * @param settingsContributions the settings contributions
 * @param plugins the plugins
 * @param floatingPanelActions the floating panel actions
 * @param logs the logs
 * @param update the update
 * @param keybindings the keybindings
 * @param guide the guide
 * @param updateNotes the update notes
 * @param homeDirectory the home directory
 * @param hostIdentity the verified Cubism host identity, when available
 */
public record ShellServices(
        RuntimeSettingsService settings,
        CubismJvmSettingsService cubismJvmSettings,
        OptimizationSettingsService optimizationSettings,
        dev.turboism.sdk.ui.settings.SettingsContributionSource settingsContributions,
        CorePluginManagement plugins,
        FloatingPanelActions floatingPanelActions,
        RuntimeLogReader logs,
        CoreUpdateService update,
        KeybindingService keybindings,
        GuidePreferences guide,
        UpdateNotesService updateNotes,
        Optional<Path> homeDirectory,
        Optional<HostIdentity> hostIdentity) {
    /**
     * Creates shell services with unavailable defaults for optional runtime capabilities.
     *
     * @param settings the settings
     * @param plugins the plugins
     */
    public ShellServices(final RuntimeSettingsService settings, final CorePluginManagement plugins) {
        this(
                settings,
                CubismJvmSettingsService.unavailable(),
                OptimizationSettingsService.unavailable(),
                dev.turboism.sdk.ui.settings.SettingsContributionSource.empty(),
                plugins,
                FloatingPanelActions.unavailable(),
                RuntimeLogReader.unavailable(),
                CoreUpdateService.unavailable(),
                KeybindingService.unavailable(),
                GuidePreferences.unavailable(),
                UpdateNotesService.unavailable(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates shell services without an explicit home directory or host identity, for callers that omit them.
     *
     * @param settings the settings
     * @param cubismJvmSettings the cubism JVM settings
     * @param optimizationSettings the optimization settings
     * @param settingsContributions the settings contributions
     * @param plugins the plugins
     * @param floatingPanelActions the floating panel actions
     * @param logs the logs
     * @param update the update
     * @param keybindings the keybindings
     * @param guide the guide
     * @param updateNotes the update notes
     */
    public ShellServices(
            final RuntimeSettingsService settings,
            final CubismJvmSettingsService cubismJvmSettings,
            final OptimizationSettingsService optimizationSettings,
            final dev.turboism.sdk.ui.settings.SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final FloatingPanelActions floatingPanelActions,
            final RuntimeLogReader logs,
            final CoreUpdateService update,
            final KeybindingService keybindings,
            final GuidePreferences guide,
            final UpdateNotesService updateNotes) {
        this(
                settings,
                cubismJvmSettings,
                optimizationSettings,
                settingsContributions,
                plugins,
                floatingPanelActions,
                logs,
                update,
                keybindings,
                guide,
                updateNotes,
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates shell services without an explicit host identity, for callers that omit it.
     *
     * @param settings the settings
     * @param cubismJvmSettings the cubism JVM settings
     * @param optimizationSettings the optimization settings
     * @param settingsContributions the settings contributions
     * @param plugins the plugins
     * @param floatingPanelActions the floating panel actions
     * @param logs the logs
     * @param update the update
     * @param keybindings the keybindings
     * @param guide the guide
     * @param updateNotes the update notes
     * @param homeDirectory the home directory
     */
    public ShellServices(
            final RuntimeSettingsService settings,
            final CubismJvmSettingsService cubismJvmSettings,
            final OptimizationSettingsService optimizationSettings,
            final dev.turboism.sdk.ui.settings.SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final FloatingPanelActions floatingPanelActions,
            final RuntimeLogReader logs,
            final CoreUpdateService update,
            final KeybindingService keybindings,
            final GuidePreferences guide,
            final UpdateNotesService updateNotes,
            final Optional<Path> homeDirectory) {
        this(
                settings,
                cubismJvmSettings,
                optimizationSettings,
                settingsContributions,
                plugins,
                floatingPanelActions,
                logs,
                update,
                keybindings,
                guide,
                updateNotes,
                homeDirectory,
                Optional.empty());
    }

    /**
     * Read-only verified Cubism host identity metadata handed to the framework shell.
     *
     * @param product the declared product name
     * @param version the declared semantic version
     * @param date the optional declared release date
     * @param build the positive declared build number
     */
    public record HostIdentity(String product, String version, Optional<String> date, int build) {
        /**
         * Creates a new {@code HostIdentity} instance.
         *
         * @param product the declared product name
         * @param version the declared semantic version
         * @param date the optional declared release date
         * @param build the positive declared build number
         */
        public HostIdentity {
            if (product == null || product.isBlank()) {
                throw new IllegalArgumentException("product must not be blank");
            }
            if (version == null || version.isBlank()) {
                throw new IllegalArgumentException("version must not be blank");
            }
            date = date == null ? Optional.empty() : date.filter(value -> !value.isBlank());
            if (build <= 0) {
                throw new IllegalArgumentException("build must be positive");
            }
        }

        /**
         * Returns a compact version and build label such as {@code version+build}.
         *
         * @return the compact version and build label
         */
        public String label() {
            return version + "+" + build;
        }
    }

    /** Runtime-supplied panel docking actions for the framework shell. */
    public interface FloatingPanelActions {
        /**
         * Toggles the floating/docked state of the selected panel tab.
         *
         * @param selection the panel tab to toggle
         */
        void togglePanelFloating(dev.turboism.sdk.ui.context.PanelTabSelection selection);

        /**
         * @return an implementation that refuses every toggle with {@link IllegalStateException}
         */
        static FloatingPanelActions unavailable() {
            return selection -> {
                throw new IllegalStateException("panel-tab floating action is unavailable");
            };
        }
    }

    /**
     * Creates a new {@code ShellServices} instance.
     *
     * @param settings the settings
     * @param cubismJvmSettings the cubism JVM settings
     * @param optimizationSettings the optimization settings
     * @param settingsContributions the settings contributions
     * @param plugins the plugins
     * @param floatingPanelActions the floating panel actions
     * @param logs the logs
     * @param update the update
     * @param keybindings the keybindings
     * @param guide the guide
     * @param updateNotes the update notes
     * @param homeDirectory the home directory
     * @param hostIdentity the verified Cubism host identity, when available
     */
    public ShellServices {
        settings = Objects.requireNonNull(settings, "settings");
        cubismJvmSettings = Objects.requireNonNull(cubismJvmSettings, "cubismJvmSettings");
        optimizationSettings = Objects.requireNonNull(optimizationSettings, "optimizationSettings");
        settingsContributions = Objects.requireNonNull(settingsContributions, "settingsContributions");
        plugins = Objects.requireNonNull(plugins, "plugins");
        floatingPanelActions = Objects.requireNonNull(floatingPanelActions, "floatingPanelActions");
        logs = Objects.requireNonNull(logs, "logs");
        update = Objects.requireNonNull(update, "update");
        keybindings = Objects.requireNonNull(keybindings, "keybindings");
        guide = Objects.requireNonNull(guide, "guide");
        updateNotes = Objects.requireNonNull(updateNotes, "updateNotes");
        homeDirectory = Objects.requireNonNull(homeDirectory, "homeDirectory");
        hostIdentity = Objects.requireNonNull(hostIdentity, "hostIdentity");
    }
}

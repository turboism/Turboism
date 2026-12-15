package dev.turboism.internal.core;

import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/** Runtime-owned service bundle handed to the framework shell at construction. */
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
        Optional<Path> homeDirectory) {
    /** Creates shell services with unavailable defaults for optional runtime capabilities. */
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
                Optional.empty());
    }

    /** Creates shell services without an explicit home directory, for callers that omit it. */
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
                Optional.empty());
    }

    /** Creates shell services without update-notes tracking, for legacy test callers. */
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
            final GuidePreferences guide) {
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
                UpdateNotesService.unavailable(),
                Optional.empty());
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
    }
}

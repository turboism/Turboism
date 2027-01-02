package dev.turboism.kernel.context.capability;

import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;

/**
 * Immutable projection of environment-supplied services consumed by {@link HostCapabilityBundle}.
 *
 * @param localization plugin localization service
 * @param taskScheduler plugin task scheduler
 * @param pluginStorage plugin storage service
 * @param userFileAccessService user file access service
 * @param asyncHostReadService async host read service
 * @param runtimeSettings runtime settings service
 * @param fileChooserHistory file-chooser history service, or {@code null}
 * @param exportSettings export-settings contribution service, or {@code null}
 * @param pluginCatalogService plugin catalog service, or {@code null}
 * @param pluginDevReloadService plugin dev-reload service, or {@code null}
 */
public record HostCapabilityInputs(
        PluginLocalization localization,
        PluginTaskScheduler taskScheduler,
        PluginStorage pluginStorage,
        UserFileAccessService userFileAccessService,
        AsyncHostReadService asyncHostReadService,
        RuntimeSettingsService runtimeSettings,
        FileChooserHistoryService fileChooserHistory,
        ExportSettingsContributionService exportSettings,
        PluginCatalogService pluginCatalogService,
        PluginDevReloadService pluginDevReloadService) {}

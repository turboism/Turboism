package dev.turboism.kernel.context.capability;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.service.read.M12ReadSnapshotSource;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import java.time.Clock;
import java.util.List;
import java.util.function.Consumer;

/**
 * Immutable projection of plugin context dependencies passed into leaf capability bundle factories.
 *
 * @param descriptor plugin descriptor
 * @param logger plugin logger
 * @param paths plugin filesystem paths
 * @param permissions resolved plugin permissions
 * @param eventBus plugin event bus
 * @param actions plugin action registry
 * @param menus plugin menu registry
 * @param mainToolbar plugin main toolbar registry
 * @param paletteToolbar plugin palette toolbar registry
 * @param paletteFilter plugin palette filter registry
 * @param contextMenu plugin context menu registry
 * @param uiScheduler UI scheduler
 * @param runtimeScheduler runtime scheduler
 * @param disposableScope plugin disposable scope
 * @param hostSnapshotSource host snapshot source
 * @param m12ReadSnapshotSource M12 read snapshot source
 * @param cubismAuditSink Cubism facade audit sink
 * @param clock clock for audit timestamps
 * @param eventBroker shared runtime event broker
 */
public record CapabilityBundleInputs(
        PluginDescriptor descriptor,
        PluginLogger logger,
        PluginPaths paths,
        List<PluginPermission> permissions,
        EventBus eventBus,
        ActionRegistry actions,
        MenuRegistry menus,
        MainToolbarRegistry mainToolbar,
        PaletteToolbarRegistry paletteToolbar,
        PaletteFilterRegistry paletteFilter,
        ContextMenuRegistry contextMenu,
        UiScheduler uiScheduler,
        RuntimeScheduler runtimeScheduler,
        DisposableScope disposableScope,
        HostSnapshotSource hostSnapshotSource,
        M12ReadSnapshotSource m12ReadSnapshotSource,
        Consumer<CubismFacadeAuditEvent> cubismAuditSink,
        Clock clock,
        RuntimeEventBroker eventBroker) {}

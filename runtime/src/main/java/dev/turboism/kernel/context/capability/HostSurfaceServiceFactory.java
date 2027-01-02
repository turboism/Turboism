package dev.turboism.kernel.context.capability;

import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;

/**
 * Factory callback for plugin-scoped host table and panel surface services supplied by
 * {@code dev.turboism.kernel.context.PluginScopedHostSurfaceServices}.
 */
public interface HostSurfaceServiceFactory {

    /**
     * Creates a plugin-scoped host table surface service.
     *
     * @param coordinator physics editor coordinator backing the host surface
     * @param owner plugin event owner key
     * @param scope plugin disposable scope
     * @return scoped host table surface service
     */
    HostTableSurfaceService tableService(
            PhysicsEditorCoordinator coordinator, PluginEventOwnerKey owner, DisposableScope scope);

    /**
     * Creates a plugin-scoped host panel surface service.
     *
     * @param coordinator physics editor coordinator backing the host surface
     * @param owner plugin event owner key
     * @param scope plugin disposable scope
     * @return scoped host panel surface service
     */
    HostPanelSurfaceService panelService(
            PhysicsEditorCoordinator coordinator, PluginEventOwnerKey owner, DisposableScope scope);
}

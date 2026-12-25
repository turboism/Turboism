package dev.turboism.plugin.physicseditorgroupbatch;

import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds a tri-state select-all header checkbox to the Physics Settings group list through {@link
 * HostTableSurfaceService}.
 *
 * <p>Every row of that list is a native {@code CPhysicsSettingsSource}, so each group's enabled
 * flag is model data the host persists and restores on its own when the dialog is closed and
 * reopened. The plugin therefore only mirrors that flag into the header state and writes it
 * through the host transaction when the header is clicked; it keeps no selection of its own and
 * never touches rows while a dialog opens.</p>
 */
public final class PhysicsEditorGroupBatchPlugin extends AbstractTurboismPlugin {

    private static final int ENABLE_COLUMN = 0;

    private final Map<HostTableSurface, List<Registration>> surfaceRegistrations = new IdentityHashMap<>();
    private boolean enabled;

    @Override
    public synchronized void enable() {
        super.enable();
        if (enabled) return;
        final PluginContext active = context();
        final HostTableSurfaceService tables = active.services().require(HostTableSurfaceService.class);
        disposalScope()
                .register(tables.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, this::onTableEvent));
        enabled = true;
        active.logger().info("Physics group batch control enabled");
    }

    @Override
    public synchronized void disable() throws Exception {
        enabled = false;
        releaseAllSurfaces();
        super.disable();
    }

    @Override
    public synchronized void shutdown() throws Exception {
        enabled = false;
        releaseAllSurfaces();
        super.shutdown();
    }

    private synchronized void onTableEvent(final HostTableEvent event) {
        if (!enabled || event == null) return;
        final HostTableSurface surface = event.surface();
        if (event.kind() == HostTableEvent.Kind.CLOSED) {
            releaseSurface(surface);
            return;
        }
        if (surfaceRegistrations.containsKey(surface)) return;
        final List<Registration> registrations = new ArrayList<>(2);
        registrations.add(surface.setColumnHeaderCheckBox(
                ENABLE_COLUMN, headerStateOf(surface.rows()), () -> toggleAll(surface)));
        registrations.add(surface.subscribeRowChanges(rows -> onRowsChanged(surface, rows)));
        surfaceRegistrations.put(surface, List.copyOf(registrations));
    }

    private synchronized void onRowsChanged(final HostTableSurface surface, final List<HostTableRow> rows) {
        if (!enabled) return;
        surface.updateColumnHeaderCheckBox(ENABLE_COLUMN, headerStateOf(rows));
    }

    private synchronized void toggleAll(final HostTableSurface surface) {
        if (!enabled) return;
        final List<HostTableRow> rows = surface.rows();
        if (rows.isEmpty()) return;
        final boolean targetEnabled = headerStateOf(rows) != HeaderCheckState.SELECTED;
        final Map<String, Boolean> desired = new LinkedHashMap<>();
        for (final HostTableRow row : rows) {
            desired.put(row.id(), targetEnabled);
        }
        surface.applyRowEnabledStates(desired);
        surface.updateColumnHeaderCheckBox(
                ENABLE_COLUMN, targetEnabled ? HeaderCheckState.SELECTED : HeaderCheckState.UNSELECTED);
    }

    private void releaseSurface(final HostTableSurface surface) {
        final List<Registration> registrations = surfaceRegistrations.remove(surface);
        if (registrations == null) return;
        for (final Registration registration : registrations) {
            registration.close();
        }
    }

    private void releaseAllSurfaces() {
        final List<List<Registration>> all = List.copyOf(surfaceRegistrations.values());
        surfaceRegistrations.clear();
        for (final List<Registration> registrations : all) {
            for (final Registration registration : registrations) {
                registration.close();
            }
        }
    }

    static HeaderCheckState headerStateOf(final List<HostTableRow> rows) {
        if (rows.isEmpty()) {
            return HeaderCheckState.DISABLED;
        }
        int enabledCount = 0;
        for (final HostTableRow row : rows) {
            if (row.enabled()) {
                enabledCount++;
            }
        }
        if (enabledCount == 0) {
            return HeaderCheckState.UNSELECTED;
        }
        if (enabledCount == rows.size()) {
            return HeaderCheckState.SELECTED;
        }
        return HeaderCheckState.INDETERMINATE;
    }
}

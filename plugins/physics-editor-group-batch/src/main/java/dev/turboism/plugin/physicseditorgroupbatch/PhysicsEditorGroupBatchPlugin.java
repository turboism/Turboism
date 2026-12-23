package dev.turboism.plugin.physicseditorgroupbatch;

import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds a tri-state select-all header checkbox and session reopen retention to the Physics Settings
 * group list through {@link HostTableSurfaceService}.
 */
public final class PhysicsEditorGroupBatchPlugin extends AbstractTurboismPlugin {

    private static final int ENABLE_COLUMN = 0;

    private final Map<String, Map<String, Boolean>> retainedByScope = new HashMap<>();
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
        retainedByScope.clear();
        super.disable();
    }

    @Override
    public synchronized void shutdown() throws Exception {
        enabled = false;
        releaseAllSurfaces();
        retainedByScope.clear();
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
        restoreRetained(surface);
        final List<HostTableRow> initialRows = surface.rows();
        remember(surface.scopeId(), initialRows);
        final Registration headerReg =
                surface.setColumnHeaderCheckBox(ENABLE_COLUMN, headerStateOf(initialRows), () -> toggleAll(surface));
        final Registration rowReg = surface.subscribeRowChanges(rows -> onRowsChanged(surface, rows));
        surfaceRegistrations.put(surface, List.of(headerReg, rowReg));
    }

    private synchronized void onRowsChanged(final HostTableSurface surface, final List<HostTableRow> rows) {
        if (!enabled) return;
        remember(surface.scopeId(), rows);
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
        rememberMap(surface.scopeId(), desired);
        surface.applyRowEnabledStates(desired);
        surface.updateColumnHeaderCheckBox(
                ENABLE_COLUMN, targetEnabled ? HeaderCheckState.SELECTED : HeaderCheckState.UNSELECTED);
    }

    private void restoreRetained(final HostTableSurface surface) {
        final String scopeId = surface.scopeId();
        if (scopeId == null || scopeId.isBlank()) return;
        final Map<String, Boolean> retained = retainedByScope.get(scopeId);
        if (retained == null || retained.isEmpty()) return;
        boolean different = false;
        for (final HostTableRow row : surface.rows()) {
            final Boolean desired = retained.get(row.id());
            if (desired != null && desired != row.enabled()) {
                different = true;
                break;
            }
        }
        if (different) {
            surface.applyRowEnabledStates(retained);
        }
    }

    private void remember(final String scopeId, final List<HostTableRow> rows) {
        if (scopeId == null || scopeId.isBlank()) return;
        final Map<String, Boolean> snapshot = new LinkedHashMap<>();
        for (final HostTableRow row : rows) {
            snapshot.put(row.id(), row.enabled());
        }
        retainedByScope.put(scopeId, Map.copyOf(snapshot));
    }

    private void rememberMap(final String scopeId, final Map<String, Boolean> snapshot) {
        if (scopeId == null || scopeId.isBlank()) return;
        retainedByScope.put(scopeId, Map.copyOf(snapshot));
    }

    private void releaseSurface(final HostTableSurface surface) {
        final List<Registration> registrations = surfaceRegistrations.remove(surface);
        if (registrations != null) {
            for (final Registration registration : registrations) {
                registration.close();
            }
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

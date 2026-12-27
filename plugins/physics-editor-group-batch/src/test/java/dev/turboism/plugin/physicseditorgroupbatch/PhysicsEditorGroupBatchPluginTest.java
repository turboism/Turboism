package dev.turboism.plugin.physicseditorgroupbatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class PhysicsEditorGroupBatchPluginTest {

    private static final List<HostTableRow> ALL_ENABLED = List.of(
            new HostTableRow("g0", true),
            new HostTableRow("g1", true),
            new HostTableRow("g2", true),
            new HostTableRow("g3", true));

    @Test
    void togglesEveryRowThroughTheHostAndKeepsTheHeaderInSync() throws Exception {
        final Fixture fixture = new Fixture();
        final FakeTableSurface surface = fixture.open("model-A", ALL_ENABLED);
        assertEquals(HeaderCheckState.SELECTED, surface.headerState);

        surface.clickHeader();
        assertEquals(disabledEverywhere(), surface.lastApplied);
        assertEquals(HeaderCheckState.UNSELECTED, surface.headerState);

        surface.clickHeader();
        assertEquals(enabledEverywhere(), surface.lastApplied);
        assertEquals(HeaderCheckState.SELECTED, surface.headerState);
    }

    @Test
    void treatsAMixedSelectionAsEnableAll() throws Exception {
        final Fixture fixture = new Fixture();
        final FakeTableSurface surface =
                fixture.open("model-A", List.of(new HostTableRow("g0", true), new HostTableRow("g1", false)));
        assertEquals(HeaderCheckState.INDETERMINATE, surface.headerState);

        surface.clickHeader();
        assertEquals(Map.of("g0", true, "g1", true), surface.lastApplied);
        assertEquals(HeaderCheckState.SELECTED, surface.headerState);
    }

    @Test
    void mirrorsRowEditsTheHostOwnsIntoTheHeaderState() throws Exception {
        final Fixture fixture = new Fixture();
        final FakeTableSurface surface = fixture.open("model-A", ALL_ENABLED);

        surface.toggle("g1");
        assertEquals(HeaderCheckState.INDETERMINATE, surface.headerState);
        surface.toggle("g2");
        surface.toggle("g3");
        surface.toggle("g0");
        assertEquals(HeaderCheckState.UNSELECTED, surface.headerState);
        assertEquals(Map.of(), surface.lastApplied, "row edits belong to the host, not to the plugin");
    }

    @Test
    void neverRewritesTheSelectionTheHostRestoresWhenTheDialogReopens() throws Exception {
        final Fixture fixture = new Fixture();

        // The host constructs the dialog before binding groups, then binds the model's own flags.
        final FakeTableSurface firstOpen = fixture.open("model-A", List.of());
        assertEquals(HeaderCheckState.DISABLED, firstOpen.headerState);
        firstOpen.publish(ALL_ENABLED);
        assertEquals(HeaderCheckState.SELECTED, firstOpen.headerState);

        // The user disables two groups; the flag lives in CPhysicsSettingsSource and is confirmed.
        firstOpen.toggle("g1");
        firstOpen.toggle("g2");
        fixture.close(firstOpen);

        // Reopening restores the persisted flags. The plugin must leave them untouched.
        final FakeTableSurface reopened = fixture.open("model-A", List.of());
        reopened.publish(List.of(
                new HostTableRow("g0", true),
                new HostTableRow("g1", false),
                new HostTableRow("g2", false),
                new HostTableRow("g3", true)));

        assertEquals(Map.of(), reopened.lastApplied);
        assertEquals(HeaderCheckState.INDETERMINATE, reopened.headerState);
    }

    @Test
    void leavesAGroupSelectionAloneWhenTheHostRebindsTheWholeList() throws Exception {
        final Fixture fixture = new Fixture();
        final FakeTableSurface surface = fixture.open("model-A", ALL_ENABLED);

        surface.toggle("g2");
        surface.publish(List.of(
                new HostTableRow("g0", true),
                new HostTableRow("g1", true),
                new HostTableRow("g2", false),
                new HostTableRow("g3", true)));

        assertEquals(Map.of(), surface.lastApplied);
        assertEquals(HeaderCheckState.INDETERMINATE, surface.headerState);
    }

    @Test
    void ignoresHeaderClicksWhileTheGroupListIsEmpty() throws Exception {
        final Fixture fixture = new Fixture();
        final FakeTableSurface surface = fixture.open("model-A", List.of());

        surface.clickHeader();
        assertEquals(Map.of(), surface.lastApplied);
        assertEquals(HeaderCheckState.DISABLED, surface.headerState);
    }

    @Test
    void keepsHeaderSyncedToActualRowsWhenBulkApplyRollsBack() throws Exception {
        final Fixture fixture = new Fixture();
        final FakeTableSurface surface = fixture.open("model-A", ALL_ENABLED);
        surface.rejectApply = true;

        surface.clickHeader();

        assertEquals(HeaderCheckState.SELECTED, surface.headerState);
    }

    @Test
    void releasesHeaderAndRowRegistrationsOnDisable() throws Exception {
        final Fixture fixture = new Fixture();
        final FakeTableSurface firstOpen = fixture.open("model-A", ALL_ENABLED);
        final FakeTableSurface reopened = fixture.open("model-A", ALL_ENABLED);

        fixture.plugin.disable();

        assertTrue(fixture.listeners.isEmpty());
        assertTrue(firstOpen.detached.get());
        assertTrue(reopened.detached.get());
        assertTrue(firstOpen.rowListeners.isEmpty());
        assertTrue(reopened.rowListeners.isEmpty());
    }

    private static Map<String, Boolean> enabledEverywhere() {
        final Map<String, Boolean> enabled = new LinkedHashMap<>();
        for (final HostTableRow row : ALL_ENABLED) {
            enabled.put(row.id(), true);
        }
        return enabled;
    }

    private static Map<String, Boolean> disabledEverywhere() {
        final Map<String, Boolean> disabled = new LinkedHashMap<>();
        for (final HostTableRow row : ALL_ENABLED) {
            disabled.put(row.id(), false);
        }
        return disabled;
    }

    private static final class Fixture {
        private final List<Consumer<HostTableEvent>> listeners = new ArrayList<>();
        private final PhysicsEditorGroupBatchPlugin plugin = new PhysicsEditorGroupBatchPlugin();

        private Fixture() throws Exception {
            final HostTableSurfaceService service = (tableId, listener) -> {
                assertEquals(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, tableId);
                listeners.add(listener);
                return () -> listeners.remove(listener);
            };
            plugin.init(contextWith(service));
            plugin.enable();
        }

        private FakeTableSurface open(final String scopeId, final List<HostTableRow> rows) {
            final FakeTableSurface surface = new FakeTableSurface(scopeId, rows);
            final List<Consumer<HostTableEvent>> current = List.copyOf(listeners);
            current.forEach(listener -> listener.accept(new HostTableEvent(HostTableEvent.Kind.OPENED, surface)));
            return surface;
        }

        private void close(final FakeTableSurface surface) {
            final List<Consumer<HostTableEvent>> current = List.copyOf(listeners);
            current.forEach(listener -> listener.accept(new HostTableEvent(HostTableEvent.Kind.CLOSED, surface)));
        }

        private static PluginContext contextWith(final HostTableSurfaceService service) {
            final var services = PluginServices.builder()
                    .install(HostTableSurfaceService.class, service)
                    .build();
            return (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, args) -> {
                        return switch (method.getName()) {
                            case "services" -> services;
                            case "logger" -> NoopPluginLogger.INSTANCE;
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
        }
    }

    private static final class FakeTableSurface implements HostTableSurface {
        private final String scopeId;
        private final List<Consumer<List<HostTableRow>>> rowListeners = new ArrayList<>();
        private final AtomicBoolean detached = new AtomicBoolean();
        private List<HostTableRow> rows;
        private HeaderCheckState headerState;
        private Runnable onHeaderClick;
        private Map<String, Boolean> lastApplied = Map.of();
        private boolean rejectApply;

        private FakeTableSurface(final String scopeId, final List<HostTableRow> rows) {
            this.scopeId = scopeId;
            this.rows = new ArrayList<>(rows);
        }

        private void clickHeader() {
            onHeaderClick.run();
        }

        /** Reproduces the host rebinding the group list onto an open dialog. */
        private void publish(final List<HostTableRow> published) {
            this.rows = new ArrayList<>(published);
            notifyRows();
        }

        /** Reproduces the user toggling one row checkbox in the native table. */
        private void toggle(final String rowId) {
            final List<HostTableRow> next = new ArrayList<>();
            for (final HostTableRow row : rows) {
                next.add(row.id().equals(rowId) ? new HostTableRow(row.id(), !row.enabled()) : row);
            }
            this.rows = next;
            notifyRows();
        }

        private void notifyRows() {
            final List<HostTableRow> snapshot = List.copyOf(rows);
            for (final Consumer<List<HostTableRow>> listener : List.copyOf(rowListeners)) {
                listener.accept(snapshot);
            }
        }

        @Override
        public String tableId() {
            return HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID;
        }

        @Override
        public String scopeId() {
            return scopeId;
        }

        @Override
        public List<HostTableRow> rows() {
            return List.copyOf(rows);
        }

        @Override
        public Registration setColumnHeaderCheckBox(
                final int columnIndex, final HeaderCheckState state, final Runnable onClick) {
            this.headerState = state;
            this.onHeaderClick = onClick;
            return () -> detached.set(true);
        }

        @Override
        public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {
            this.headerState = state;
        }

        @Override
        public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
            rowListeners.add(listener);
            return () -> rowListeners.remove(listener);
        }

        @Override
        public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
            lastApplied = new LinkedHashMap<>(desiredStates);
            if (rejectApply) {
                return;
            }
            final List<HostTableRow> next = new ArrayList<>();
            for (final HostTableRow row : rows) {
                next.add(new HostTableRow(row.id(), desiredStates.getOrDefault(row.id(), row.enabled())));
            }
            this.rows = next;
            notifyRows();
        }
    }
}

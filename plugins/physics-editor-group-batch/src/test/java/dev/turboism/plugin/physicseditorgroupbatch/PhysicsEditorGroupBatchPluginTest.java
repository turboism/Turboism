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

    @Test
    void togglesAllRowsAndRetainsStatePerScopeOnReopen() throws Exception {
        final List<Consumer<HostTableEvent>> listeners = new ArrayList<>();
        final HostTableSurfaceService service = (tableId, listener) -> {
            assertEquals(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, tableId);
            listeners.add(listener);
            return () -> listeners.remove(listener);
        };
        final PhysicsEditorGroupBatchPlugin plugin = new PhysicsEditorGroupBatchPlugin();
        plugin.init(contextWith(service));
        plugin.enable();

        final FakeTableSurface firstOpen =
                new FakeTableSurface("model-A", List.of(new HostTableRow("g0", true), new HostTableRow("g1", false)));
        listeners.forEach(l -> l.accept(new HostTableEvent(HostTableEvent.Kind.OPENED, firstOpen)));

        assertEquals(HeaderCheckState.INDETERMINATE, firstOpen.headerState);
        firstOpen.clickHeader();
        assertEquals(Map.of("g0", true, "g1", true), firstOpen.lastApplied);
        assertEquals(HeaderCheckState.SELECTED, firstOpen.headerState);

        firstOpen.clickHeader();
        assertEquals(Map.of("g0", false, "g1", false), firstOpen.lastApplied);
        assertEquals(HeaderCheckState.UNSELECTED, firstOpen.headerState);

        // Reopen same model with host reset to true: plugin restores false/false.
        final FakeTableSurface reopened =
                new FakeTableSurface("model-A", List.of(new HostTableRow("g0", true), new HostTableRow("g1", true)));
        listeners.forEach(l -> l.accept(new HostTableEvent(HostTableEvent.Kind.OPENED, reopened)));
        assertEquals(Map.of("g0", false, "g1", false), reopened.lastApplied);

        plugin.disable();
        assertTrue(listeners.isEmpty());
        assertTrue(firstOpen.headerDetached.get());
        assertTrue(reopened.headerDetached.get());
    }

    private static PluginContext contextWith(final HostTableSurfaceService service) {
        final var services = PluginServices.builder()
                .install(HostTableSurfaceService.class, service)
                .build();
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "services" -> services;
                        case "logger" -> NoopPluginLogger.INSTANCE;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    private static final class FakeTableSurface implements HostTableSurface {
        private final String scopeId;
        private List<HostTableRow> rows;
        private HeaderCheckState headerState;
        private Runnable onHeaderClick;
        private Map<String, Boolean> lastApplied = Map.of();
        private final AtomicBoolean headerDetached = new AtomicBoolean();

        private FakeTableSurface(final String scopeId, final List<HostTableRow> rows) {
            this.scopeId = scopeId;
            this.rows = new ArrayList<>(rows);
        }

        private void clickHeader() {
            onHeaderClick.run();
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
            return () -> headerDetached.set(true);
        }

        @Override
        public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {
            this.headerState = state;
        }

        @Override
        public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
            return () -> {};
        }

        @Override
        public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
            this.lastApplied = new LinkedHashMap<>(desiredStates);
            final List<HostTableRow> next = new ArrayList<>();
            for (final HostTableRow row : rows) {
                next.add(new HostTableRow(row.id(), desiredStates.getOrDefault(row.id(), row.enabled())));
            }
            this.rows = next;
        }
    }
}

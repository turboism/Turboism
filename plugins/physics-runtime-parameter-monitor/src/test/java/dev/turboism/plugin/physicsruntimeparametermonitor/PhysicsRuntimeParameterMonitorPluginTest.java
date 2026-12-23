package dev.turboism.plugin.physicsruntimeparametermonitor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import org.junit.jupiter.api.Test;

final class PhysicsRuntimeParameterMonitorPluginTest {

    private static final String TEST_PREFS_PREFIX = "turboism/test/physics-runtime-parameter-monitor/";

    @Test
    void readsCollapseStateOnEnablePersistsOnHeaderClickAndEmbedsNativeRows() throws Exception {
        final RecordingPersistence persistence = new RecordingPersistence(new CollapseStateStore.Snapshot(false, true));
        final List<Consumer<HostPanelSurfaceEvent>> surfaceListeners = new ArrayList<>();
        final HostPanelSurfaceService service = (surfaceId, listener) -> {
            assertEquals(HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID, surfaceId);
            surfaceListeners.add(listener);
            return () -> surfaceListeners.remove(listener);
        };

        final PhysicsRuntimeParameterMonitorPlugin plugin = new PhysicsRuntimeParameterMonitorPlugin(persistence);
        plugin.init(contextWith(service));
        plugin.enable();

        assertEquals(1, persistence.loadCount.get(), "collapse state must be read once on plugin enable");
        assertTrue(persistence.saved.isEmpty());

        final FakePanelSurface surface = new FakePanelSurface(
                new PhysicsSimulatorParameterState("Hair", List.of("ParamAngleX"), List.of("ParamHairFront")));
        surfaceListeners.forEach(l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface)));

        assertEquals(SlotPosition.TOP, surface.attachedPosition);
        assertEquals(3, surface.sections.size());
        assertEquals(
                List.of(HostPanelItem.nativeParameterRow("ParamAngleX")),
                surface.sections.get(1).items());
        assertTrue(surface.sections.get(2).items().isEmpty(), "outputs start collapsed from persisted state");
        assertTrue(surface.sections.get(2).title().startsWith("▸ "));

        // Toggle inputs -> collapsed, written immediately.
        surface.clickSection("inputs");
        assertTrue(surface.sections.get(1).items().isEmpty());
        assertTrue(surface.sections.get(1).title().startsWith("▸ "));
        assertEquals(List.of(new CollapseStateStore.Snapshot(true, true)), persistence.saved);

        // Toggle outputs -> expanded, native output row appears.
        surface.clickSection("outputs");
        assertEquals(
                List.of(HostPanelItem.nativeParameterRow("ParamHairFront")),
                surface.sections.get(2).items());
        assertTrue(surface.sections.get(2).title().startsWith("▾ "));
        assertEquals(
                List.of(new CollapseStateStore.Snapshot(true, true), new CollapseStateStore.Snapshot(true, false)),
                persistence.saved);

        plugin.disable();
        assertTrue(surfaceListeners.isEmpty());
        assertTrue(surface.detached.get());
    }

    @Test
    void preferencesStorePersistsAcrossRestarts() throws Exception {
        final String node = TEST_PREFS_PREFIX + UUID.randomUUID();
        try {
            final CollapseStateStore.Persistence persistence =
                    CollapseStateStore.userPreferencesPersistence(node, NoopPluginLogger.INSTANCE);
            final CollapseStateStore first = new CollapseStateStore(persistence);
            assertFalse(first.current().inputsCollapsed());
            assertFalse(first.current().outputsCollapsed());
            first.toggleOutputs();

            final CollapseStateStore second = new CollapseStateStore(persistence);
            assertFalse(second.current().inputsCollapsed());
            assertTrue(second.current().outputsCollapsed());
        } finally {
            Preferences.userRoot().node(node).removeNode();
        }
    }

    private static PluginContext contextWith(final HostPanelSurfaceService service) {
        final var services = PluginServices.builder()
                .install(HostPanelSurfaceService.class, service)
                .build();
        final PluginLocalization localization = (PluginLocalization) Proxy.newProxyInstance(
                PluginLocalization.class.getClassLoader(),
                new Class<?>[] {PluginLocalization.class},
                (proxy, method, args) -> {
                    if ("text".equals(method.getName()) && args != null && args.length >= 2) {
                        return args[1];
                    }
                    return args != null && args.length > 0 ? String.valueOf(args[0]) : "";
                });
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "services" -> services;
                        case "logger" -> NoopPluginLogger.INSTANCE;
                        case "localization" -> localization;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    private static final class RecordingPersistence implements CollapseStateStore.Persistence {
        private final AtomicInteger loadCount = new AtomicInteger();
        private final List<CollapseStateStore.Snapshot> saved = new ArrayList<>();
        private CollapseStateStore.Snapshot stored;

        private RecordingPersistence(final CollapseStateStore.Snapshot initial) {
            this.stored = initial;
        }

        @Override
        public CollapseStateStore.Snapshot load() {
            loadCount.incrementAndGet();
            return stored;
        }

        @Override
        public void save(final CollapseStateStore.Snapshot state) {
            stored = state;
            saved.add(state);
        }
    }

    private static final class FakePanelSurface implements HostPanelSurface {
        private final PhysicsSimulatorParameterState state;
        private SlotPosition attachedPosition;
        private List<HostPanelSection> sections = List.of();
        private Consumer<String> headerClick;
        private final AtomicBoolean detached = new AtomicBoolean();

        private FakePanelSurface(final PhysicsSimulatorParameterState state) {
            this.state = state;
        }

        private void clickSection(final String sectionId) {
            headerClick.accept(sectionId);
        }

        @Override
        public String surfaceId() {
            return HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID;
        }

        @Override
        public Registration attachSectionedContent(
                final SlotPosition position,
                final List<HostPanelSection> sections,
                final Consumer<String> onSectionHeaderClick) {
            this.attachedPosition = position;
            this.sections = List.copyOf(sections);
            this.headerClick = onSectionHeaderClick;
            return () -> detached.set(true);
        }

        @Override
        public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
            this.sections = List.copyOf(sections);
        }

        @Override
        public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
            return Optional.of(state);
        }

        @Override
        public Registration subscribePhysicsParameterState(final Consumer<PhysicsSimulatorParameterState> listener) {
            return () -> {};
        }
    }
}

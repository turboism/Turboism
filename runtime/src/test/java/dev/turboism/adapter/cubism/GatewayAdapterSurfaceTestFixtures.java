package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Lightweight {@code dev.turboism.adapter.cubism} test fixtures used by gateway permission tests
 * to verify package-based fallback classification against concrete adapter-package classes.
 */
public final class GatewayAdapterSurfaceTestFixtures {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private GatewayAdapterSurfaceTestFixtures() {}

    public static HostPanelSurface newPanelSurface() {
        return new AdapterPanelSurface();
    }

    public static HostTableSurface newTableSurface() {
        return new AdapterTableSurface();
    }

    public static Object newInternalAdapterObject() {
        return new InternalAdapterObject();
    }

    public static CubismFacadeImpl newCubismFacade(final List<PluginPermission> permissions) {
        return newCubismFacade(permissions, RuntimeTextureAtlasEditorSession.unavailable());
    }

    public static CubismFacadeImpl newCubismFacade(
            final List<PluginPermission> permissions, final RuntimeTextureAtlasEditorSession editorSession) {
        return CubismFacadeImpl.builder(
                        RecordingHostSnapshotSource.empty(),
                        new CubismPermissionGate("plugin.gateway-test", permissions, event -> {}, FIXED_CLOCK))
                .textureAtlasEditorSession(editorSession)
                .build();
    }

    public static AnimationDocument newPermissionCheckedAnimationDocument(
            final CubismFacadeImpl facade, final AnimationDocument delegate) {
        return dev.turboism.adapter.cubism.permission.PermissionCheckedWrappers.wrapAnimationDocument(
                facade.permissionSupport(), delegate);
    }

    private static final class AdapterPanelSurface implements HostPanelSurface {

        @Override
        public String surfaceId() {
            return HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID;
        }

        @Override
        public Registration attachSectionedContent(
                final SlotPosition position,
                final List<HostPanelSection> sections,
                final Consumer<String> onSectionHeaderClick) {
            return () -> {};
        }

        @Override
        public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {}

        @Override
        public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
            return Optional.empty();
        }

        @Override
        public Registration subscribePhysicsParameterState(final Consumer<PhysicsSimulatorParameterState> listener) {
            return () -> {};
        }
    }

    private static final class AdapterTableSurface implements HostTableSurface {

        @Override
        public String tableId() {
            return HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID;
        }

        @Override
        public String scopeId() {
            return "test-scope";
        }

        @Override
        public List<HostTableRow> rows() {
            return List.of();
        }

        @Override
        public Registration setColumnHeaderCheckBox(
                final int columnIndex, final HeaderCheckState state, final Runnable onClick) {
            return () -> {};
        }

        @Override
        public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {}

        @Override
        public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
            return () -> {};
        }

        @Override
        public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {}
    }

    private static final class InternalAdapterObject {}
}

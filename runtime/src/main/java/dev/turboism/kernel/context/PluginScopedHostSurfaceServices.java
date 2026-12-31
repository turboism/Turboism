package dev.turboism.kernel.context;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterPanelSurface;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Plugin-scoped wrappers for {@link HostTableSurfaceService} and {@link HostPanelSurfaceService}
 * that bind every lifecycle, row-change, and parameter-state subscription to the calling plugin's
 * {@link PluginEventOwnerKey} and adopt all returned registrations into its {@link DisposableScope}.
 */
public final class PluginScopedHostSurfaceServices {

    private PluginScopedHostSurfaceServices() {}

    /**
     * Wraps a {@link PhysicsEditorCoordinator} as a plugin-scoped {@link HostTableSurfaceService}.
     *
     * @param coordinator backing coordinator
     * @param owner plugin generation owner key
     * @param scope plugin disposable scope adopting returned registrations
     * @return plugin-scoped table surface service
     */
    public static HostTableSurfaceService tableService(
            final PhysicsEditorCoordinator coordinator, final PluginEventOwnerKey owner, final DisposableScope scope) {
        return new PluginScopedHostTableSurfaceService(coordinator, owner, scope);
    }

    /**
     * Wraps a {@link PhysicsEditorCoordinator} as a plugin-scoped {@link HostPanelSurfaceService}.
     *
     * @param coordinator backing coordinator
     * @param owner plugin generation owner key
     * @param scope plugin disposable scope adopting returned registrations
     * @return plugin-scoped panel surface service
     */
    public static HostPanelSurfaceService panelService(
            final PhysicsEditorCoordinator coordinator, final PluginEventOwnerKey owner, final DisposableScope scope) {
        return new PluginScopedHostPanelSurfaceService(coordinator, owner, scope);
    }

    private static Registration adopt(final DisposableScope scope, final Registration raw) {
        if (raw == null) {
            return () -> {};
        }
        final Registration scopeRegistration;
        try {
            scopeRegistration = scope.register(raw);
        } catch (IllegalStateException scopeClosed) {
            raw.close();
            throw scopeClosed;
        }
        return new AdoptedRegistration(raw, scopeRegistration);
    }

    private record AdoptedRegistration(Registration raw, Registration scopeRegistration) implements Registration {
        @Override
        public void close() {
            scopeRegistration.close();
        }
    }

    private static final class PluginScopedHostTableSurfaceService implements HostTableSurfaceService {
        private final PhysicsEditorCoordinator coordinator;
        private final PluginEventOwnerKey owner;
        private final DisposableScope scope;
        private final Object viewLock = new Object();
        private final Map<HostTableSurface, HostTableSurface> scopedViews = new WeakHashMap<>();

        private PluginScopedHostTableSurfaceService(
                final PhysicsEditorCoordinator coordinator,
                final PluginEventOwnerKey owner,
                final DisposableScope scope) {
            this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
            this.owner = Objects.requireNonNull(owner, "owner");
            this.scope = Objects.requireNonNull(scope, "scope");
        }

        @Override
        public Registration subscribeTables(final String tableId, final Consumer<HostTableEvent> listener) {
            Objects.requireNonNull(tableId, "tableId");
            Objects.requireNonNull(listener, "listener");
            final Registration raw = coordinator.subscribeTables(owner, tableId, event -> {
                if (event == null) {
                    listener.accept(null);
                    return;
                }
                final HostTableSurface scoped =
                        resolveView(event.surface(), event.kind() == HostTableEvent.Kind.CLOSED);
                listener.accept(new HostTableEvent(event.kind(), scoped));
            });
            return adopt(scope, raw);
        }

        private HostTableSurface resolveView(final HostTableSurface raw, final boolean evict) {
            if (raw == null) {
                return null;
            }
            synchronized (viewLock) {
                final HostTableSurface existing = evict ? scopedViews.remove(raw) : scopedViews.get(raw);
                if (existing != null) {
                    return existing;
                }
                final HostTableSurface created = new PluginScopedHostTableSurface(coordinator, raw, owner, scope);
                if (!evict) {
                    scopedViews.put(raw, created);
                }
                return created;
            }
        }
    }

    private static final class PluginScopedHostTableSurface implements HostTableSurface {
        private final PhysicsEditorCoordinator coordinator;
        private final HostTableSurface delegate;
        private final PluginEventOwnerKey owner;
        private final DisposableScope scope;

        private PluginScopedHostTableSurface(
                final PhysicsEditorCoordinator coordinator,
                final HostTableSurface delegate,
                final PluginEventOwnerKey owner,
                final DisposableScope scope) {
            this.coordinator = coordinator;
            this.delegate = delegate;
            this.owner = owner;
            this.scope = scope;
        }

        @Override
        public String tableId() {
            return delegate.tableId();
        }

        @Override
        public String scopeId() {
            return delegate.scopeId();
        }

        @Override
        public List<HostTableRow> rows() {
            return delegate.rows();
        }

        @Override
        public Registration setColumnHeaderCheckBox(
                final int columnIndex, final HeaderCheckState state, final Runnable onClick) {
            return adopt(scope, delegate.setColumnHeaderCheckBox(columnIndex, state, onClick));
        }

        @Override
        public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {
            delegate.updateColumnHeaderCheckBox(columnIndex, state);
        }

        @Override
        public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
            return adopt(scope, coordinator.subscribeRowChanges(owner, delegate, listener));
        }

        @Override
        public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
            delegate.applyRowEnabledStates(desiredStates);
        }
    }

    private static final class PluginScopedHostPanelSurfaceService implements HostPanelSurfaceService {
        private final PhysicsEditorCoordinator coordinator;
        private final PluginEventOwnerKey owner;
        private final DisposableScope scope;
        private final Object viewLock = new Object();
        private final Map<HostPanelSurface, HostPanelSurface> scopedViews = new WeakHashMap<>();

        private PluginScopedHostPanelSurfaceService(
                final PhysicsEditorCoordinator coordinator,
                final PluginEventOwnerKey owner,
                final DisposableScope scope) {
            this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
            this.owner = Objects.requireNonNull(owner, "owner");
            this.scope = Objects.requireNonNull(scope, "scope");
        }

        @Override
        public Registration subscribeSurfaces(final String surfaceId, final Consumer<HostPanelSurfaceEvent> listener) {
            Objects.requireNonNull(surfaceId, "surfaceId");
            Objects.requireNonNull(listener, "listener");
            final Registration raw = coordinator.subscribeSurfaces(owner, surfaceId, event -> {
                if (event == null) {
                    listener.accept(null);
                    return;
                }
                final HostPanelSurface scoped =
                        resolveView(event.surface(), event.kind() == HostPanelSurfaceEvent.Kind.CLOSED);
                listener.accept(new HostPanelSurfaceEvent(event.kind(), scoped));
            });
            return adopt(scope, raw);
        }

        private HostPanelSurface resolveView(final HostPanelSurface raw, final boolean evict) {
            if (raw == null) {
                return null;
            }
            synchronized (viewLock) {
                final HostPanelSurface existing = evict ? scopedViews.remove(raw) : scopedViews.get(raw);
                if (existing != null) {
                    return existing;
                }
                final HostPanelSurface created = new PluginScopedHostPanelSurface(raw, owner, scope);
                if (!evict) {
                    scopedViews.put(raw, created);
                }
                return created;
            }
        }
    }

    private static final class PluginScopedHostPanelSurface implements HostPanelSurface {
        private final HostPanelSurface delegate;
        private final PluginEventOwnerKey owner;
        private final DisposableScope scope;

        private PluginScopedHostPanelSurface(
                final HostPanelSurface delegate, final PluginEventOwnerKey owner, final DisposableScope scope) {
            this.delegate = delegate;
            this.owner = owner;
            this.scope = scope;
        }

        @Override
        public String surfaceId() {
            return delegate.surfaceId();
        }

        @Override
        public Registration attachSectionedContent(
                final SlotPosition position,
                final List<HostPanelSection> sections,
                final Consumer<String> onSectionHeaderClick) {
            return adopt(scope, delegate.attachSectionedContent(position, sections, onSectionHeaderClick));
        }

        @Override
        public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
            final Registration rawHandle = handle instanceof AdoptedRegistration adopted ? adopted.raw() : handle;
            delegate.updateSectionedContent(rawHandle, sections);
        }

        @Override
        public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
            return delegate.physicsParameterState();
        }

        @Override
        public Registration subscribePhysicsParameterState(final Consumer<PhysicsSimulatorParameterState> listener) {
            final Registration raw = delegate instanceof NativePhysicsParameterPanelSurface nativeSurface
                    ? nativeSurface.subscribePhysicsParameterState(owner, listener)
                    : delegate.subscribePhysicsParameterState(listener);
            return adopt(scope, raw);
        }
    }
}

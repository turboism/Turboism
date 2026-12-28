package dev.turboism.adapter.cubism.physics;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterOverview;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterPanelSurface;
import dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.physics.PhysicsEditorContribution;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;

/** Runtime-owned physics editor lifecycle, native UI surfaces, and transactional bulk mutation. */
public final class PhysicsEditorCoordinator implements HostTableSurfaceService, HostPanelSurfaceService, AutoCloseable {
    private static final String INSTALL_MARKER = "turboism.physics.controller";
    private static final String SURFACE_MARKER = "turboism.physics.tableSurface";
    private static final String STATE_MARKER = "turboism.physics.state";
    private static final String DIAGNOSTIC_COMPONENT = "physics-editor";
    private static final String TABLE_MODEL_PROPERTY = "model";
    private static final String SELECTION_MODEL_PROPERTY = "selectionModel";
    private static final String GUID_UUID_GETTER = hostSymbol("guid.getUuidString");
    private static final String SOURCES_GETTER = "getSources";
    private static final String ENABLE_GETTER = "getEnable";
    private static final String ENABLE_SETTER = "setEnable";
    private static final String IDENTITY_GETTER = "getGuid";
    private static final int ENABLE_COLUMN = 0;
    private static final int PRIORITY_COLUMN = 1;

    private final Object lock = new Object();
    private final RuntimePreviewSurfaceRegistry previewSurfaces;
    private final Supplier<java.util.Locale> effectiveLocale;
    private final Supplier<Optional<String>> activeModelIdentity;
    private final boolean ownsPreviewSurfaces;

    @SuppressWarnings("deprecation") // Retains legacy PhysicsEditorContribution state for plugin compatibility
    private PhysicsEditorContribution contribution;

    private boolean legacyRetainOnReopen;

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.physics-editor";
    private final List<Controller> controllers = new ArrayList<>();
    private final List<WeakReference<NativePhysicsParameterOverview>> parameterOverviews = new ArrayList<>();
    private final List<TrackedTableReference> tableSurfaces = new ArrayList<>();
    private final List<TrackedPanelReference> panelSurfaces = new ArrayList<>();
    private final List<TableSubscription> tableSubscriptions = new ArrayList<>();
    private final List<PanelSubscription> panelSubscriptions = new ArrayList<>();
    private final Map<String, Map<String, Boolean>> retainedByModel = new HashMap<>();
    private final Map<IdentityWeakKey, Map<String, Boolean>> retainedBySourceList = new HashMap<>();
    private final ReferenceQueue<Object> sourceListQueue = new ReferenceQueue<>();
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private Registration projectFileSubscription;
    private boolean closed;

    private record TableSurfaceEvent(String tableId, HostTableEvent event) implements EventBus.TurboismEvent {}

    private record PanelSurfaceEvent(String surfaceId, HostPanelSurfaceEvent event) implements EventBus.TurboismEvent {}

    private record TableRowChangeEvent(NativeTableSurface surface, List<HostTableRow> rows)
            implements EventBus.TurboismEvent {}

    /**
     * Creates a coordinator owning a private preview surface registry.
     *
     * <p>Used where no host session is composed, so preview panels are never registered and the
     * preview capabilities resolve nothing.</p>
     */
    public PhysicsEditorCoordinator() {
        this(new RuntimePreviewSurfaceRegistry(), CubismHostLocale::resolve, Optional::empty, true);
    }

    /**
     * @param previewSurfaces the host-session-owned preview surface registry every constructed
     *     preview panel is registered with, never {@code null}
     */
    public PhysicsEditorCoordinator(final RuntimePreviewSurfaceRegistry previewSurfaces) {
        this(previewSurfaces, CubismHostLocale::resolve);
    }

    /**
     * @param previewSurfaces the host-session-owned preview surface registry every constructed
     *     preview panel is registered with, never {@code null}
     * @param effectiveLocale resolves the runtime locale for parameter overview labels, never
     *     {@code null}
     */
    public PhysicsEditorCoordinator(
            final RuntimePreviewSurfaceRegistry previewSurfaces, final Supplier<java.util.Locale> effectiveLocale) {
        this(previewSurfaces, effectiveLocale, Optional::empty, false);
    }

    /**
     * @param previewSurfaces the host-session-owned preview surface registry every constructed
     *     preview panel is registered with, never {@code null}
     * @param effectiveLocale resolves the runtime locale for parameter overview labels, never
     *     {@code null}
     * @param activeModelIdentity resolves the active model or document identity used to scope
     *     retained group overrides per model, never {@code null}
     */
    public PhysicsEditorCoordinator(
            final RuntimePreviewSurfaceRegistry previewSurfaces,
            final Supplier<java.util.Locale> effectiveLocale,
            final Supplier<Optional<String>> activeModelIdentity) {
        this(previewSurfaces, effectiveLocale, activeModelIdentity, false);
    }

    private PhysicsEditorCoordinator(
            final RuntimePreviewSurfaceRegistry previewSurfaces,
            final Supplier<java.util.Locale> effectiveLocale,
            final Supplier<Optional<String>> activeModelIdentity,
            final boolean ownsPreviewSurfaces) {
        this.previewSurfaces = Objects.requireNonNull(previewSurfaces, "previewSurfaces");
        this.effectiveLocale = Objects.requireNonNull(effectiveLocale, "effectiveLocale");
        this.activeModelIdentity = Objects.requireNonNull(activeModelIdentity, "activeModelIdentity");
        this.ownsPreviewSurfaces = ownsPreviewSurfaces;
    }

    /**
     * Attaches to the session event broker for model-close cleanup, table/panel/row event
     * subscriptions, and retained {@link HostTableEvent} / {@link HostPanelSurfaceEvent} replay on
     * the unified {@code EventBus}, migrating any active subscriptions cleanly.
     *
     * @param broker session event broker to attach, never {@code null}
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        final List<NativeTableSurface> existingTables;
        final List<LivePanelSurface> existingPanels;
        final boolean brokerChanged;
        synchronized (lock) {
            if (eventBroker != target && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Physics editor coordinator already belongs to another broker.");
            }
            if (closed) return;
            brokerChanged = eventBroker != target;
            if (!brokerChanged && projectFileSubscription != null) {
                return;
            }
            final PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
            if (projectFileSubscription != null) {
                previousRegistrations.add(projectFileSubscription);
            }
            projectFileSubscription = target.subscribeInternal(
                    owner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, this::onProjectFileAfter);
            if (brokerChanged) {
                eventBroker = target;
                internalOwner = owner;
                final List<TableSubscription> existingTableSubs = List.copyOf(tableSubscriptions);
                tableSubscriptions.clear();
                for (TableSubscription existing : existingTableSubs) {
                    previousRegistrations.add(existing.registration());
                    tableSubscriptions.add(bindTableSubscriptionLocked(existing.tableId(), existing.listener()));
                }
                final List<PanelSubscription> existingPanelSubs = List.copyOf(panelSubscriptions);
                panelSubscriptions.clear();
                for (PanelSubscription existing : existingPanelSubs) {
                    previousRegistrations.add(existing.registration());
                    panelSubscriptions.add(bindPanelSubscriptionLocked(existing.surfaceId(), existing.listener()));
                }
                for (NativeTableSurface surface : liveTableSurfaces()) {
                    surface.migrateRowListenersLocked(previousRegistrations);
                }
                for (NativePhysicsParameterPanelSurface panelSurface : livePanelSurfaces()) {
                    panelSurface.attachEventBroker(target);
                }
            }
            existingTables = brokerChanged ? liveTableSurfaces() : List.of();
            existingPanels = brokerChanged ? liveTrackedPanelSurfaces() : List.of();
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
        for (final NativeTableSurface surface : existingTables) {
            publishRetainedTableOpen(surface);
        }
        for (final LivePanelSurface entry : existingPanels) {
            publishRetainedPanelOpen(entry.surface(), entry.retentionKey(), entry.closed());
        }
    }

    private void onProjectFileAfter(final ProjectFileLifecycleEvent.After event) {
        final ProjectFileOperationResult result = event.result();
        if (!result.succeeded() || result.request().operation() != ProjectFileOperationType.CLOSE) {
            return;
        }
        result.content()
                .filter(content -> content.kind() == ProjectContentKind.MODEL)
                .ifPresent(content -> removeModel(content.contentId()));
    }

    /**
     * Removes retained group overrides for a closed model or document identity.
     *
     * @param modelId the model id
     */
    public void removeModel(final String modelId) {
        if (modelId == null || modelId.isBlank()) return;
        synchronized (lock) {
            retainedByModel.remove(modelId);
            expungeStaleSourceKeysLocked();
        }
    }

    /**
     * Exposes the deprecated {@link PhysicsEditorService} view for compatibility with existing
     * third-party plugins.
     *
     * @return the as physics editor service
     */
    @SuppressWarnings("deprecation") // Exposes deprecated PhysicsEditorService view for plugin compatibility
    public PhysicsEditorService asPhysicsEditorService() {
        return new PhysicsEditorService() {
            @Override
            public Registration contribute(final PhysicsEditorContribution requested) {
                return PhysicsEditorCoordinator.this.contribute(requested);
            }

            @Override
            public boolean isAvailable() {
                return PhysicsEditorCoordinator.this.isAvailable();
            }
        };
    }

    /**
     * Registers a legacy Physics Settings contribution. Closing the returned {@link Registration}
     * withdraws the contribution.
     *
     * @param requested the requested
     * @return the contribute
     */
    @SuppressWarnings("deprecation") // Implements deprecated PhysicsEditorService.contribute for plugin compatibility
    public Registration contribute(final PhysicsEditorContribution requested) {
        Objects.requireNonNull(requested, "contribution");
        synchronized (lock) {
            if (closed) throw new IllegalStateException("physics editor coordinator is closed");
            if (contribution != null)
                throw new IllegalStateException("physics editor contribution is already registered");
            contribution = requested;
            legacyRetainOnReopen = requested.retainEnabledGroupsOnReopen();
        }
        return () -> clearContribution(requested);
    }

    @Override
    public Registration subscribeTables(final String tableId, final Consumer<HostTableEvent> listener) {
        Objects.requireNonNull(tableId, "tableId");
        Objects.requireNonNull(listener, "listener");
        final TableSubscription subscription;
        final List<NativeTableSurface> existing;
        synchronized (lock) {
            if (closed) {
                return () -> {};
            }
            subscription = bindTableSubscriptionLocked(tableId, listener);
            tableSubscriptions.add(subscription);
            existing = liveTableSurfaces();
        }
        for (final NativeTableSurface surface : existing) {
            if (tableId.equals(surface.tableId())) {
                listener.accept(new HostTableEvent(HostTableEvent.Kind.OPENED, surface));
            }
        }
        return () -> {
            final Registration toClose;
            synchronized (lock) {
                toClose = tableSubscriptions.remove(subscription) ? subscription.registration() : null;
                if (toClose != null && !shouldRetainGroupStatesLocked()) {
                    clearRetainedStatesLocked();
                }
            }
            if (toClose != null) {
                toClose.close();
            }
        };
    }

    private TableSubscription bindTableSubscriptionLocked(
            final String tableId, final Consumer<HostTableEvent> listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, TableSurfaceEvent.class, EventPriority.NORMAL, event -> {
                    if (!tableId.equals(event.tableId())) return;
                    if (event.event().kind() == HostTableEvent.Kind.CLOSED) {
                        try {
                            listener.accept(event.event());
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                    "physics-editor", "Physics table surface close listener failed safely", failure);
                        }
                    } else {
                        listener.accept(event.event());
                    }
                });
        return new TableSubscription(tableId, listener, registration);
    }

    @Override
    public Registration subscribeSurfaces(final String surfaceId, final Consumer<HostPanelSurfaceEvent> listener) {
        Objects.requireNonNull(surfaceId, "surfaceId");
        Objects.requireNonNull(listener, "listener");
        final PanelSubscription subscription;
        final List<NativePhysicsParameterPanelSurface> existing;
        synchronized (lock) {
            if (closed) {
                return () -> {};
            }
            subscription = bindPanelSubscriptionLocked(surfaceId, listener);
            panelSubscriptions.add(subscription);
            existing = livePanelSurfaces();
        }
        for (final NativePhysicsParameterPanelSurface surface : existing) {
            if (surfaceId.equals(surface.surfaceId())) {
                listener.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface));
            }
        }
        return () -> {
            final Registration toClose;
            synchronized (lock) {
                toClose = panelSubscriptions.remove(subscription) ? subscription.registration() : null;
            }
            if (toClose != null) {
                toClose.close();
            }
        };
    }

    private PanelSubscription bindPanelSubscriptionLocked(
            final String surfaceId, final Consumer<HostPanelSurfaceEvent> listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, PanelSurfaceEvent.class, EventPriority.NORMAL, event -> {
                    if (surfaceId.equals(event.surfaceId())) {
                        listener.accept(event.event());
                    }
                });
        return new PanelSubscription(surfaceId, listener, registration);
    }

    /**
     * Attaches the registered contribution and generic table surface to a newly constructed host
     * Physics Settings panel.
     *
     * @param panel the native Physics Settings panel, never {@code null}
     * @param profile the resolved host profile for the panel, never {@code null}
     */
    public void onPanelConstructed(final Object panel, final PhysicsEditorHostProfile profile) {
        Objects.requireNonNull(panel, "panel");
        Objects.requireNonNull(profile, "profile");
        @SuppressWarnings("deprecation") // Reads legacy PhysicsEditorContribution for plugin compatibility
        final PhysicsEditorContribution active;
        synchronized (lock) {
            if (closed) return;
            active = contribution;
        }
        runOnEdt(() -> {
            if (active != null) {
                install(panel, profile, active);
            }
            installTableSurface(panel, profile);
        });
    }

    /**
     * Exposes a newly constructed simulator parameter panel to {@link HostPanelSurfaceService}
     * subscribers, falling back to the legacy overview when only a deprecated contribution is
     * registered.
     *
     * @param panel the native simulator parameter panel, never {@code null}
     */
    public void onParameterPanelConstructed(final Object panel) {
        Objects.requireNonNull(panel, "panel");
        @SuppressWarnings("deprecation") // Reads legacy PhysicsEditorContribution for plugin compatibility
        final PhysicsEditorContribution active;
        synchronized (lock) {
            if (closed) return;
            active = contribution;
        }
        runOnEdt(() -> {
            final NativePhysicsParameterPanelSurface surface = installPanelSurface(panel);
            if (active != null && (surface == null || !surface.hasAttachedContent())) {
                installParameterOverview(panel, active);
            }
        });
    }

    /**
     * Notifies live simulator parameter panel surfaces and legacy overviews that physics state may
     * have changed, scheduling one coalesced EDT refresh pass on each live panel.
     */
    public void notifyPhysicsStateChanged() {
        final List<NativePhysicsParameterPanelSurface> livePanels;
        final List<NativePhysicsParameterOverview> liveOverviews;
        synchronized (lock) {
            if (closed) {
                return;
            }
            livePanels = livePanelSurfaces();
            liveOverviews = liveParameterOverviews();
        }
        for (final NativePhysicsParameterPanelSurface surface : livePanels) {
            surface.requestRefresh();
        }
        for (final NativePhysicsParameterOverview overview : liveOverviews) {
            overview.requestRefresh();
        }
    }

    /**
     * Registers a newly constructed native preview panel with the preview surface registry.
     *
     * <p>Registration is unconditional: reading preview frames and attaching a control strip belong
     * to the preview capability, not to a Physics Settings contribution, so a plugin that only
     * records previews still resolves the surface.</p>
     *
     * @param panel the host preview panel, never {@code null}
     */
    public void onPreviewConstructed(final Object panel) {
        Objects.requireNonNull(panel, "panel");
        synchronized (lock) {
            if (closed) return;
        }
        previewSurfaces.register(panel);
    }

    @Override
    public boolean isAvailable() {
        synchronized (lock) {
            return !closed;
        }
    }

    @Override
    public void close() {
        final List<Controller> stale;
        final List<NativePhysicsParameterOverview> staleOverviews;
        final List<NativeTableSurface> staleTables;
        final List<NativePhysicsParameterPanelSurface> stalePanels;
        final List<Object> staleTableKeys;
        final List<Object> stalePanelKeys;
        final RuntimeEventBroker broker;
        final List<Registration> staleRegistrations = new ArrayList<>();
        synchronized (lock) {
            if (closed) return;
            closed = true;
            broker = eventBroker;
            if (projectFileSubscription != null) {
                staleRegistrations.add(projectFileSubscription);
                projectFileSubscription = null;
            }
            contribution = null;
            legacyRetainOnReopen = false;
            clearRetainedStatesLocked();
            stale = List.copyOf(controllers);
            controllers.clear();
            staleOverviews = liveParameterOverviews();
            parameterOverviews.clear();
            staleTables = liveTableSurfaces();
            staleTableKeys =
                    tableSurfaces.stream().map(entry -> entry.retentionKey).toList();
            tableSurfaces.clear();
            stalePanels = livePanelSurfaces();
            stalePanelKeys =
                    panelSurfaces.stream().map(entry -> entry.retentionKey).toList();
            panelSurfaces.clear();
            for (TableSubscription subscription : tableSubscriptions) {
                staleRegistrations.add(subscription.registration());
            }
            tableSubscriptions.clear();
            for (PanelSubscription subscription : panelSubscriptions) {
                staleRegistrations.add(subscription.registration());
            }
            panelSubscriptions.clear();
            for (NativeTableSurface surface : staleTables) {
                surface.drainRowRegistrationsLocked(staleRegistrations);
            }
        }
        for (final Object key : staleTableKeys) {
            evictRetainedEvent(broker, HostTableEvent.class, key);
        }
        for (final Object key : stalePanelKeys) {
            evictRetainedEvent(broker, HostPanelSurfaceEvent.class, key);
        }
        for (Registration registration : staleRegistrations) {
            registration.close();
        }
        runOnEdt(() -> {
            stale.forEach(Controller::close);
            staleOverviews.forEach(NativePhysicsParameterOverview::close);
            staleTables.forEach(NativeTableSurface::close);
            stalePanels.forEach(NativePhysicsParameterPanelSurface::close);
        });
        if (ownsPreviewSurfaces) previewSurfaces.close();
    }

    // Contribution clearing is scoped to the exact instance that registered it; retains deprecated contribution
    // support.
    @SuppressWarnings({"ReferenceEquality", "deprecation"})
    private void clearContribution(final PhysicsEditorContribution expected) {
        final List<Controller> stale;
        final List<NativePhysicsParameterOverview> staleOverviews;
        synchronized (lock) {
            if (contribution != expected) return;
            contribution = null;
            legacyRetainOnReopen = false;
            if (!shouldRetainGroupStatesLocked()) {
                clearRetainedStatesLocked();
            }
            stale = List.copyOf(controllers);
            controllers.clear();
            staleOverviews = liveParameterOverviews();
            parameterOverviews.clear();
        }
        runOnEdt(() -> {
            stale.forEach(Controller::close);
            staleOverviews.forEach(NativePhysicsParameterOverview::close);
        });
    }

    // The active contribution is a handle: a replaced instance invalidates the deferred install; retains deprecated
    // contribution support.
    @SuppressWarnings({"ReferenceEquality", "deprecation"})
    private void install(
            final Object panel, final PhysicsEditorHostProfile profile, final PhysicsEditorContribution active) {
        try {
            final Object tableArea = invoke(panel, profile.tableGetter());
            final Object tableValue = tableArea == null ? null : invoke(tableArea, "getJTable");
            final Object outer = field(panel, profile.outerField());
            if (!(tableValue instanceof JTable table) || outer == null || !looksLikePhysicsTable(table)) return;
            if (table.getClientProperty(INSTALL_MARKER) instanceof Controller) return;
            final Controller controller = new Controller(table, outer, profile);
            controller.install(active);
            table.putClientProperty(INSTALL_MARKER, controller);
            synchronized (lock) {
                if (closed || contribution != active) controller.close();
                else controllers.add(controller);
            }
            dev.turboism.runtime.log.RuntimeDiagnostics.debug("physics-editor", "Installed physics editor controls");
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "physics-editor", "Physics editor control installation failed safely", failure);
        }
    }

    // Retains deprecated PhysicsEditorContribution fallback and checks handle identity.
    @SuppressWarnings({"ReferenceEquality", "deprecation"})
    private void installParameterOverview(final Object panel, final PhysicsEditorContribution active) {
        try {
            final boolean stale;
            synchronized (lock) {
                stale = closed || contribution != active;
            }
            if (stale) return;
            final NativePhysicsParameterOverview overview =
                    NativePhysicsParameterOverview.attach(panel, effectiveLocale.get());
            if (overview == null) return;
            boolean discard;
            synchronized (lock) {
                discard = closed || contribution != active;
                if (!discard) {
                    parameterOverviews.removeIf(reference -> reference.get() == null);
                    parameterOverviews.add(new WeakReference<>(overview));
                }
            }
            if (discard) overview.close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "physics-editor", "Physics parameter overview installation failed safely", failure);
        }
    }

    private List<NativePhysicsParameterOverview> liveParameterOverviews() {
        final List<NativePhysicsParameterOverview> live = new ArrayList<>();
        for (final WeakReference<NativePhysicsParameterOverview> reference : parameterOverviews) {
            final NativePhysicsParameterOverview overview = reference.get();
            if (overview != null) live.add(overview);
        }
        return live;
    }

    private List<NativeTableSurface> liveTableSurfaces() {
        final List<NativeTableSurface> live = new ArrayList<>();
        for (final TrackedTableReference entry : tableSurfaces) {
            final NativeTableSurface surface = entry.get();
            if (surface != null && !surface.closed && !surface.closing) live.add(surface);
        }
        return live;
    }

    private List<NativePhysicsParameterPanelSurface> livePanelSurfaces() {
        final List<NativePhysicsParameterPanelSurface> live = new ArrayList<>();
        for (final TrackedPanelReference entry : panelSurfaces) {
            final NativePhysicsParameterPanelSurface surface = entry.get();
            if (surface != null && !entry.closed.get()) live.add(surface);
        }
        return live;
    }

    private List<LivePanelSurface> liveTrackedPanelSurfaces() {
        final List<LivePanelSurface> live = new ArrayList<>();
        for (final TrackedPanelReference entry : panelSurfaces) {
            final NativePhysicsParameterPanelSurface surface = entry.get();
            if (surface != null && !entry.closed.get()) {
                live.add(new LivePanelSurface(surface, entry.retentionKey, entry.closed));
            }
        }
        return live;
    }

    private void installTableSurface(final Object panel, final PhysicsEditorHostProfile profile) {
        try {
            final Object tableArea = invoke(panel, profile.tableGetter());
            final Object tableValue = tableArea == null ? null : invoke(tableArea, "getJTable");
            final Object outer = field(panel, profile.outerField());
            if (!(tableValue instanceof JTable table) || outer == null || !looksLikePhysicsTable(table)) return;
            if (table.getClientProperty(SURFACE_MARKER) instanceof NativeTableSurface) return;
            final NativeTableSurface surface = new NativeTableSurface(table, outer, profile);
            table.putClientProperty(SURFACE_MARKER, surface);
            surface.ensureRowListening();
            surface.installDisposalListener();
            final boolean discard;
            synchronized (lock) {
                discard = closed;
                if (!discard) {
                    tableSurfaces.removeIf(entry -> {
                        final NativeTableSurface referent = entry.get();
                        return referent == null || referent.closed;
                    });
                    tableSurfaces.add(new TrackedTableReference(surface, surface.retentionKey));
                }
            }
            if (discard) {
                surface.close();
                return;
            }
            surface.initializing = true;
            try {
                final HostTableEvent openedEvent = new HostTableEvent(HostTableEvent.Kind.OPENED, surface);
                publishTableSurfaceEvent(surface.tableId(), openedEvent);
                publishRetainedTableOpen(surface);
            } finally {
                surface.initializing = false;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "physics-editor", "Physics table surface registration failed safely", failure);
        }
    }

    private void disposeTableSurface(final NativeTableSurface surface) {
        final boolean shouldDispatch;
        final RuntimeEventBroker broker;
        synchronized (lock) {
            if (surface.closed || surface.closing) {
                return;
            }
            surface.closing = true;
            shouldDispatch = !closed;
            broker = eventBroker;
        }
        try {
            if (shouldDispatch) {
                final HostTableEvent event = new HostTableEvent(HostTableEvent.Kind.CLOSED, surface);
                publishTableSurfaceEvent(surface.tableId(), event);
                publishClosedSurfaceEvent(broker, event, surface.retentionKey);
            } else {
                evictRetainedEvent(broker, HostTableEvent.class, surface.retentionKey);
            }
        } finally {
            surface.close();
            synchronized (lock) {
                tableSurfaces.removeIf(entry -> {
                    final NativeTableSurface referent = entry.get();
                    return referent == null || referent == surface || referent.closed;
                });
            }
        }
    }

    private NativePhysicsParameterPanelSurface installPanelSurface(final Object panel) {
        try {
            final Object retentionKey = new Object();
            final AtomicBoolean panelClosed = new AtomicBoolean();
            final NativePhysicsParameterPanelSurface[] holder = new NativePhysicsParameterPanelSurface[1];
            final RuntimeEventBroker surfaceBroker;
            synchronized (lock) {
                surfaceBroker = eventBroker;
            }
            final NativePhysicsParameterPanelSurface surface = NativePhysicsParameterPanelSurface.tryCreate(
                    panel,
                    () -> {
                        panelClosed.set(true);
                        final NativePhysicsParameterPanelSurface closedSurface = holder[0];
                        if (closedSurface == null) return;
                        captureRetainedGroupFlagsForSimulator(closedSurface);
                        final boolean shouldDispatch;
                        final RuntimeEventBroker broker;
                        synchronized (lock) {
                            panelSurfaces.removeIf(entry -> entry.get() == null || entry.get() == closedSurface);
                            shouldDispatch = !closed;
                            broker = eventBroker;
                        }
                        if (shouldDispatch) {
                            final HostPanelSurfaceEvent closedEvent =
                                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.CLOSED, closedSurface);
                            publishPanelSurfaceEvent(closedSurface.surfaceId(), closedEvent);
                            publishClosedSurfaceEvent(broker, closedEvent, retentionKey);
                        } else {
                            evictRetainedEvent(broker, HostPanelSurfaceEvent.class, retentionKey);
                        }
                    },
                    surfaceBroker);
            if (surface == null) return null;
            holder[0] = surface;
            final boolean discard;
            synchronized (lock) {
                discard = closed;
                if (!discard) {
                    panelSurfaces.removeIf(entry -> entry.get() == null || entry.closed.get());
                    panelSurfaces.add(new TrackedPanelReference(surface, retentionKey, panelClosed));
                    if (eventBroker != null && eventBroker != surfaceBroker) {
                        surface.attachEventBroker(eventBroker);
                    }
                }
            }
            if (discard) {
                surface.close();
                return null;
            }
            restoreRetainedGroupFlagsForSimulator(surface);
            final HostPanelSurfaceEvent openedEvent =
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface);
            publishPanelSurfaceEvent(surface.surfaceId(), openedEvent);
            publishRetainedPanelOpen(surface, retentionKey, panelClosed);
            return surface;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "physics-editor", "Physics parameter panel surface registration failed safely", failure);
            return null;
        }
    }

    private void publishTableSurfaceEvent(final String tableId, final HostTableEvent event) {
        final RuntimeEventBroker broker;
        synchronized (lock) {
            if (closed) return;
            broker = eventBroker;
        }
        if (broker != null) {
            broker.publishRuntimeSync(new TableSurfaceEvent(tableId, event));
        }
    }

    private void publishRetainedTableOpen(final NativeTableSurface surface) {
        final RuntimeEventBroker broker;
        synchronized (lock) {
            if (closed || surface.closed || surface.closing) {
                return;
            }
            broker = eventBroker;
        }
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeRetained(
                    new HostTableEvent(HostTableEvent.Kind.OPENED, surface), surface.retentionKey);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        final boolean shouldEvict;
        synchronized (lock) {
            shouldEvict = closed || surface.closed || surface.closing;
        }
        if (shouldEvict) {
            evictRetainedEvent(broker, HostTableEvent.class, surface.retentionKey);
        }
    }

    private void publishRetainedPanelOpen(
            final NativePhysicsParameterPanelSurface surface,
            final Object retentionKey,
            final AtomicBoolean panelClosed) {
        final RuntimeEventBroker broker;
        synchronized (lock) {
            if (closed || panelClosed.get()) {
                return;
            }
            broker = eventBroker;
        }
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeRetained(
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface), retentionKey);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        final boolean shouldEvict;
        synchronized (lock) {
            shouldEvict = closed || panelClosed.get();
        }
        if (shouldEvict) {
            evictRetainedEvent(broker, HostPanelSurfaceEvent.class, retentionKey);
        }
    }

    private void publishClosedSurfaceEvent(
            final RuntimeEventBroker broker,
            final dev.turboism.sdk.event.TurboismEvent event,
            final Object retentionKey) {
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeEvictingRetained(event, retentionKey);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void evictRetainedEvent(
            final RuntimeEventBroker broker,
            final Class<? extends EventBus.TurboismEvent> eventType,
            final Object retentionKey) {
        if (broker == null) {
            return;
        }
        try {
            broker.evictRuntimeRetained(eventType, retentionKey);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishPanelSurfaceEvent(final String surfaceId, final HostPanelSurfaceEvent event) {
        final RuntimeEventBroker broker;
        synchronized (lock) {
            if (closed) return;
            broker = eventBroker;
        }
        if (broker != null) {
            broker.publishRuntimeSync(new PanelSurfaceEvent(surfaceId, event));
        }
    }

    private static final class TrackedTableReference extends WeakReference<NativeTableSurface> {
        private final Object retentionKey;

        private TrackedTableReference(final NativeTableSurface referent, final Object retentionKey) {
            super(referent);
            this.retentionKey = retentionKey;
        }
    }

    private static final class TrackedPanelReference extends WeakReference<NativePhysicsParameterPanelSurface> {
        private final Object retentionKey;
        private final AtomicBoolean closed;

        private TrackedPanelReference(
                final NativePhysicsParameterPanelSurface referent,
                final Object retentionKey,
                final AtomicBoolean closed) {
            super(referent);
            this.retentionKey = retentionKey;
            this.closed = closed;
        }
    }

    private record LivePanelSurface(
            NativePhysicsParameterPanelSurface surface, Object retentionKey, AtomicBoolean closed) {}

    private record TableSubscription(String tableId, Consumer<HostTableEvent> listener, Registration registration) {}

    private record PanelSubscription(
            String surfaceId, Consumer<HostPanelSurfaceEvent> listener, Registration registration) {}

    private record RowSubscription(Consumer<List<HostTableRow>> listener, Registration registration) {}

    private final class NativeTableSurface extends MouseAdapter
            implements HostTableSurface, TableModelListener, PropertyChangeListener, ListSelectionListener {
        private final Object retentionKey = new Object();
        private final JTable table;
        private final JTableHeader header;
        private final Object outer;
        private final PhysicsEditorHostProfile profile;
        private final TableCellRenderer originalRenderer;
        private final Map<Integer, ColumnHeaderControl> headerControls = new HashMap<>();
        private final List<RowSubscription> rowSubscriptions = new ArrayList<>();
        private final HierarchyListener disposalListener = this::handleHierarchyChanged;
        // Cubism CSimpleTableModel.setValueAt omits TableModelEvent, so observe native table mouse events too.
        private final MouseAdapter tableInputListener = new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                syncRowsFromHostInteraction();
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                syncRowsFromHostInteraction();
            }

            @Override
            public void mouseClicked(final MouseEvent event) {
                syncRowsFromHostInteraction();
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                syncRowsFromHostInteraction();
            }
        };
        private TableModel model;
        private ListSelectionModel selectionModel;
        private List<HostTableRow> lastPublishedRows = List.of();
        private boolean listenerInstalled;
        private boolean disposalListenerInstalled;
        private boolean everDisplayable;
        private boolean disposalCheckPending;
        private boolean initializing;
        private boolean rowSyncPending;
        private volatile boolean closing;
        private volatile boolean closed;

        private NativeTableSurface(final JTable table, final Object outer, final PhysicsEditorHostProfile profile) {
            this.table = table;
            this.header = table.getTableHeader();
            this.outer = outer;
            this.profile = profile;
            this.originalRenderer = header.getDefaultRenderer();
        }

        @Override
        public String tableId() {
            return HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID;
        }

        @Override
        public String scopeId() {
            try {
                final SourceScope scope = currentSourceScope();
                if (scope.modelId() != null) {
                    return scope.modelId();
                }
                return scope.anchor() == null ? "" : Integer.toHexString(System.identityHashCode(scope.anchor()));
            } catch (Exception failure) {
                return "";
            }
        }

        @Override
        public List<HostTableRow> rows() {
            if (closed) return List.of();
            try {
                final List<HostTableRow> result = new ArrayList<>();
                for (final Object source : currentSourceScope().sources()) {
                    result.add(new HostTableRow(identity(source), enabled(source)));
                }
                return List.copyOf(result);
            } catch (Exception failure) {
                return List.of();
            }
        }

        @Override
        public Registration setColumnHeaderCheckBox(
                final int columnIndex, final HeaderCheckState state, final Runnable onClick) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(onClick, "onClick");
            if (closed) return () -> {};
            final ColumnHeaderControl control = new ColumnHeaderControl(state, onClick);
            runOnEdt(() -> {
                if (closed) return;
                if (headerControls.isEmpty()) {
                    header.setDefaultRenderer(new SurfaceHeaderRenderer(headerControls, originalRenderer));
                    header.addMouseListener(this);
                }
                headerControls.put(columnIndex, control);
                repaintColumn(columnIndex);
            });
            return () -> runOnEdt(() -> {
                if (headerControls.remove(columnIndex, control)) {
                    if (headerControls.isEmpty()) {
                        header.removeMouseListener(this);
                        header.setDefaultRenderer(originalRenderer);
                    }
                    header.repaint();
                }
            });
        }

        @Override
        public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {
            Objects.requireNonNull(state, "state");
            if (closed) return;
            runOnEdt(() -> {
                final ColumnHeaderControl control = headerControls.get(columnIndex);
                if (control != null) {
                    control.state = state;
                    repaintColumn(columnIndex);
                }
            });
        }

        @Override
        public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
            Objects.requireNonNull(listener, "listener");
            final RowSubscription subscription;
            synchronized (lock) {
                if (closed || PhysicsEditorCoordinator.this.closed) return () -> {};
                subscription = bindRowSubscriptionLocked(listener);
                rowSubscriptions.add(subscription);
            }
            runOnEdt(this::ensureRowListening);
            return () -> {
                final Registration toClose;
                synchronized (lock) {
                    toClose = rowSubscriptions.remove(subscription) ? subscription.registration() : null;
                }
                if (toClose != null) {
                    toClose.close();
                }
            };
        }

        private RowSubscription bindRowSubscriptionLocked(final Consumer<List<HostTableRow>> listener) {
            final Registration registration = eventBroker.subscribeInternal(
                    internalOwner, TableRowChangeEvent.class, EventPriority.NORMAL, event -> {
                        if (event.surface() == NativeTableSurface.this) {
                            listener.accept(event.rows());
                        }
                    });
            return new RowSubscription(listener, registration);
        }

        private void migrateRowListenersLocked(final List<Registration> previousRegistrations) {
            final List<RowSubscription> existing = List.copyOf(rowSubscriptions);
            rowSubscriptions.clear();
            for (RowSubscription subscription : existing) {
                previousRegistrations.add(subscription.registration());
                rowSubscriptions.add(bindRowSubscriptionLocked(subscription.listener()));
            }
        }

        private void drainRowRegistrationsLocked(final List<Registration> target) {
            for (RowSubscription subscription : rowSubscriptions) {
                target.add(subscription.registration());
            }
            rowSubscriptions.clear();
        }

        @Override
        public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
            Objects.requireNonNull(desiredStates, "desiredStates");
            if (closed || desiredStates.isEmpty()) return;
            runOnEdt(() -> {
                if (closed) return;
                try {
                    final List<Object> sources = currentSourceScope().sources();
                    if (!hasEnableChanges(sources, desiredStates)) return;
                    if (initializing) {
                        applyInitialRowEnabledStates(sources, desiredStates);
                    } else {
                        applyTransactionalRowEnabledStates(sources, desiredStates);
                    }
                    notifyPhysicsStateChanged();
                    publishRowsIfChanged();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
                            DIAGNOSTIC_COMPONENT, "Physics table bulk update failed safely", failure);
                }
            });
        }

        private boolean hasEnableChanges(final List<Object> sources, final Map<String, Boolean> desiredStates)
                throws Exception {
            for (final Object source : sources) {
                final Boolean value = desiredStates.get(identity(source));
                if (value != null && value != enabled(source)) {
                    return true;
                }
            }
            return false;
        }

        // Mutates sources directly during OPENED before ViewerPhysics_GroupList initializes its undo and panel fields.
        private void applyInitialRowEnabledStates(final List<Object> sources, final Map<String, Boolean> desiredStates)
                throws Exception {
            final boolean[] previous = new boolean[sources.size()];
            for (int index = 0; index < sources.size(); index++) {
                previous[index] = enabled(sources.get(index));
            }
            try {
                for (int index = 0; index < sources.size(); index++) {
                    final Object source = sources.get(index);
                    final Boolean value = desiredStates.get(identity(source));
                    if (value != null && value != previous[index]) {
                        invoke(source, profile.enableSetter(), value);
                    }
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                for (int index = 0; index < sources.size(); index++) {
                    try {
                        final Object source = sources.get(index);
                        if (enabled(source) != previous[index]) {
                            invoke(source, profile.enableSetter(), previous[index]);
                        }
                    } catch (Throwable rollbackFailure) {
                        FatalErrors.rethrowIfFatal(rollbackFailure);
                        failure.addSuppressed(rollbackFailure);
                    }
                }
                throw failure;
            }
            syncTableModelColumn(table, sources, profile.enableGetter());
        }

        private void applyTransactionalRowEnabledStates(
                final List<Object> sources, final Map<String, Boolean> desiredStates) throws Exception {
            final int[] selectedRows = table.getSelectedRows();
            final Object checkpoint = invoke(outer, profile.checkpointMethod());
            try {
                for (final Object source : sources) {
                    final Boolean value = desiredStates.get(identity(source));
                    if (value != null && value != enabled(source)) {
                        invoke(source, profile.enableSetter(), value);
                    }
                }
                invoke(outer, profile.commitMethod());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (checkpoint != null) {
                    try {
                        invoke(outer, profile.rollbackMethod());
                    } catch (Throwable rollbackFailure) {
                        FatalErrors.rethrowIfFatal(rollbackFailure);
                        failure.addSuppressed(rollbackFailure);
                    }
                }
                throw failure;
            }
            table.clearSelection();
            for (final int row : selectedRows) {
                if (row >= 0 && row < table.getRowCount()) {
                    table.addRowSelectionInterval(row, row);
                }
            }
            syncTableModelColumn(table, sources, profile.enableGetter());
        }

        @Override
        public void mouseClicked(final MouseEvent event) {
            if (closed || !SwingUtilities.isLeftMouseButton(event)) return;
            final int column = header.columnAtPoint(event.getPoint());
            final ColumnHeaderControl control = headerControls.get(column);
            if (control != null && control.state != HeaderCheckState.DISABLED) {
                control.onClick.run();
            }
        }

        @Override
        public void tableChanged(final TableModelEvent event) {
            if (closed) return;
            notifyPhysicsStateChanged();
            publishRowsIfChanged();
        }

        @Override
        public void valueChanged(final ListSelectionEvent event) {
            if (closed) return;
            notifyPhysicsStateChanged();
        }

        @Override
        public void propertyChange(final PropertyChangeEvent event) {
            if (closed) return;
            if (TABLE_MODEL_PROPERTY.equals(event.getPropertyName())) {
                attachModel((TableModel) event.getNewValue());
                notifyPhysicsStateChanged();
                publishRowsIfChanged();
            } else if (SELECTION_MODEL_PROPERTY.equals(event.getPropertyName())) {
                attachSelectionModel((ListSelectionModel) event.getNewValue());
                notifyPhysicsStateChanged();
            }
        }

        private void syncRowsFromHostInteraction() {
            if (closed) return;
            publishRowsIfChanged();
            if (!rowSyncPending) {
                rowSyncPending = true;
                SwingUtilities.invokeLater(() -> {
                    rowSyncPending = false;
                    if (!closed) {
                        publishRowsIfChanged();
                    }
                });
            }
        }

        private void publishRowsIfChanged() {
            if (closed) return;
            final List<HostTableRow> current = rows();
            if (current.equals(lastPublishedRows)) return;
            lastPublishedRows = current;
            notifyPhysicsStateChanged();
            final RuntimeEventBroker broker;
            synchronized (lock) {
                if (closed || PhysicsEditorCoordinator.this.closed || rowSubscriptions.isEmpty()) return;
                broker = eventBroker;
            }
            if (broker != null) {
                broker.publishRuntimeSync(new TableRowChangeEvent(this, current));
            }
        }

        private void ensureRowListening() {
            if (closed || listenerInstalled) return;
            listenerInstalled = true;
            lastPublishedRows = rows();
            table.addPropertyChangeListener(TABLE_MODEL_PROPERTY, this);
            table.addPropertyChangeListener(SELECTION_MODEL_PROPERTY, this);
            table.addMouseListener(tableInputListener);
            table.addMouseMotionListener(tableInputListener);
            attachModel(table.getModel());
            attachSelectionModel(table.getSelectionModel());
        }

        private void installDisposalListener() {
            if (closed || disposalListenerInstalled) return;
            disposalListenerInstalled = true;
            everDisplayable = table.isDisplayable();
            table.addHierarchyListener(disposalListener);
        }

        private void handleHierarchyChanged(final HierarchyEvent event) {
            if (closed || closing) return;
            final long flags = event.getChangeFlags();
            if ((flags & (HierarchyEvent.DISPLAYABILITY_CHANGED | HierarchyEvent.PARENT_CHANGED)) == 0L) {
                return;
            }
            if (table.isDisplayable()) {
                everDisplayable = true;
                return;
            }
            final boolean lostDisplayability =
                    (flags & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0L && everDisplayable && !table.isDisplayable();
            final boolean detachedFromParent =
                    (flags & HierarchyEvent.PARENT_CHANGED) != 0L && table.getParent() == null;
            if (lostDisplayability || detachedFromParent) {
                scheduleDisposalCheckOnEdt();
            }
        }

        private void scheduleDisposalCheckOnEdt() {
            if (closed || closing || disposalCheckPending) return;
            disposalCheckPending = true;
            SwingUtilities.invokeLater(() -> {
                disposalCheckPending = false;
                if (closed || closing) return;
                if (table.isDisplayable()) {
                    everDisplayable = true;
                    return;
                }
                if (everDisplayable || table.getParent() == null) {
                    disposeTableSurface(this);
                }
            });
        }

        private void attachModel(final TableModel next) {
            if (model != null) model.removeTableModelListener(this);
            model = next;
            if (model != null) model.addTableModelListener(this);
        }

        private void attachSelectionModel(final ListSelectionModel next) {
            if (selectionModel != null) selectionModel.removeListSelectionListener(this);
            selectionModel = next;
            if (selectionModel != null) selectionModel.addListSelectionListener(this);
        }

        private void repaintColumn(final int columnIndex) {
            final ColumnHeaderControl control = headerControls.get(columnIndex);
            header.putClientProperty(
                    STATE_MARKER, control == null ? null : control.state.name().toLowerCase());
            header.repaint(header.getHeaderRect(columnIndex));
        }

        private SourceScope currentSourceScope() throws Exception {
            final Object sourceSet = invoke(outer, profile.sourceSetGetter());
            final Object rawSources = sourceSet == null ? null : invoke(sourceSet, profile.sourcesGetter());
            final List<Object> result = collectSources(rawSources);
            final Object scopeAnchor = rawSources != null ? rawSources : (sourceSet != null ? sourceSet : outer);
            return new SourceScope(resolveActiveModelId(), scopeAnchor, result);
        }

        private String identity(final Object source) throws Exception {
            return stableIdentity(source, profile.identityGetter());
        }

        private boolean enabled(final Object source) throws Exception {
            return readEnabledFlag(source, profile.enableGetter());
        }

        private void close() {
            if (closed) return;
            closed = true;
            closing = true;
            if (disposalListenerInstalled) {
                table.removeHierarchyListener(disposalListener);
                disposalListenerInstalled = false;
            }
            if (listenerInstalled) {
                table.removePropertyChangeListener(TABLE_MODEL_PROPERTY, this);
                table.removePropertyChangeListener(SELECTION_MODEL_PROPERTY, this);
                table.removeMouseListener(tableInputListener);
                table.removeMouseMotionListener(tableInputListener);
                if (model != null) model.removeTableModelListener(this);
                if (selectionModel != null) selectionModel.removeListSelectionListener(this);
                listenerInstalled = false;
            }
            if (!headerControls.isEmpty()) {
                headerControls.clear();
                header.removeMouseListener(this);
                header.setDefaultRenderer(originalRenderer);
                header.putClientProperty(STATE_MARKER, null);
            }
            final List<Registration> toClose = new ArrayList<>();
            synchronized (lock) {
                drainRowRegistrationsLocked(toClose);
            }
            for (Registration registration : toClose) {
                registration.close();
            }
            table.putClientProperty(SURFACE_MARKER, null);
            header.repaint();
        }
    }

    private static final class ColumnHeaderControl {
        private HeaderCheckState state;
        private final Runnable onClick;

        private ColumnHeaderControl(final HeaderCheckState state, final Runnable onClick) {
            this.state = state;
            this.onClick = onClick;
        }
    }

    private static final class SurfaceHeaderRenderer implements TableCellRenderer {
        private final Map<Integer, ColumnHeaderControl> controls;
        private final TableCellRenderer delegate;
        private final DefaultTableCellRenderer fallback = new DefaultTableCellRenderer();
        private final JCheckBox checkbox = new JCheckBox();

        private SurfaceHeaderRenderer(
                final Map<Integer, ColumnHeaderControl> controls, final TableCellRenderer delegate) {
            this.controls = controls;
            this.delegate = delegate;
            checkbox.setOpaque(false);
            checkbox.setBorderPainted(false);
            checkbox.setFocusPainted(false);
            checkbox.setHorizontalAlignment(SwingConstants.LEFT);
        }

        @Override
        public Component getTableCellRendererComponent(
                final JTable table,
                final Object value,
                final boolean selected,
                final boolean focused,
                final int row,
                final int column) {
            final TableCellRenderer renderer = delegate == null ? fallback : delegate;
            final Component component =
                    renderer.getTableCellRendererComponent(table, value, selected, focused, row, column);
            final ColumnHeaderControl control = controls.get(column);
            if (control == null) return component;
            final HeaderCheckState state = control.state;
            checkbox.setEnabled(state != HeaderCheckState.DISABLED && table.isEnabled());
            checkbox.setSelected(state == HeaderCheckState.SELECTED);
            final Icon baseIcon = javax.swing.UIManager.getIcon("CheckBox.icon");
            final Icon icon = new CheckBoxStateIcon(baseIcon, checkbox, state == HeaderCheckState.INDETERMINATE);
            if (component instanceof JLabel label) {
                label.setIcon(icon);
                label.setHorizontalTextPosition(SwingConstants.RIGHT);
                label.setIconTextGap(4);
            }
            if (component instanceof AbstractButton button) {
                button.setIcon(icon);
                button.setHorizontalTextPosition(SwingConstants.RIGHT);
                button.setIconTextGap(4);
            }
            return component;
        }
    }

    private boolean looksLikePhysicsTable(final JTable table) {
        final TableModel model = table.getModel();
        return model != null
                && model.getColumnCount() > PRIORITY_COLUMN
                && (model.getColumnClass(ENABLE_COLUMN) == Boolean.class
                        || model.getColumnClass(ENABLE_COLUMN) == boolean.class)
                && (model.getColumnClass(PRIORITY_COLUMN) == Integer.class
                        || model.getColumnClass(PRIORITY_COLUMN) == int.class)
                && table.getTableHeader() != null;
    }

    private final class Controller extends MouseAdapter implements TableModelListener, PropertyChangeListener {
        private final JTable table;
        private final JTableHeader header;
        private final Object outer;
        private final PhysicsEditorHostProfile profile;
        private final TableCellRenderer originalRenderer;
        private final MouseAdapter tableInputListener = new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                syncAfterTableInput();
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                syncAfterTableInput();
            }

            @Override
            public void mouseClicked(final MouseEvent event) {
                syncAfterTableInput();
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                syncAfterTableInput();
            }
        };
        private TableModel model;
        private boolean active = true;
        private boolean retainOnReopen;
        private boolean repaintPending;

        private Controller(final JTable table, final Object outer, final PhysicsEditorHostProfile profile) {
            this.table = table;
            this.header = table.getTableHeader();
            this.outer = outer;
            this.profile = profile;
            this.originalRenderer = header.getDefaultRenderer();
        }

        @SuppressWarnings("deprecation") // Applies legacy PhysicsEditorContribution for plugin compatibility
        private void install(final PhysicsEditorContribution contribution) throws Exception {
            retainOnReopen = contribution.retainEnabledGroupsOnReopen();
            if (contribution.headerSelectAll()) {
                header.setDefaultRenderer(new HeaderRenderer(this, originalRenderer));
                header.addMouseListener(this);
                table.addPropertyChangeListener(TABLE_MODEL_PROPERTY, this);
                table.addMouseListener(tableInputListener);
                table.addMouseMotionListener(tableInputListener);
                attach(table.getModel());
            }
            if (retainOnReopen) {
                restoreRetained();
                remember(sources());
            }
            repaint();
        }

        private void syncAfterTableInput() {
            if (!active) return;
            if (retainOnReopen) {
                try {
                    remember(sources());
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
                            DIAGNOSTIC_COMPONENT, "Physics editor retention failed safely", failure);
                }
            }
            repaint();
            notifyPhysicsStateChanged();
        }

        @Override
        public void mouseClicked(final MouseEvent event) {
            if (!active || !SwingUtilities.isLeftMouseButton(event)) return;
            if (header.columnAtPoint(event.getPoint()) != ENABLE_COLUMN) return;
            try {
                final Summary summary = summary();
                if (summary.rows() > 0) applyAll(!summary.allEnabled(), true);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                header.setEnabled(false);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "physics-editor", "Physics editor bulk update failed safely", failure);
            }
        }

        @Override
        public void tableChanged(final TableModelEvent event) {
            if (retainOnReopen) {
                try {
                    remember(sources());
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
                            "physics-editor", "Physics editor retention failed safely", failure);
                }
            }
            repaint();
            notifyPhysicsStateChanged();
        }

        @Override
        public void propertyChange(final PropertyChangeEvent event) {
            if ("model".equals(event.getPropertyName())) attach((TableModel) event.getNewValue());
        }

        private void attach(final TableModel next) {
            if (model != null) model.removeTableModelListener(this);
            model = next;
            if (model != null) model.addTableModelListener(this);
            repaint();
            notifyPhysicsStateChanged();
        }

        private void restoreRetained() throws Exception {
            final SourceScope scope = currentSourceScope();
            final Map<String, Boolean> snapshot = readRetained(scope);
            if (snapshot.isEmpty()) return;
            final List<Object> sources = scope.sources();
            boolean different = false;
            for (Object source : sources) {
                final Boolean desired = snapshot.get(identity(source));
                if (desired != null && desired != enabled(source)) {
                    different = true;
                    break;
                }
            }
            if (different) apply(snapshot, false);
        }

        private void applyAll(final boolean enabled, final boolean remember) throws Exception {
            final Map<String, Boolean> desired = new LinkedHashMap<>();
            for (Object source : sources()) desired.put(identity(source), enabled);
            apply(desired, remember);
        }

        private void apply(final Map<String, Boolean> desired, final boolean remember) throws Exception {
            final List<Object> sources = sources();
            boolean changed = false;
            for (Object source : sources) {
                final Boolean value = desired.get(identity(source));
                if (value != null && value != enabled(source)) {
                    changed = true;
                    break;
                }
            }
            if (!changed) {
                if (remember) remember(sources);
                return;
            }
            final int[] selectedRows = table.getSelectedRows();
            final Object checkpoint = invoke(outer, profile.checkpointMethod());
            try {
                for (Object source : sources) {
                    final Boolean value = desired.get(identity(source));
                    if (value != null && value != enabled(source)) invoke(source, profile.enableSetter(), value);
                }
                invoke(outer, profile.commitMethod());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (checkpoint != null) {
                    try {
                        invoke(outer, profile.rollbackMethod());
                    } catch (Throwable rollbackFailure) {
                        FatalErrors.rethrowIfFatal(rollbackFailure);
                        failure.addSuppressed(rollbackFailure);
                    }
                }
                throw failure;
            }
            restoreSelection(selectedRows);
            if (remember) remember(sources);
            refreshModel(sources);
            repaint();
            notifyPhysicsStateChanged();
        }

        private void remember(final List<Object> sources) throws Exception {
            final SourceScope scope = currentSourceScope();
            final Map<String, Boolean> next = new LinkedHashMap<>();
            for (Object source : sources) next.put(identity(source), enabled(source));
            writeRetained(scope, Map.copyOf(next));
        }

        private void refreshModel(final List<Object> sources) throws Exception {
            if (model == null || model.getRowCount() != sources.size()) return;
            for (int index = 0; index < sources.size(); index++) {
                final Boolean enabled = enabled(sources.get(index));
                if (!enabled.equals(model.getValueAt(index, ENABLE_COLUMN))) {
                    model.setValueAt(enabled, index, ENABLE_COLUMN);
                }
            }
        }

        private List<Object> sources() throws Exception {
            return currentSourceScope().sources();
        }

        private SourceScope currentSourceScope() throws Exception {
            final Object sourceSet = invoke(outer, profile.sourceSetGetter());
            final Object rawSources = sourceSet == null ? null : invoke(sourceSet, profile.sourcesGetter());
            final List<Object> result = collectSources(rawSources);
            final Object scopeAnchor = rawSources != null ? rawSources : (sourceSet != null ? sourceSet : outer);
            return new SourceScope(resolveActiveModelId(), scopeAnchor, result);
        }

        private String identity(final Object source) throws Exception {
            return stableIdentity(source, profile.identityGetter());
        }

        private boolean enabled(final Object source) throws Exception {
            return readEnabledFlag(source, profile.enableGetter());
        }

        private Summary summary() {
            if (model == null) return new Summary(0, 0);
            int enabled = 0;
            for (int row = 0; row < model.getRowCount(); row++)
                if (Boolean.TRUE.equals(model.getValueAt(row, ENABLE_COLUMN))) enabled++;
            return new Summary(model.getRowCount(), enabled);
        }

        private void restoreSelection(final int[] rows) {
            table.clearSelection();
            for (int row : rows) if (row >= 0 && row < table.getRowCount()) table.addRowSelectionInterval(row, row);
        }

        private void repaint() {
            if (repaintPending) return;
            repaintPending = true;
            SwingUtilities.invokeLater(() -> {
                repaintPending = false;
                final Summary summary = summary();
                header.putClientProperty(STATE_MARKER, summary.state());
                header.repaint(header.getHeaderRect(ENABLE_COLUMN));
            });
        }

        private void close() {
            if (!active) return;
            active = false;
            header.removeMouseListener(this);
            table.removePropertyChangeListener(TABLE_MODEL_PROPERTY, this);
            table.removeMouseListener(tableInputListener);
            table.removeMouseMotionListener(tableInputListener);
            if (model != null) model.removeTableModelListener(this);
            header.setDefaultRenderer(originalRenderer);
            header.putClientProperty(STATE_MARKER, null);
            table.putClientProperty(INSTALL_MARKER, null);
            header.repaint();
        }
    }

    private boolean shouldRetainGroupStatesLocked() {
        if (closed) {
            return false;
        }
        if (legacyRetainOnReopen) {
            return true;
        }
        for (final TableSubscription subscription : tableSubscriptions) {
            if (HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID.equals(subscription.tableId())) {
                return true;
            }
        }
        return false;
    }

    private void clearRetainedStatesLocked() {
        retainedByModel.clear();
        retainedBySourceList.clear();
        expungeStaleSourceKeysLocked();
    }

    /**
     * Captures confirmed group enable flags while Physics Settings disposes, before Cubism resets
     * every {@code CPhysicsSettingsSource} back to enabled.
     */
    private void captureRetainedGroupFlagsForSimulator(final NativePhysicsParameterPanelSurface surface) {
        if (!surface.wasDisplayed()) {
            return;
        }
        synchronized (lock) {
            if (!shouldRetainGroupStatesLocked()) {
                return;
            }
        }
        try {
            final Object sourceSet = surface.resolvePhysicsSettingsSet();
            if (sourceSet == null) {
                return;
            }
            final Object rawSources = invoke(sourceSet, SOURCES_GETTER);
            final List<Object> sources = collectSources(rawSources);
            if (sources.isEmpty()) {
                return;
            }
            final Map<String, Boolean> snapshot = new LinkedHashMap<>();
            for (final Object source : sources) {
                snapshot.put(stableIdentity(source, IDENTITY_GETTER), readEnabledFlag(source, ENABLE_GETTER));
            }
            final Object anchor = rawSources != null ? rawSources : sourceSet;
            writeRetained(new SourceScope(resolveActiveModelId(), anchor, sources), Map.copyOf(snapshot));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    DIAGNOSTIC_COMPONENT, "Skipped simulator group enable capture: " + failure.getMessage());
        }
    }

    /**
     * Restores retained group enable flags onto {@code CPhysicsSettingsSource} before Physics
     * Settings constructs its group controls and simulation loop.
     */
    private void restoreRetainedGroupFlagsForSimulator(final NativePhysicsParameterPanelSurface surface) {
        final String modelId = resolveActiveModelId();
        final Map<String, Boolean> modelSnapshot;
        final boolean hasAnchorRetained;
        synchronized (lock) {
            if (!shouldRetainGroupStatesLocked()) {
                return;
            }
            expungeStaleSourceKeysLocked();
            if (modelId != null) {
                modelSnapshot = retainedByModel.get(modelId);
                hasAnchorRetained = false;
            } else {
                modelSnapshot = null;
                hasAnchorRetained = !retainedBySourceList.isEmpty();
            }
        }
        if (modelId != null && (modelSnapshot == null || modelSnapshot.isEmpty())) {
            return;
        }
        if (modelId == null && !hasAnchorRetained) {
            return;
        }
        try {
            final Object sourceSet = surface.resolvePhysicsSettingsSet();
            if (sourceSet == null) {
                return;
            }
            final Object rawSources = invoke(sourceSet, SOURCES_GETTER);
            final List<Object> sources = collectSources(rawSources);
            if (sources.isEmpty()) {
                return;
            }
            final Object anchor = rawSources != null ? rawSources : sourceSet;
            final Map<String, Boolean> snapshot =
                    modelId != null ? modelSnapshot : readRetained(new SourceScope(null, anchor, sources));
            if (snapshot == null || snapshot.isEmpty()) {
                return;
            }
            for (final Object source : sources) {
                final Boolean desired = snapshot.get(stableIdentity(source, IDENTITY_GETTER));
                if (desired != null && desired != readEnabledFlag(source, ENABLE_GETTER)) {
                    invoke(source, ENABLE_SETTER, desired);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    DIAGNOSTIC_COMPONENT, "Skipped simulator group enable restore: " + failure.getMessage());
        }
    }

    private static List<Object> collectSources(final Object rawSources) {
        final List<Object> result = new ArrayList<>();
        if (rawSources instanceof Iterable<?> iterable) {
            iterable.forEach(result::add);
        }
        return result;
    }

    private static String stableIdentity(final Object source, final String identityGetter) throws Exception {
        final Object value = invoke(source, identityGetter);
        if (value == null) {
            return Integer.toHexString(System.identityHashCode(source));
        }
        if (value instanceof String text) {
            return text;
        }
        // Prefer Guid.getUuidString() because Guid.toString() embeds a copy-mutable debug counter.
        final Object uuid = HostHandleBinder.tryInvokeZeroArg(value, GUID_UUID_GETTER);
        if (uuid instanceof String text && !text.isBlank()) {
            return text;
        }
        return value.toString();
    }

    private static boolean readEnabledFlag(final Object source, final String enableGetter) throws Exception {
        return Boolean.TRUE.equals(invoke(source, enableGetter));
    }

    private static void syncTableModelColumn(final JTable table, final List<Object> sources, final String enableGetter)
            throws Exception {
        final TableModel activeModel = table.getModel();
        if (activeModel == null || activeModel.getRowCount() != sources.size()) {
            return;
        }
        boolean updated = false;
        for (int index = 0; index < sources.size(); index++) {
            final Boolean value = readEnabledFlag(sources.get(index), enableGetter);
            if (!value.equals(activeModel.getValueAt(index, ENABLE_COLUMN))) {
                activeModel.setValueAt(value, index, ENABLE_COLUMN);
                updated = true;
            }
        }
        if (updated) {
            table.repaint();
        }
    }

    private String resolveActiveModelId() {
        try {
            final Optional<String> resolved = activeModelIdentity.get();
            if (resolved != null && resolved.isPresent()) {
                final String value = resolved.get().strip();
                if (!value.isEmpty()) return value;
            }
        } catch (RuntimeException ignored) {
            // Fall back to the native source collection identity when no active model ID is available.
        }
        return null;
    }

    private Map<String, Boolean> readRetained(final SourceScope scope) {
        synchronized (lock) {
            expungeStaleSourceKeysLocked();
            if (scope.modelId() != null) {
                final Map<String, Boolean> byModel = retainedByModel.get(scope.modelId());
                return byModel == null ? Map.of() : byModel;
            }
            if (scope.anchor() == null) return Map.of();
            final Map<String, Boolean> byAnchor = retainedBySourceList.get(IdentityWeakKey.lookup(scope.anchor()));
            return byAnchor == null ? Map.of() : byAnchor;
        }
    }

    private void writeRetained(final SourceScope scope, final Map<String, Boolean> snapshot) {
        synchronized (lock) {
            expungeStaleSourceKeysLocked();
            if (scope.modelId() != null) {
                retainedByModel.put(scope.modelId(), snapshot);
            } else if (scope.anchor() != null) {
                retainedBySourceList.put(new IdentityWeakKey(scope.anchor(), sourceListQueue), snapshot);
            }
        }
    }

    private void expungeStaleSourceKeysLocked() {
        Object ref;
        while ((ref = sourceListQueue.poll()) != null) {
            retainedBySourceList.remove(ref);
        }
    }

    private record SourceScope(String modelId, Object anchor, List<Object> sources) {}

    private static final class IdentityWeakKey extends WeakReference<Object> {
        private final int identityHash;

        private IdentityWeakKey(final Object referent, final ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        private static IdentityWeakKey lookup(final Object referent) {
            return new IdentityWeakKey(referent, null);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        // IdentityWeakKey intentionally compares referent object identity.
        @SuppressWarnings("ReferenceEquality")
        public boolean equals(final Object other) {
            if (this == other) return true;
            if (!(other instanceof IdentityWeakKey that)) return false;
            final Object left = this.get();
            final Object right = that.get();
            return left != null && left == right;
        }
    }

    private static final class HeaderRenderer implements TableCellRenderer {
        private final Controller controller;
        private final TableCellRenderer delegate;
        private final DefaultTableCellRenderer fallback = new DefaultTableCellRenderer();
        private final JCheckBox checkbox = new JCheckBox();

        private HeaderRenderer(final Controller controller, final TableCellRenderer delegate) {
            this.controller = controller;
            this.delegate = delegate;
            checkbox.setOpaque(false);
            checkbox.setBorderPainted(false);
            checkbox.setFocusPainted(false);
            checkbox.setHorizontalAlignment(SwingConstants.LEFT);
        }

        @Override
        public Component getTableCellRendererComponent(
                final JTable table,
                final Object value,
                final boolean selected,
                final boolean focused,
                final int row,
                final int column) {
            final TableCellRenderer renderer = delegate == null ? fallback : delegate;
            final Component component =
                    renderer.getTableCellRendererComponent(table, value, selected, focused, row, column);
            if (column != ENABLE_COLUMN) return component;
            final Summary summary = controller.summary();
            checkbox.setEnabled(summary.rows() > 0 && table.isEnabled());
            checkbox.setSelected(summary.allEnabled());
            final Icon baseIcon = javax.swing.UIManager.getIcon("CheckBox.icon");
            final Icon icon = new CheckBoxStateIcon(baseIcon, checkbox, summary.indeterminate());
            if (component instanceof JLabel label) {
                label.setIcon(icon);
                label.setHorizontalTextPosition(SwingConstants.RIGHT);
                label.setIconTextGap(4);
            }
            if (component instanceof AbstractButton button) {
                button.setIcon(icon);
                button.setHorizontalTextPosition(SwingConstants.RIGHT);
                button.setIconTextGap(4);
            }
            return component;
        }
    }

    private record Summary(int rows, int enabled) {
        boolean allEnabled() {
            return rows > 0 && enabled == rows;
        }

        boolean indeterminate() {
            return enabled > 0 && enabled < rows;
        }

        String state() {
            return indeterminate() ? "indeterminate" : allEnabled() ? "selected" : "unselected";
        }
    }

    private record CheckBoxStateIcon(Icon delegate, JCheckBox source, boolean indeterminate) implements Icon {
        @Override
        public void paintIcon(final Component component, final Graphics graphics, final int x, final int y) {
            if (delegate != null) delegate.paintIcon(source, graphics, x, y);
            if (indeterminate) {
                graphics.fillRect(x + 4, y + getIconHeight() / 2 - 1, Math.max(3, getIconWidth() - 8), 3);
            }
        }

        @Override
        public int getIconWidth() {
            return delegate == null ? 13 : delegate.getIconWidth();
        }

        @Override
        public int getIconHeight() {
            return delegate == null ? 13 : delegate.getIconHeight();
        }
    }

    private static Object invoke(final Object target, final String name, final Object... arguments) throws Exception {
        final Method method = method(target.getClass(), name, arguments.length);
        HostHandleBinder.open(method);
        return HostHandleBinder.invokeMethod(method, target, arguments);
    }

    private static Method method(final Class<?> type, final String name, final int parameterCount)
            throws NoSuchMethodException {
        // Cached hierarchy walk; the cache applies the non-public access policy once at resolution.
        return MethodHandleCache.declaredByArity(type, name, parameterCount);
    }

    /** Fail-closed field read: an absent or unopenable field stays a reflective failure. */
    private static Object field(final Object target, final String name) throws Exception {
        final Field field = HostHandleBinder.findField(target == null ? null : target.getClass(), name);
        if (field == null) throw new NoSuchFieldException(name);
        return field.get(target);
    }

    private static void runOnEdt(final Runnable action) {
        EdtDispatch.post("physics coordinator EDT update", action);
    }
}

package dev.turboism.ui.filter;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.SharedViewStateAdapter;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;
import dev.turboism.ui.toolbar.PaletteToolbarHostOperations;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.beans.PropertyChangeListener;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.JComponent;
import javax.swing.UIManager;

/**
 * Session-level host attachment for palette tab filter boxes.
 *
 * <p>Ported from the legacy {@code CubismPaletteToolbarFramework} and the
 * validated legacy palette enhancers. Attachment is demand-driven: a host
 * structure event (container add/remove, hierarchy change inside an owned
 * palette, window open/close) or a look-and-feel change queues one coalesced
 * reconcile, which resolves the four palette controllers (PARAMETER, DEFORMER,
 * SCENE, LOG), attaches a keyword filter box to each palette's toolbar, and
 * applies per-palette filtering. No timer polls the host.
 *
 * <p>5.3.02 host facts (window-tree evidence): palette content components use
 * generic obfuscated class names ({@code com.live2d.ui.swingImpl.*}); deformer
 * and parts are tree-tables ({@code CDeformerTreeTable.e},
 * {@code CPartsTreeTable.g}); parameter rows are native row widgets rendered as
 * Swing components under a viewport; the LOG palette is a non-editable
 * {@code JTextPane} inside a custom scroll shell ({@code swingImpl.y} +
 * {@code JViewport}, not {@code JScrollPane}); the
 * scene palette is located through the validated
 * {@code SceneTableHostOperations} remembered property.</p>
 *
 * <p>Every binding is re-validated each reconcile: stale or detached
 * components are reset and re-resolved, and attach sub-methods return success
 * only when the complete anchor, filter box and filter seam are installed.
 * Real-host readiness is not claimed here; reflective host paths remain
 * pending exact-version validation.</p>
 */
public class PaletteFilterHostOperations
        implements PaletteFilterVisibilitySink, PaletteToolbarHostOperations, AutoCloseable {

    /**
     * Host structure events that can introduce, rebuild, re-show or discard a palette.
     *
     * <p>Attachment is demand-driven: only these can change whether a palette root, its toolbar
     * or its rows exist, so nothing polls for them.
     */
    private static final long STRUCTURE_EVENT_MASK =
            AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.HIERARCHY_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK;

    private static final String LOOK_AND_FEEL_PROPERTY = "lookAndFeel";
    private static final String DISCOVERY_EVENT_OWNER_ID = "turboism.runtime.palette-filter-discovery";
    private static final int ALL_KINDS_MASK = PaletteFilterStructureClassifier.ALL_KINDS_MASK;
    private static final int DISCOVERY_SHIFT = PaletteFilterStructureClassifier.DISCOVERY_SHIFT;
    private static final int LOCAL_DISCOVERY_SHIFT = PaletteFilterStructureClassifier.LOCAL_DISCOVERY_SHIFT;

    /** Palette kind names understood by this host. */
    public enum PaletteKind {
        /** Parameter. */
        PARAMETER("palette.parameter"),
        /** Deformer. */
        DEFORMER("palette.deformer"),
        /** Scene. */
        SCENE("palette.scene"),
        /** Log. */
        LOG("palette.log");

        final String classHint;

        PaletteKind(final String classHint) {
            this.classHint = classHint;
        }
    }

    final Map<PaletteKind, PaletteFilterState> states = new ConcurrentHashMap<>();
    private final Map<String, List<PaletteFilterRegistry.PaletteFilterContribution>> contributionsByPlugin =
            new ConcurrentHashMap<>();
    final Map<PaletteKind, List<PaletteToolbarHostOperations.ButtonContribution>> toolbarContributions =
            new ConcurrentHashMap<>();
    final EditorUiPluginResourceRegistry resources;
    volatile java.util.function.BiFunction<dev.turboism.sdk.ui.resource.UiIconRef, Boolean, Optional<javax.swing.Icon>>
            nativeIconResolver = (reference, disabled) -> Optional.empty();

    /**
     * Binds cached native icons for the current verified host connection.
     *
     * @param resolver the resolver
     */
    public void bindNativeIconResolver(
            final java.util.function.BiFunction<
                            dev.turboism.sdk.ui.resource.UiIconRef, Boolean, Optional<javax.swing.Icon>>
                    resolver) {
        nativeIconResolver = Objects.requireNonNull(resolver, "resolver");
        bumpAllContributionVersions();
    }

    /** Releases the previous connection's native icon owner. */
    public void clearNativeIconResolver() {
        nativeIconResolver = (reference, disabled) -> Optional.empty();
        bumpAllContributionVersions();
    }

    final PaletteControllerResolver controllerResolver;
    final Map<PaletteKind, String> lastAttachStatus = new ConcurrentHashMap<>();
    volatile SceneFilterSink sceneFilterSink;
    volatile dev.turboism.sdk.runtime.CubismLogService cubismLogService;
    volatile dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator parameterRows;
    volatile VerifiedMemberResolver parameterRowsResolver;
    volatile VerifiedMemberResolver controlAppearanceResolver;
    private volatile boolean connected;
    /** Set by {@link #close()} so work queued before the shutdown cannot re-attach a palette. */
    private volatile boolean closed;
    /** Host structure demand source; installed once per session by {@link #connect}. */
    private final AWTEventListener structureWatch = this::onStructureEvent;

    private final PropertyChangeListener appearanceWatch = event -> {
        if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) {
            markAllDirtyWithDiscovery();
            requestReconcile();
        }
    };

    private volatile boolean structureWatching;
    private final AtomicBoolean reconcileQueued = new AtomicBoolean();
    private final AtomicInteger dirtyMask = new AtomicInteger();
    private final AtomicInteger discoveryMask = new AtomicInteger();
    private final AtomicInteger localDiscoveryMask = new AtomicInteger();
    final Object[] localDiscoveryCandidates = new Object[PaletteKind.values().length];
    private final AtomicLong[] contributionVersions = new AtomicLong[PaletteKind.values().length];
    final long[] attachCounts = new long[PaletteKind.values().length];
    private long reconcileRuns;
    private long windowFallbackScans;
    /** Set while this class mutates the host tree, so its own events are not a demand. */
    private boolean applying;
    /** Set while a view-specific filter presentation state is being applied. */
    private boolean applyingViewState;

    long lastParameterReplayMillis;

    /** Test seam: resolves the palette root object for a palette kind. */
    interface PaletteControllerResolver {
        Object resolve(PaletteKind kind);
    }

    /** Single-owner sink for scene filtering; implemented by the scene table host. */
    public interface SceneFilterSink {
        /**
         * Applies the scene-row keyword filter.
         *
         * @param keyword the filter text; empty clears the filter
         */
        void setSceneFilter(String keyword);
    }

    /** Creates a new {@code PaletteFilterHostOperations} instance. */
    public PaletteFilterHostOperations() {
        this(null, null);
    }

    /**
     * Creates a new {@code PaletteFilterHostOperations} instance.
     *
     * @param resources the resources
     */
    public PaletteFilterHostOperations(final EditorUiPluginResourceRegistry resources) {
        this(resources, null);
    }

    PaletteFilterHostOperations(final PaletteControllerResolver controllerResolver) {
        this(null, controllerResolver);
    }

    PaletteFilterHostOperations(
            final EditorUiPluginResourceRegistry resources, final PaletteControllerResolver controllerResolver) {
        this.resources = resources;
        this.controllerResolver = controllerResolver;
        for (PaletteKind kind : PaletteKind.values()) {
            states.put(kind, new PaletteFilterState(kind));
            toolbarContributions.put(kind, List.of());
            contributionVersions[kind.ordinal()] = new AtomicLong();
        }
    }

    boolean isApplyingViewState() {
        return applyingViewState;
    }

    void setApplyingViewState(final boolean value) {
        applyingViewState = value;
    }

    void incrementWindowFallbackScans() {
        windowFallbackScans++;
    }

    /**
     * Creates per-view filter presentation-state isolation for a shared palette portal.
     *
     * @param kind semantic palette kind
     * @param target shared live Swing component
     * @return view-state adapter, or {@code null} when unavailable
     */
    public SharedViewStateAdapter createViewStateAdapter(final PaletteTabInfo.Kind kind, final JComponent target) {
        return createViewStateAdapter(kind, target, true);
    }

    /**
     * Creates a view-state adapter for a shared palette portal.
     *
     * <p>When {@code independentFilter} is {@code true}, isolates in-place filter state for
     * Parameter, Deformer, Scene, and Log palettes and reuses Parts' native search bar without
     * relocating or duplicating filter boxes. When {@code false}, returns only lightweight
     * selection-highlight hooks where needed.</p>
     *
     * @param kind semantic palette kind
     * @param target shared live Swing component
     * @param independentFilter whether each view isolates filter state
     * @return view-state adapter, or {@code null} when no isolation is needed
     */
    public SharedViewStateAdapter createViewStateAdapter(
            final PaletteTabInfo.Kind kind, final JComponent target, final boolean independentFilter) {
        return PaletteFilterViewStateSupport.createViewStateAdapter(this, kind, target, independentFilter);
    }

    /**
     * Binds the scene table host as the single owner of scene row filtering.
     *
     * @param sink the sink
     */
    public void bindSceneFilterSink(final SceneFilterSink sink) {
        this.sceneFilterSink = Objects.requireNonNull(sink, "sink");
        bumpContributionVersion(PaletteKind.SCENE);
    }

    /**
     * Binds the framework Cubism log service so log filtering drives pre-render filtering.
     *
     * @param service the service
     */
    public void bindCubismLogService(final dev.turboism.sdk.runtime.CubismLogService service) {
        this.cubismLogService = Objects.requireNonNull(service, "service");
        bumpContributionVersion(PaletteKind.LOG);
    }

    /**
     * Binds the exact native parameter-row catalog populated by the verified row hook.
     *
     * @param source the source
     */
    public void bindParameterRows(final dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator source) {
        this.parameterRows = Objects.requireNonNull(source, "source");
        bumpContributionVersion(PaletteKind.PARAMETER);
    }

    /**
     * Binds the exact Editor-model resolver used to enumerate rows created before hook installation.
     *
     * @param resolver the resolver
     */
    public void bindParameterRowsResolver(final VerifiedMemberResolver resolver) {
        this.parameterRowsResolver = Objects.requireNonNull(resolver, "resolver");
        bumpContributionVersion(PaletteKind.PARAMETER);
        bumpContributionVersion(PaletteKind.DEFORMER);
    }

    /** Clears the session-owned parameter-row resolver during host replacement or shutdown. */
    public void clearParameterRowsResolver() {
        this.parameterRowsResolver = null;
        bumpContributionVersion(PaletteKind.PARAMETER);
        bumpContributionVersion(PaletteKind.DEFORMER);
    }

    /**
     * Binds the verified control-appearance resolver that pins the deformer node-source accessor.
     *
     * <p>The resolver answers the version-specific member name from its record, so this UI layer
     * never restates which release exposes which accessor.</p>
     *
     * @param resolver the resolver
     */
    public void bindControlAppearanceResolver(final VerifiedMemberResolver resolver) {
        this.controlAppearanceResolver = Objects.requireNonNull(resolver, "resolver");
        bumpContributionVersion(PaletteKind.DEFORMER);
    }

    /** Clears the session-owned control-appearance resolver during host replacement or shutdown. */
    public void clearControlAppearanceResolver() {
        this.controlAppearanceResolver = null;
        bumpContributionVersion(PaletteKind.DEFORMER);
    }

    /**
     * Arms the host structure watch and reconciles once.
     *
     * <p>Nothing polls for the palette afterwards: a palette that does not exist yet is
     * discovered by the container/hierarchy/window events {@link #watchStructure} observes, and
     * a look-and-feel change re-arms the same path.
     *
     * @param hostClassLoader the host class loader
     */
    public void connect(final ClassLoader hostClassLoader) {
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        closed = false;
        connected = true;
        watchStructure();
        markAllDirtyWithDiscovery();
        requestReconcile();
    }

    /** Installs the host structure demand sources once per session. */
    private void watchStructure() {
        if (structureWatching) return;
        structureWatching = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(structureWatch, STRUCTURE_EVENT_MASK);
        UIManager.addPropertyChangeListener(appearanceWatch);
    }

    private void unwatchStructure() {
        if (!structureWatching) return;
        structureWatching = false;
        Toolkit.getDefaultToolkit().removeAWTEventListener(structureWatch);
        UIManager.removePropertyChangeListener(appearanceWatch);
    }

    /**
     * Subscribes to document-lifecycle transitions so opening or switching documents triggers one
     * bounded window-level discovery pass for any still-unbound requested palette kinds.
     *
     * @param broker runtime event broker to subscribe against
     * @return registration that unsubscribes when closed
     */
    public Registration attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey owner = broker.pluginOwner(DISCOVERY_EVENT_OWNER_ID);
        return broker.subscribeInternal(
                owner, ProjectDocumentLifecycleEvent.After.class, EventPriority.NORMAL, this::onDocumentLifecycleAfter);
    }

    private void onDocumentLifecycleAfter(final ProjectDocumentLifecycleEvent.After event) {
        if (event == null || !event.succeeded() || !connected || closed) {
            return;
        }
        final ProjectDocumentLifecycleEvent.Operation op = event.operation();
        if (op != ProjectDocumentLifecycleEvent.Operation.OPEN
                && op != ProjectDocumentLifecycleEvent.Operation.CREATE
                && op != ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE) {
            return;
        }
        onEdt(() -> {
            if (!connected || closed) {
                return;
            }
            final int unbound = unboundRequestedKindsMask();
            if (unbound != 0) {
                recordDemand(unbound, unbound, 0);
                requestReconcile();
            }
        });
    }

    /**
     * Host structure event: a demand unless this class caused it.
     *
     * <p>Transient UI container mutations (tooltips, popup menus, combo boxes, cell renderers,
     * table cell editors, and components outside visible Cubism windows) are rejected in a
     * zero-allocation fast path. Mutations inside an already-bound palette are ignored unless they
     * affect the palette root, toolbar, table, or log text pane. Unrelated additions outside bound
     * palettes only inspect the newly added child subtree without triggering full-window scans.</p>
     */
    void onStructureEvent(final AWTEvent event) {
        if (event == null || applying || !connected) return;
        final int demand = PaletteFilterStructureClassifier.classifyStructureEvent(this, event, true);
        if (demand == 0) return;
        recordDemand(
                demand & ALL_KINDS_MASK,
                (demand >>> DISCOVERY_SHIFT) & ALL_KINDS_MASK,
                (demand >>> LOCAL_DISCOVERY_SHIFT) & ALL_KINDS_MASK);
        requestReconcile();
    }

    boolean isStructuralDemand(final AWTEvent event) {
        return PaletteFilterStructureClassifier.classifyStructureEvent(this, event, false) != 0;
    }

    private void recordDemand(final int dirty, final int discovery) {
        recordDemand(dirty, discovery, 0);
    }

    private void recordDemand(final int dirty, final int windowDiscovery, final int localDiscovery) {
        if (dirty != 0) {
            dirtyMask.getAndUpdate(current -> current | dirty);
        }
        if (windowDiscovery != 0) {
            discoveryMask.getAndUpdate(current -> current | windowDiscovery);
        }
        if (localDiscovery != 0) {
            localDiscoveryMask.getAndUpdate(current -> current | localDiscovery);
        }
    }

    private void markAllDirtyWithDiscovery() {
        recordDemand(ALL_KINDS_MASK, ALL_KINDS_MASK);
    }

    private void bumpContributionVersion(final PaletteKind kind) {
        contributionVersions[kind.ordinal()].incrementAndGet();
    }

    private void bumpAllContributionVersions() {
        for (AtomicLong version : contributionVersions) {
            version.incrementAndGet();
        }
    }

    private long contributionVersion(final PaletteKind kind) {
        return contributionVersions[kind.ordinal()].get();
    }

    int boundKindsMask() {
        int mask = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final PaletteFilterState state = states.get(kind);
            if (state.controller != null || state.root != null) {
                mask |= PaletteFilterStructureClassifier.kindBit(kind);
            }
        }
        return mask;
    }

    int unboundRequestedKindsMask() {
        int mask = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final PaletteFilterState state = states.get(kind);
            if (state.controller != null && state.attached) {
                continue;
            }
            if (hasAnyContribution(kind)) {
                mask |= PaletteFilterStructureClassifier.kindBit(kind);
            }
        }
        return mask;
    }

    private boolean hasAnyContribution(final PaletteKind kind) {
        final List<PaletteToolbarHostOperations.ButtonContribution> buttons = toolbarContributions.get(kind);
        if (buttons != null && !buttons.isEmpty()) {
            return true;
        }
        return highestOrderContribution(kind) != null;
    }

    private static int kindsMaskForFilterContributions(
            final List<PaletteFilterRegistry.PaletteFilterContribution> contributions) {
        if (contributions == null || contributions.isEmpty()) {
            return 0;
        }
        int mask = 0;
        for (PaletteFilterRegistry.PaletteFilterContribution contribution : contributions) {
            mask |= PaletteFilterStructureClassifier.kindBit(paletteKind(contribution.paletteId()));
        }
        return mask;
    }

    /** Coalesces host structure/appearance demands into one reconcile on the EDT. */
    private void requestReconcile() {
        if (closed || !reconcileQueued.compareAndSet(false, true)) return;
        EdtDispatch.postDeferred("palette-filter-host-operations", () -> {
            reconcileQueued.set(false);
            if (closed) return;
            reconcileGuarded();
        });
    }

    /** Runs one reconcile without letting its own tree mutations become a new demand. */
    private void reconcileGuarded() {
        applying = true;
        try {
            reconcilePalettes();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            for (PaletteKind kind : PaletteKind.values()) {
                lastAttachStatus.put(
                        kind, "reconcile-failed:" + failure.getClass().getSimpleName() + ":" + failure.getMessage());
            }
        } finally {
            applying = false;
        }
    }

    @Override
    public void onPaletteFilterVisibilityChanged(
            final String pluginId, final List<PaletteFilterRegistry.PaletteFilterContribution> contributions) {
        Objects.requireNonNull(pluginId, "pluginId");
        final List<PaletteFilterRegistry.PaletteFilterContribution> previous;
        final List<PaletteFilterRegistry.PaletteFilterContribution> next =
                contributions.isEmpty() ? List.of() : List.copyOf(contributions);
        if (next.isEmpty()) {
            previous = contributionsByPlugin.remove(pluginId);
        } else {
            previous = contributionsByPlugin.put(pluginId, next);
        }
        final int affected = kindsMaskForFilterContributions(previous) | kindsMaskForFilterContributions(next);
        if (affected == 0) {
            return;
        }
        for (PaletteKind kind : PaletteKind.values()) {
            if ((affected & PaletteFilterStructureClassifier.kindBit(kind)) != 0) {
                bumpContributionVersion(kind);
            }
        }
        recordDemand(affected, affected);
        requestReconcile();
    }

    /**
     * Replaces the authority-owned filter snapshot for the shared Palette surface.
     *
     * @param contributions the contributions
     */
    public void setFilterContributions(final List<PaletteFilterRegistry.PaletteFilterContribution> contributions) {
        final List<PaletteFilterRegistry.PaletteFilterContribution> requested =
                List.copyOf(Objects.requireNonNull(contributions, "contributions"));
        for (PaletteFilterRegistry.PaletteFilterContribution contribution : requested) {
            paletteKind(contribution.paletteId());
        }
        final List<PaletteFilterRegistry.PaletteFilterContribution> previous;
        if (requested.isEmpty()) {
            previous = contributionsByPlugin.remove("__authority__");
        } else {
            previous = contributionsByPlugin.put("__authority__", requested);
        }
        final int affected = kindsMaskForFilterContributions(previous) | kindsMaskForFilterContributions(requested);
        if (affected == 0) {
            return;
        }
        for (PaletteKind kind : PaletteKind.values()) {
            if ((affected & PaletteFilterStructureClassifier.kindBit(kind)) != 0) {
                bumpContributionVersion(kind);
            }
        }
        recordDemand(affected, affected);
        requestReconcile();
    }

    @Override
    public void setContributions(final List<PaletteToolbarHostOperations.ButtonContribution> contributions) {
        final Map<PaletteKind, List<PaletteToolbarHostOperations.ButtonContribution>> next =
                new EnumMap<>(PaletteKind.class);
        for (PaletteKind kind : PaletteKind.values()) {
            next.put(kind, new ArrayList<>());
        }
        final Set<String> nativeIds = new HashSet<>();
        for (PaletteToolbarHostOperations.ButtonContribution contribution :
                List.copyOf(Objects.requireNonNull(contributions, "contributions"))) {
            final PaletteKind kind = paletteKind(contribution.descriptor().paletteId());
            PaletteToolbarSupport.toolbarAlignment(contribution.descriptor().anchor());
            if (!nativeIds.add(contribution.descriptor().nativeId())) {
                throw new IllegalArgumentException("duplicate palette toolbar contribution: "
                        + contribution.descriptor().nativeId());
            }
            next.get(kind).add(contribution);
        }
        int affected = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final List<PaletteToolbarHostOperations.ButtonContribution> updated = List.copyOf(next.get(kind));
            final List<PaletteToolbarHostOperations.ButtonContribution> previous =
                    toolbarContributions.put(kind, updated);
            if (!Objects.equals(previous, updated)) {
                bumpContributionVersion(kind);
                affected |= PaletteFilterStructureClassifier.kindBit(kind);
            } else if (!updated.isEmpty() && !states.get(kind).attached) {
                affected |= PaletteFilterStructureClassifier.kindBit(kind);
            }
        }
        if (affected == 0) {
            return;
        }
        recordDemand(affected, affected);
        requestReconcile();
    }

    @Override
    public void reconcileNow() {
        markAllDirtyWithDiscovery();
        requestReconcile();
    }

    @Override
    public void clearContributions() {
        int affected = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final List<PaletteToolbarHostOperations.ButtonContribution> previous =
                    toolbarContributions.put(kind, List.of());
            if (previous != null && !previous.isEmpty()) {
                bumpContributionVersion(kind);
                affected |= PaletteFilterStructureClassifier.kindBit(kind);
            }
        }
        if (affected == 0) {
            return;
        }
        recordDemand(affected, affected);
        requestReconcile();
    }

    @Override
    public boolean hasLiveButtons() {
        for (PaletteFilterState state : states.values()) {
            if (!state.toolbarButtons.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static PaletteKind paletteKind(final String paletteId) {
        try {
            return PaletteKind.valueOf(
                    Objects.requireNonNull(paletteId, "paletteId").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("unsupported palette id: " + paletteId, failure);
        }
    }

    private boolean reconcilePalettes() {
        final int dirty = dirtyMask.getAndSet(0);
        final int windowDiscovery = discoveryMask.getAndSet(0);
        final int localDiscovery = localDiscoveryMask.getAndSet(0);
        if (dirty == 0 && windowDiscovery == 0 && localDiscovery == 0) {
            return true;
        }
        reconcileRuns++;
        boolean allAttached = true;
        for (PaletteKind kind : PaletteKind.values()) {
            final int bit = PaletteFilterStructureClassifier.kindBit(kind);
            final boolean kindDirty = (dirty & bit) != 0;
            final boolean allowWindowDiscovery = (windowDiscovery & bit) != 0;
            final boolean allowLocalDiscovery = (localDiscovery & bit) != 0;
            final Object localCandidate = localDiscoveryCandidates[kind.ordinal()];
            localDiscoveryCandidates[kind.ordinal()] = null;
            if (!kindDirty && !allowWindowDiscovery && !allowLocalDiscovery) {
                continue;
            }
            final PaletteFilterRegistry.PaletteFilterContribution filter = highestOrderContribution(kind);
            final List<PaletteToolbarHostOperations.ButtonContribution> buttons = toolbarContributions.get(kind);
            final PaletteFilterState state = states.get(kind);
            if (filter == null && (buttons == null || buttons.isEmpty())) {
                if (state.controller != null
                        || state.root != null
                        || state.filterBox != null
                        || !state.toolbarButtons.isEmpty()) {
                    PaletteFilterAttachmentSupport.detach(this, state);
                }
                continue;
            }
            final long currentVersion = contributionVersion(kind);
            if (state.controller != null
                    && state.attached
                    && state.appliedContributionVersion == currentVersion
                    && PaletteFilterAttachmentSupport.bindingIsCurrent(state)) {
                if (kindDirty && filter != null && state.kind == PaletteKind.PARAMETER && !state.filterText.isEmpty()) {
                    PaletteParameterRows.refreshAndApplyParameterFilter(this, state, state.filterText);
                }
                continue;
            }
            if (!PaletteFilterAttachmentSupport.attach(
                    this, state, filter, currentVersion, allowWindowDiscovery, allowLocalDiscovery, localCandidate)) {
                allAttached = false;
            }
        }
        return allAttached;
    }

    PaletteFilterRegistry.PaletteFilterContribution highestOrderContribution(final PaletteKind kind) {
        return contributionsByPlugin.values().stream()
                .flatMap(List::stream)
                .filter(contribution -> kind.name().equals(contribution.paletteId()))
                .max(Comparator.comparingInt(PaletteFilterRegistry.PaletteFilterContribution::order))
                .orElse(null);
    }

    @Override
    public void close() {
        closed = true;
        connected = false;
        unwatchStructure();
        onEdt(() -> {
            Arrays.fill(localDiscoveryCandidates, null);
            for (PaletteKind kind : PaletteKind.values()) {
                PaletteFilterAttachmentSupport.detach(this, states.get(kind));
            }
        });
    }

    /**
     * Structured attach status for diagnostics (kind -> outcome description).
     *
     * @return the attach status
     */
    public Map<PaletteKind, String> attachStatus() {
        return Map.copyOf(lastAttachStatus);
    }

    int filterContributionCount(final PaletteKind kind) {
        return highestOrderContribution(kind) == null ? 0 : 1;
    }

    long reconcileCount() {
        return reconcileRuns;
    }

    long windowFallbackScanCount() {
        return windowFallbackScans;
    }

    long attachCount(final PaletteKind kind) {
        return attachCounts[kind.ordinal()];
    }

    String deformerNodeSearchText(final Object node) {
        return PaletteFilterAttachmentSupport.deformerNodeSearchText(this, node);
    }

    String nodeSourceUnavailableDiagnostic() {
        return PaletteFilterAttachmentSupport.nodeSourceUnavailableDiagnostic(this);
    }

    static void appendToken(final StringBuilder builder, final String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        final String token = value.trim().toLowerCase(Locale.ROOT);
        if (builder.length() > 0) {
            builder.append(' ');
        }
        builder.append(token);
    }

    // ------------------------------------------------------------------ util

    /**
     * Raw host member names this UI layer may read outside a verified access plan.
     *
     * <p>The verified plan models reviewed Cubism selectors; palette filtering instead inspects
     * host Swing widgets and document objects discovered through the AWT/component hierarchy —
     * a surface the plan does not model — so the few member reads below run as a deliberate,
     * closed exemption. A name absent from these sets is refused (fail closed) rather than
     * reflectively probed. Never widen the sets silently: a member that can be pinned in a
     * verification record must be read through a {@code VerifiedMemberResolver} instead.</p>
     */
    private static final Set<String> EXEMPT_FIELD_NAMES =
            Set.of(hostSymbol("exemptSceneListenerPaletteField"), hostSymbol("exemptSceneControllerTableDataField"));

    private static final Set<String> EXEMPT_METHOD_NAMES = Set.of(
            hostSymbol("exemptSceneControllerContentMethod"),
            "getSceneSource",
            "getMovieInfo",
            "getSceneName",
            "getTag",
            "getDisplayDuration");

    static Object invoke(final Object target, final String methodName) {
        if (target == null || !EXEMPT_METHOD_NAMES.contains(methodName)) {
            return null;
        }
        try {
            // Cached hierarchy walk of declared methods; the cache applies the access policy once.
            return HostHandleBinder.invokeMethod(MethodHandleCache.declaredUp(target.getClass(), methodName), target);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    static Object field(final Object target, final String name) {
        if (target == null || !EXEMPT_FIELD_NAMES.contains(name)) {
            return null;
        }
        try {
            final Field field = MethodHandleCache.declaredFieldUp(target.getClass(), name);
            if (!field.canAccess(target) && !field.trySetAccessible()) {
                return null;
            }
            return field.get(target);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    static String text(final Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    static String normalize(final String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    static void onEdt(final Runnable runnable) {
        EdtDispatch.post("palette filter EDT update", runnable);
    }

    static void deferOnEdt(final Runnable runnable) {
        EdtDispatch.postDeferred("palette-filter-host-operations", runnable);
    }
}

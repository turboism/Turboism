package dev.turboism.ui.filter;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.LogPaletteHostStructure;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;
import dev.turboism.ui.toolbar.PaletteToolbarHostOperations;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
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

    /** Palette kind names understood by this host. */
    public enum PaletteKind {
        PARAMETER("palette.parameter"),
        DEFORMER("palette.deformer"),
        SCENE("palette.scene"),
        LOG("palette.log");

        final String classHint;

        PaletteKind(final String classHint) {
            this.classHint = classHint;
        }
    }

    private final Map<PaletteKind, PaletteFilterState> states = new ConcurrentHashMap<>();
    private final Map<String, List<PaletteFilterRegistry.PaletteFilterContribution>> contributionsByPlugin =
            new ConcurrentHashMap<>();
    final Map<PaletteKind, List<PaletteToolbarHostOperations.ButtonContribution>> toolbarContributions =
            new ConcurrentHashMap<>();
    final EditorUiPluginResourceRegistry resources;
    volatile java.util.function.BiFunction<dev.turboism.sdk.ui.resource.UiIconRef, Boolean, Optional<javax.swing.Icon>>
            nativeIconResolver = (reference, disabled) -> Optional.empty();

    /** Binds cached native icons for the current verified host connection. */
    public void bindNativeIconResolver(
            final java.util.function.BiFunction<
                            dev.turboism.sdk.ui.resource.UiIconRef, Boolean, Optional<javax.swing.Icon>>
                    resolver) {
        nativeIconResolver = Objects.requireNonNull(resolver, "resolver");
    }

    /** Releases the previous connection's native icon owner. */
    public void clearNativeIconResolver() {
        nativeIconResolver = (reference, disabled) -> Optional.empty();
    }

    private final PaletteControllerResolver controllerResolver;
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
        if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) requestReconcile();
    };

    private volatile boolean structureWatching;
    private final java.util.concurrent.atomic.AtomicBoolean reconcileQueued =
            new java.util.concurrent.atomic.AtomicBoolean();
    /** Set while this class mutates the host tree, so its own events are not a demand. */
    private boolean applying;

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

    public PaletteFilterHostOperations() {
        this(null, null);
    }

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
        }
    }

    /** Binds the scene table host as the single owner of scene row filtering. */
    public void bindSceneFilterSink(final SceneFilterSink sink) {
        this.sceneFilterSink = Objects.requireNonNull(sink, "sink");
    }

    /** Binds the framework Cubism log service so log filtering drives pre-render filtering. */
    public void bindCubismLogService(final dev.turboism.sdk.runtime.CubismLogService service) {
        this.cubismLogService = Objects.requireNonNull(service, "service");
    }

    /** Binds the exact native parameter-row catalog populated by the verified row hook. */
    public void bindParameterRows(final dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator source) {
        this.parameterRows = Objects.requireNonNull(source, "source");
    }

    /** Binds the exact Editor-model resolver used to enumerate rows created before hook installation. */
    public void bindParameterRowsResolver(final VerifiedMemberResolver resolver) {
        this.parameterRowsResolver = Objects.requireNonNull(resolver, "resolver");
    }

    /** Clears the session-owned parameter-row resolver during host replacement or shutdown. */
    public void clearParameterRowsResolver() {
        this.parameterRowsResolver = null;
    }

    /**
     * Binds the verified control-appearance resolver that pins the deformer node-source accessor.
     *
     * <p>The resolver answers the version-specific member name from its record, so this UI layer
     * never restates which release exposes which accessor.</p>
     */
    public void bindControlAppearanceResolver(final VerifiedMemberResolver resolver) {
        this.controlAppearanceResolver = Objects.requireNonNull(resolver, "resolver");
    }

    /** Clears the session-owned control-appearance resolver during host replacement or shutdown. */
    public void clearControlAppearanceResolver() {
        this.controlAppearanceResolver = null;
    }

    /**
     * Arms the host structure watch and reconciles once.
     *
     * <p>Nothing polls for the palette afterwards: a palette that does not exist yet is
     * discovered by the container/hierarchy/window events {@link #watchStructure} observes, and
     * a look-and-feel change re-arms the same path.
     */
    public void connect(final ClassLoader hostClassLoader) {
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        closed = false;
        connected = true;
        watchStructure();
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
     * Host structure event: a demand unless this class caused it.
     *
     * <p>Any container add or remove can create or rebuild a palette, so discovery accepts every
     * container event; a hierarchy event can only matter when one side of the change is a palette
     * this session already owns.
     */
    private void onStructureEvent(final AWTEvent event) {
        if (event == null || !connected || applying) return;
        if (!isStructuralDemand(event)) return;
        requestReconcile();
    }

    private boolean isStructuralDemand(final AWTEvent event) {
        if (event instanceof WindowEvent window) {
            return window.getID() == WindowEvent.WINDOW_OPENED || window.getID() == WindowEvent.WINDOW_CLOSED;
        }
        if (event instanceof ContainerEvent) {
            return true;
        }
        if (!(event instanceof HierarchyEvent)) return false;
        if (!(event.getSource() instanceof Component source)) return false;
        for (PaletteKind kind : PaletteKind.values()) {
            final JComponent root = states.get(kind).root;
            if (root == null) continue;
            if (root == source
                    || SwingUtilities.isDescendingFrom(source, root)
                    || SwingUtilities.isDescendingFrom(root, source)) return true;
        }
        return false;
    }

    /** Coalesces host structure/appearance demands into one reconcile on the EDT. */
    private void requestReconcile() {
        if (closed || !reconcileQueued.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(() -> {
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
        if (contributions.isEmpty()) {
            contributionsByPlugin.remove(pluginId);
        } else {
            contributionsByPlugin.put(pluginId, List.copyOf(contributions));
        }
        requestReconcile();
    }

    /** Replaces the authority-owned filter snapshot for the shared Palette surface. */
    public void setFilterContributions(final List<PaletteFilterRegistry.PaletteFilterContribution> contributions) {
        final List<PaletteFilterRegistry.PaletteFilterContribution> requested =
                List.copyOf(Objects.requireNonNull(contributions, "contributions"));
        for (PaletteFilterRegistry.PaletteFilterContribution contribution : requested) {
            paletteKind(contribution.paletteId());
        }
        if (requested.isEmpty()) {
            contributionsByPlugin.remove("__authority__");
        } else {
            contributionsByPlugin.put("__authority__", requested);
        }
        requestReconcile();
    }

    @Override
    public void setContributions(final List<PaletteToolbarHostOperations.ButtonContribution> contributions) {
        final Map<PaletteKind, List<PaletteToolbarHostOperations.ButtonContribution>> next =
                new java.util.EnumMap<>(PaletteKind.class);
        for (PaletteKind kind : PaletteKind.values()) {
            next.put(kind, new ArrayList<>());
        }
        final Set<String> nativeIds = new java.util.HashSet<>();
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
        for (PaletteKind kind : PaletteKind.values()) {
            toolbarContributions.put(kind, List.copyOf(next.get(kind)));
        }
        requestReconcile();
    }

    @Override
    public void reconcileNow() {
        requestReconcile();
    }

    @Override
    public void clearContributions() {
        for (PaletteKind kind : PaletteKind.values()) {
            toolbarContributions.put(kind, List.of());
        }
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
        boolean allAttached = true;
        for (PaletteKind kind : PaletteKind.values()) {
            final PaletteFilterRegistry.PaletteFilterContribution filter = highestOrderContribution(kind);
            final List<PaletteToolbarHostOperations.ButtonContribution> buttons = toolbarContributions.get(kind);
            final PaletteFilterState state = states.get(kind);
            if (filter == null && (buttons == null || buttons.isEmpty())) {
                detach(state);
                continue;
            }
            if (!attach(state, filter)) {
                allAttached = false;
            }
        }
        return allAttached;
    }

    private PaletteFilterRegistry.PaletteFilterContribution highestOrderContribution(final PaletteKind kind) {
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
            for (PaletteKind kind : PaletteKind.values()) {
                detach(states.get(kind));
            }
        });
    }

    /** Structured attach status for diagnostics (kind -> outcome description). */
    public Map<PaletteKind, String> attachStatus() {
        return Map.copyOf(lastAttachStatus);
    }

    int filterContributionCount(final PaletteKind kind) {
        return highestOrderContribution(kind) == null ? 0 : 1;
    }

    // ------------------------------------------------------------------ attach

    private boolean attach(
            final PaletteFilterState state, final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        if (!bindingIsCurrent(state)) {
            resetBinding(state, true);
        }
        if (state.controller == null) {
            final Object resolved = controllerResolver == null
                    ? resolvePaletteController(state.kind)
                    : controllerResolver.resolve(state.kind);
            if (resolved == null) {
                lastAttachStatus.put(state.kind, "root-not-found");
                return false;
            }
            state.controller = resolved;
            state.root = resolved instanceof JComponent component ? component : null;
            if (state.root == null) {
                lastAttachStatus.put(
                        state.kind, "root-not-swing:" + resolved.getClass().getName());
                resetBinding(state, true);
                return false;
            }
        }
        final boolean installed;
        try {
            installed = switch (state.kind) {
                case SCENE -> attachScene(state, contribution);
                case LOG -> attachLog(state, contribution);
                case PARAMETER -> attachParameter(state, contribution);
                case DEFORMER -> attachDeformer(state, contribution);
            };
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            lastAttachStatus.put(
                    state.kind, "attach-failed:" + failure.getClass().getSimpleName() + ":" + failure.getMessage());
            resetBinding(state, true);
            return false;
        }
        if (!installed) {
            resetBinding(state, true);
        }
        return installed;
    }

    /** Validates that the cached binding still refers to live, visible, connected components. */
    private static boolean bindingIsCurrent(final PaletteFilterState state) {
        final JComponent root = state.root;
        if (root != null) {
            if (!root.isDisplayable()) {
                return false;
            }
            if (!PaletteComponentFinder.isInVisibleCubismWindow(root)) {
                return false;
            }
        }
        final JTable table = state.table;
        if (table != null && (!table.isDisplayable() || !PaletteComponentFinder.isInVisibleCubismWindow(table))) {
            return false;
        }
        final JTextPane textPane = state.sourceTextPane;
        if (textPane != null
                && state.kind != PaletteKind.LOG
                && (!textPane.isDisplayable() || !PaletteComponentFinder.isInVisibleCubismWindow(textPane))) {
            return false;
        }
        if (state.kind == PaletteKind.LOG && state.sourceDoc != null) {
            final javax.swing.text.Document expectedDoc =
                    PaletteLogFilter.isFilterActive(state) ? state.filteredDoc : state.sourceDoc;
            if (state.sourceTextPane == null
                    || expectedDoc == null
                    || state.sourceTextPane.getDocument() != expectedDoc) {
                return false;
            }
            if (!state.sourceTextPane.isDisplayable()
                    || !PaletteComponentFinder.isInVisibleCubismWindow(state.sourceTextPane)) {
                return false;
            }
        }
        if (state.filterBox != null) {
            if (state.kind == PaletteKind.LOG) {
                if (state.scrollShell != null && state.filterBox.panel.getParent() != state.toolbarPanel) {
                    return false;
                }
            } else if (state.toolbarPlacement == null || !state.toolbarPlacement.isCurrent()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Removes injected UI and clears the cached binding. When
     * {@code preserveFilterText} is true the user's keyword survives a
     * re-location; plugin removal/close passes false.
     */
    private static void resetBinding(final PaletteFilterState state, final boolean preserveFilterText) {
        PaletteParameterRows.restoreParameterRows(state);
        PaletteToolbarSupport.detachToolbarButtons(state);
        final String filterText = preserveFilterText ? state.filterText : "";
        PaletteToolbarSupport.detachFilterBox(state);
        if (state.sourceDocumentListener != null && state.sourceDoc != null) {
            state.sourceDoc.removeDocumentListener(state.sourceDocumentListener);
        }
        if (state.sourceTextPane != null
                && state.filteredDoc != null
                && state.sourceTextPane.getDocument() == state.filteredDoc) {
            state.sourceTextPane.setDocument(state.sourceDoc);
        }
        if (state.wrapper != null && state.scrollShell != null) {
            final Container parent = state.wrapper.getParent();
            if (parent != null) {
                LogPaletteHostStructure.replaceComponent(parent, state.wrapper, state.scrollShell);
            }
        }
        if (state.filteredTreeModel != null) {
            if (state.tree != null && state.treeModel != null && state.tree.getModel() == state.filteredTreeModel) {
                state.tree.setModel(state.treeModel);
                PaletteComponentFinder.refreshTableModel(state.table);
            }
            state.filteredTreeModel.dispose();
            state.filteredTreeModel = null;
        }

        // A pre-warming model may still be in flight; dispose it and stop the debounce timer so a
        // detached binding can neither install itself nor fire a stale filter.
        if (state.pendingFilteredTreeModel != null) {
            state.pendingFilteredTreeModel.dispose();
            state.pendingFilteredTreeModel = null;
        }
        if (state.treeFilterTimer != null) {
            state.treeFilterTimer.stop();
            state.treeFilterTimer = null;
        }
        state.controller = null;
        state.scenePalette = null;
        state.root = null;
        state.table = null;
        state.sourceTextPane = null;
        state.sourceDoc = null;
        state.filteredDoc = null;
        state.sourceDocumentListener = null;
        state.mirroringToSource = false;
        state.viewport = null;
        state.scrollShell = null;
        state.wrapper = null;
        state.toolbarPanel = null;
        state.toolbar = null;
        state.filterBox = null;
        state.levelPanel = null;
        state.infoButton = null;
        state.warnButton = null;
        state.errorButton = null;
        // Level toggles survive re-binding: they are user preferences, not binding state.
        // (kept out of reset so the log filter state persists across reconciles)
        state.tree = null;
        state.treeModel = null;
        state.tableModel = null;
        state.rows = List.of();
        state.parameterFilterStamp = null;
        state.originalRowVisibility.clear();
        state.lastRawText = "";
        state.lastKeyword = "";
        state.lastFiltered = "";
        state.filterText = filterText;
    }

    // ------------------------------------------------------- palette resolution

    /**
     * Resolves the palette root per kind using 5.3.02 structural anchors rather
     * than a uniform class-name substring scan.
     */
    private Object resolvePaletteController(final PaletteKind kind) {
        switch (kind) {
            case SCENE -> {
                final JTable remembered = PaletteComponentFinder.findRememberedSceneTable();
                if (remembered != null) {
                    return remembered;
                }
            }
            case DEFORMER -> {
                final JTable table =
                        PaletteComponentFinder.findTreeTable(CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX);
                if (table != null) {
                    return table;
                }
            }
            case PARAMETER -> {
                final JComponent root = PaletteParameterRows.findParameterRowsRoot(PaletteFilterHostOperations.this);
                if (root != null) {
                    return root;
                }
            }
            case LOG -> {
                final JTextPane pane = LogPaletteHostStructure.findLogTextPane();
                if (pane != null) {
                    return pane;
                }
            }
        }
        // Fallback: class-path hint scan (kept for unknown shapes; fails closed otherwise).
        for (Window window : Window.getWindows()) {
            // A window that is not showing cannot display a palette; skipping it
            // prunes the host's cached hidden dialogs from the idle poll.
            if (!window.isShowing()) continue;
            final Object root = PaletteComponentFinder.findPaletteRoot(window, kind, null);
            if (root != null) {
                return root;
            }
        }
        return null;
    }

    // ------------------------------------------------------------ attach kinds

    private boolean attachScene(
            final PaletteFilterState state, final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        final JComponent component = state.root;
        if (component == null) return false;
        final JTable table =
                component instanceof JTable tableValue ? tableValue : PaletteComponentFinder.findTable(component);
        if (table == null) {
            lastAttachStatus.put(
                    state.kind,
                    "scene-table-not-found root=" + component.getClass().getName());
            return false;
        }
        final Container toolbar = PaletteComponentFinder.findToolbarContainer(table);
        if (toolbar == null) {
            lastAttachStatus.put(
                    state.kind,
                    "scene-toolbar-not-found table=" + table.getClass().getName());
            return false;
        }
        state.table = table;
        state.root = table;
        state.toolbar = toolbar;
        if (contribution != null) {
            final Object palette = PaletteSceneFilter.reverseResolvePalette(table);
            if (palette == null) {
                lastAttachStatus.put(
                        state.kind,
                        "scene-palette-not-found table=" + table.getClass().getName());
                return false;
            }
            state.scenePalette = palette;
            PaletteToolbarSupport.ensureFilterBox(state, toolbar, contribution, text -> {
                state.filterText = normalize(text);
                state.lastKeyword = state.filterText;
                if (sceneFilterSink != null) sceneFilterSink.setSceneFilter(state.filterText);
            });
            if (sceneFilterSink != null && !Objects.equals(state.lastKeyword, state.filterText)) {
                state.lastKeyword = state.filterText;
                sceneFilterSink.setSceneFilter(state.filterText);
            }
        } else {
            PaletteToolbarSupport.detachFilterBox(state);
        }
        PaletteToolbarSupport.syncToolbarButtons(PaletteFilterHostOperations.this, state, toolbar);
        lastAttachStatus.put(
                state.kind,
                "attached table=" + table.getClass().getName() + " toolbar="
                        + toolbar.getClass().getName());
        return true;
    }

    private boolean attachDeformer(
            final PaletteFilterState state, final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        final JComponent component = state.root;
        if (component == null) return false;
        final JTable table =
                component instanceof JTable tableValue ? tableValue : PaletteComponentFinder.findTable(component);
        if (table == null) {
            lastAttachStatus.put(
                    state.kind,
                    "deformer-table-not-found root=" + component.getClass().getName());
            return false;
        }
        final Container toolbar = PaletteComponentFinder.findToolbarContainer(table);
        if (toolbar == null) {
            lastAttachStatus.put(
                    state.kind,
                    "deformer-toolbar-not-found table=" + table.getClass().getName());
            return false;
        }
        state.table = table;
        state.toolbar = toolbar;
        if (contribution != null) {
            final JTree tree = PaletteComponentFinder.extractTree(table);
            if (tree == null) {
                lastAttachStatus.put(
                        state.kind,
                        "deformer-tree-not-found table=" + table.getClass().getName());
                return false;
            }
            state.tree = tree;
            if (state.treeModel == null) state.treeModel = tree.getModel();
            final String nodeSourceUnavailable = nodeSourceUnavailableDiagnostic();
            if (nodeSourceUnavailable != null) {
                lastAttachStatus.put(state.kind, nodeSourceUnavailable);
                return false;
            }
            PaletteToolbarSupport.ensureFilterBox(state, toolbar, contribution, text -> {
                state.filterText = normalize(text);
                PaletteTreeFilter.scheduleTreeFilter(PaletteFilterHostOperations.this, state, text);
            });
            PaletteTreeFilter.applyTreeFilter(PaletteFilterHostOperations.this, state, tree, state.filterText);
        } else {
            if (state.tree != null) PaletteTreeFilter.restoreOriginalDeformerTree(state, state.tree);
            PaletteToolbarSupport.detachFilterBox(state);
        }
        PaletteToolbarSupport.syncToolbarButtons(PaletteFilterHostOperations.this, state, toolbar);
        lastAttachStatus.put(
                state.kind,
                "attached table=" + table.getClass().getName() + " toolbar="
                        + toolbar.getClass().getName());
        return true;
    }

    private boolean attachParameter(
            final PaletteFilterState state, final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        final JComponent component = state.root;
        if (component == null) return false;
        final Container toolbar = PaletteComponentFinder.findParameterToolbar(component);
        if (toolbar == null) {
            lastAttachStatus.put(
                    state.kind,
                    "parameter-toolbar-not-found root=" + component.getClass().getName());
            return false;
        }
        state.toolbar = toolbar;
        if (contribution != null) {
            final List<ParameterFilterRow> rows =
                    PaletteParameterRows.parameterFilterRows(PaletteFilterHostOperations.this, component);
            if (rows.isEmpty()) {
                lastAttachStatus.put(
                        state.kind,
                        "parameter-rows-not-found root=" + component.getClass().getName());
                return false;
            }
            state.rows = rows;
            final Set<JComponent> live = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (ParameterFilterRow row : rows) {
                live.add(row.component());
                state.originalRowVisibility.putIfAbsent(
                        row.component(), row.component().isVisible());
            }
            PaletteParameterRows.restoreDiscardedParameterRows(state.originalRowVisibility, live);
            PaletteToolbarSupport.ensureFilterBox(
                    state, toolbar, contribution, text -> PaletteParameterRows.applyParameterFilter(state, text));
            PaletteParameterRows.applyParameterFilter(state, state.filterText);
        } else {
            PaletteParameterRows.restoreParameterRows(state);
            PaletteToolbarSupport.detachFilterBox(state);
        }
        PaletteToolbarSupport.syncToolbarButtons(PaletteFilterHostOperations.this, state, toolbar);
        lastAttachStatus.put(
                state.kind,
                "attached root=" + component.getClass().getName() + " toolbar="
                        + toolbar.getClass().getName());
        return true;
    }

    private boolean attachLog(
            final PaletteFilterState state, final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        if (contribution == null && (state.sourceDoc != null || state.filteredDoc != null)) {
            resetBinding(state, true);
            return false;
        }
        if (contribution != null
                && state.sourceDoc != null
                && state.sourceTextPane != null
                && state.sourceTextPane.isDisplayable()) {
            final javax.swing.text.Document expectedDoc =
                    PaletteLogFilter.isFilterActive(state) ? state.filteredDoc : state.sourceDoc;
            if (expectedDoc != null && state.sourceTextPane.getDocument() == expectedDoc) {
                PaletteToolbarSupport.syncToolbarButtons(PaletteFilterHostOperations.this, state, state.toolbarPanel);
                if (PaletteLogFilter.isFilterActive(state)) {
                    PaletteLogFilter.refreshFilteredLogText(state);
                }
                return true;
            }
        }
        final JComponent component = state.root;
        if (component == null) return false;
        final JTextPane textPane =
                component instanceof JTextPane pane ? pane : PaletteComponentFinder.findTextPane(component);
        if (textPane == null) {
            lastAttachStatus.put(
                    state.kind,
                    "log-textpane-not-found root=" + component.getClass().getName());
            return false;
        }
        final JViewport viewport = LogPaletteHostStructure.findAncestorViewport(textPane);
        if (viewport == null || viewport.getParent() == null) {
            lastAttachStatus.put(state.kind, "log-scrollshell-not-found");
            return false;
        }
        final Container scrollShell = viewport.getParent();
        state.sourceTextPane = textPane;
        state.viewport = viewport;
        state.scrollShell = scrollShell;
        PaletteLogFilter.ensureLogToolbar(PaletteFilterHostOperations.this, state, scrollShell, contribution);
        PaletteToolbarSupport.syncToolbarButtons(PaletteFilterHostOperations.this, state, state.toolbarPanel);
        if (contribution != null) {
            state.sourceDoc = textPane.getDocument();
            PaletteLogFilter.installFilteredDocument(state);
            PaletteLogFilter.refreshFilteredLogText(state);
        }
        lastAttachStatus.put(
                state.kind,
                "attached pane=" + textPane.getClass().getName()
                        + " scrollShell=" + scrollShell.getClass().getName()
                        + " filter=" + (contribution != null));
        return true;
    }

    // ------------------------------------------------------------- filter box

    // ------------------------------------------------------- scene filtering

    // --------------------------------------------------------- log filtering

    // ------------------------------------------------------- tree filtering

    /** Exact deformer fields the bound control-appearance record pins: node source ID and name. */
    /**
     * Search text for one deformer-tree node. The node→source accessor comes from the bound
     * ui-control-appearance record (alias {@code cubism.ui-control-appearance.part.node-source}),
     * so the accessor member name follows the verified release instead of a version map in this
     * layer. The id/name chain continues through the bound Editor-model resolver
     * ({@code parameter-controllable-source.id} → {@code id.value} plus
     * {@code parameter-controllable-source.local-name}).
     *
     * <p>A single-node resolution failure yields an empty search text (that node does not match);
     * the attach/apply guards fail the whole deformer filter closed when the binding itself is
     * unavailable, so this method is never asked to filter an unresolvable tree.</p>
     */
    String deformerNodeSearchText(final Object node) {
        final VerifiedMemberResolver resolver = parameterRowsResolver;
        if (resolver == null) {
            return "";
        }
        final VerifiedMemberResolver appearance = controlAppearanceResolver;
        final Optional<DeformerNodeSourceProfile> profile = DeformerNodeSourceProfile.forResolver(appearance);
        if (appearance == null || profile.isEmpty()) {
            return "";
        }
        final Object source;
        try {
            source = appearance.invoke(profile.get().alias(), node);
        } catch (VerifiedAccessException unreadableNode) {
            // Per-node fail closed: an unresolvable node simply does not match the keyword.
            return "";
        }
        if (source == null || source == node) {
            return "";
        }
        final StringBuilder builder = new StringBuilder();
        try {
            final Object id = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", source);
            if (id == null) {
                return "";
            }
            appendToken(builder, text(resolver.invoke("cubism.editor-model.id.value", id)));
            appendToken(
                    builder,
                    text(resolver.invoke("cubism.editor-model.parameter-controllable-source.local-name", source)));
        } catch (VerifiedAccessException perNodeFailure) {
            // Per-node fail closed: an unresolvable node simply does not match the keyword.
            return "";
        }
        return builder.toString();
    }

    /** Verified Editor-model aliases of the deformer id/name search-text chain. */
    private static final List<String> DEORMER_ID_NAME_ALIASES = List.of(
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.parameter-controllable-source.local-name");

    /**
     * Binding-period guard for deformer tree filtering. Returns a fail-closed diagnostic when
     * filtering must not run, {@code null} when the exact-version node→source accessor binding
     * and the whole id/name chain are available.
     *
     * <p>Fail closed on: unbound Editor-model resolver, unknown Cubism version, unresolvable
     * accessor in the attested host class loader, or any missing id/name alias in the verified
     * plan. Callers restore the original tree model and never install a FilteredTreeModel whose
     * matches would all be empty (the 5.2.03 silent-collapse regression).</p>
     */
    String nodeSourceUnavailableDiagnostic() {
        final VerifiedMemberResolver resolver = parameterRowsResolver;
        if (resolver == null) {
            return "tree-filter:node-source-unavailable resolver=unbound";
        }
        final VerifiedMemberResolver appearance = controlAppearanceResolver;
        if (appearance == null) {
            return "tree-filter:node-source-unavailable control-appearance=unbound";
        }
        final Optional<DeformerNodeSourceProfile> profile = DeformerNodeSourceProfile.forResolver(appearance);
        if (profile.isEmpty()) {
            return "tree-filter:node-source-unavailable version=" + appearance.admittedCubismVersion();
        }
        if (!nodeSourceAccessorResolvable(appearance, profile.get())) {
            return "tree-filter:node-source-unavailable accessor="
                    + profile.get().accessorName() + " class=" + profile.get().ownerBinaryName();
        }
        // The whole id/name chain must be present in the verified plan; a missing alias would
        // make every node search text empty and silently collapse the tree.
        for (String alias : DEORMER_ID_NAME_ALIASES) {
            try {
                resolver.verifiedSelector(alias);
            } catch (VerifiedAccessException missingAlias) {
                return "tree-filter:node-source-unavailable alias=" + alias;
            }
        }
        return null;
    }

    /**
     * Binding-period validation in the attested host class loader: the record-pinned owner class
     * must load, declare the exact accessor name with no parameters, return {@code Object} (pinned
     * descriptor {@code ()Ljava/lang/Object;}), and be accessible. Any mismatch disables deformer
     * filtering (fail closed); no guessing fallback is attempted.
     */
    private static boolean nodeSourceAccessorResolvable(
            final VerifiedMemberResolver appearance, final DeformerNodeSourceProfile profile) {
        try {
            final Class<?> owner = Class.forName(profile.ownerBinaryName(), false, appearance.hostClassLoader());
            final Method accessor = owner.getDeclaredMethod(profile.accessorName());
            if (accessor.getParameterCount() != 0
                    || accessor.getReturnType() != Object.class
                    || !accessor.getDeclaringClass().equals(owner)) {
                return false;
            }
            // No-arg instance accessor: reflective access is granted once trySetAccessible
            // succeeds (canAccess(null) would throw for instance methods and is not usable here).
            return accessor.trySetAccessible();
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError | SecurityException unavailable) {
            return false;
        }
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

    // ------------------------------------------------------------ resolution

    private void detach(final PaletteFilterState state) {
        if (state == null) {
            return;
        }
        resetBinding(state, false);
        if (state.kind == PaletteKind.LOG && cubismLogService != null) {
            cubismLogService.setFilter(dev.turboism.sdk.runtime.CubismLogService.LogFilter.all());
        }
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
     *
     * <p>Fields:</p>
     * <ul>
     *   <li>{@code a} — scene-table row listener → palette controller
     *       ({@code com.live2d.cubism.view.palette.scene.m}; verified selector
     *       {@code cubism.scene-palette.listener.palette})</li>
     *   <li>{@code h} — scene palette controller → displayed row list
     *       ({@code com.live2d.cubism.view.palette.scene.b}; selector
     *       {@code cubism.scene-palette.controller.table-data}, retained scene-filter path)</li>
     * </ul>
     *
     * <p>Zero-argument methods:</p>
     * <ul>
     *   <li>{@code e} — scene palette controller → animation content
     *       ({@code cubism.scene-palette.controller.content}, retained scene-filter path)</li>
     *   <li>{@code getSceneSource},{@code getMovieInfo},{@code getSceneName},{@code getTag},
     *       {@code getDisplayDuration} — scene document/source/movie-info projections of the
     *       retained scene-filter path ({@code cubism.scene-palette.*} selectors)</li>
     * </ul>
     */
    private static final java.util.Set<String> EXEMPT_FIELD_NAMES = java.util.Set.of(
            hostSymbol("exemptSceneListenerPaletteField"), hostSymbol("exemptSceneControllerTableDataField"));

    private static final java.util.Set<String> EXEMPT_METHOD_NAMES = java.util.Set.of(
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
            return MethodHandleCache.declaredUp(target.getClass(), methodName).invoke(target);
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
}

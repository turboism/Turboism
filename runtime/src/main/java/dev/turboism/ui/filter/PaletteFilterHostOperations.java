package dev.turboism.ui.filter;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.LogPaletteHostStructure;
import dev.turboism.ui.host.SharedViewStateAdapter;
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
import java.lang.reflect.InaccessibleObjectException;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.CellRendererPane;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JToolTip;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.tree.TreePath;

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
    private static final int ALL_KINDS_MASK = (1 << PaletteKind.values().length) - 1;
    private static final int DISCOVERY_SHIFT = PaletteKind.values().length;
    private static final int LOCAL_DISCOVERY_SHIFT = PaletteKind.values().length * 2;
    private static final String CUBISM_TEXT_SETTER_PROPERTY = "IS_IN_TEXT_SETTER";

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

    private final Map<PaletteKind, PaletteFilterState> states = new ConcurrentHashMap<>();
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
        if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) {
            markAllDirtyWithDiscovery();
            requestReconcile();
        }
    };

    private volatile boolean structureWatching;
    private final java.util.concurrent.atomic.AtomicBoolean reconcileQueued =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final AtomicInteger dirtyMask = new AtomicInteger();
    private final AtomicInteger discoveryMask = new AtomicInteger();
    private final AtomicInteger localDiscoveryMask = new AtomicInteger();
    private final Object[] localDiscoveryCandidates = new Object[PaletteKind.values().length];
    private final AtomicLong[] contributionVersions = new AtomicLong[PaletteKind.values().length];
    private final long[] attachCounts = new long[PaletteKind.values().length];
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
        if (kind == null || target == null) {
            return null;
        }
        if (!independentFilter) {
            if (kind == PaletteTabInfo.Kind.PARAMETER && parameterRows != null) {
                final PaletteFilterState parameterState = states.get(PaletteKind.PARAMETER);
                if (parameterState != null) {
                    return new ParameterSelectionOnlyAdapter(parameterState);
                }
            }
            return null;
        }
        if (kind == PaletteTabInfo.Kind.PARTS) {
            final javax.swing.JTextField nativeField = PaletteComponentFinder.findNativeFilterField(target);
            if (nativeField == null) {
                return null;
            }
            return new PartsNativeSearchAdapter(target, nativeField);
        }
        final PaletteKind filterKind =
                switch (kind) {
                    case PARAMETER -> PaletteKind.PARAMETER;
                    case DEFORMER -> PaletteKind.DEFORMER;
                    case SCENE -> PaletteKind.SCENE;
                    case LOG -> PaletteKind.LOG;
                    default -> null;
                };
        if (filterKind == null) {
            return null;
        }
        if (!canSupportIndependentFilterKind(filterKind)) {
            return null;
        }
        final PaletteFilterRegistry.PaletteFilterContribution contribution = highestOrderContribution(filterKind);
        final PaletteFilterState state = states.get(filterKind);
        if (state == null || contribution == null) {
            return null;
        }
        ensurePortalBinding(state, target);
        return new FilterViewStateAdapter(state);
    }

    private boolean canSupportIndependentFilterKind(final PaletteKind kind) {
        return switch (kind) {
            case PARAMETER -> parameterRows != null;
            case DEFORMER -> nodeSourceUnavailableDiagnostic() == null;
            case SCENE -> sceneFilterSink != null;
            case LOG -> true;
        };
    }

    /** Ensures the filter seam references the live widgets currently hosted under {@code target}. */
    private boolean ensurePortalBinding(final PaletteFilterState state, final JComponent target) {
        if (state == null || target == null) {
            return false;
        }
        return switch (state.kind) {
            case PARAMETER -> ensureParameterPortalBinding(state, target);
            case DEFORMER -> ensureDeformerPortalBinding(state, target);
            case LOG -> ensureLogPortalBinding(state, target);
            case SCENE -> ensureScenePortalBinding(state, target);
        };
    }

    private boolean ensureParameterPortalBinding(final PaletteFilterState state, final JComponent target) {
        boolean needsRefresh = state.rows.isEmpty();
        if (!needsRefresh) {
            for (final ParameterFilterRow row : state.rows) {
                if (!SwingUtilities.isDescendingFrom(row.component(), target)) {
                    needsRefresh = true;
                    break;
                }
            }
        }
        if (!needsRefresh) {
            return false;
        }
        List<ParameterFilterRow> rows = PaletteParameterRows.parameterFilterRows(this, target);
        if (rows.isEmpty()) {
            PaletteParameterRows.replayExistingParameterRows(this);
            rows = PaletteParameterRows.parameterFilterRows(this, target);
        }
        if (rows.isEmpty()) {
            return false;
        }
        state.rows = rows;
        final Set<JComponent> live = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (final ParameterFilterRow row : rows) {
            live.add(row.component());
            state.originalRowVisibility.putIfAbsent(
                    row.component(), row.component().isVisible());
        }
        PaletteParameterRows.restoreDiscardedParameterRows(state.originalRowVisibility, live);
        state.parameterFilterStamp = null;
        return true;
    }

    private boolean ensureDeformerPortalBinding(final PaletteFilterState state, final JComponent target) {
        if (state.table != null
                && state.tree != null
                && state.treeModel != null
                && SwingUtilities.isDescendingFrom(state.table, target)) {
            return false;
        }
        JTable table = PaletteComponentFinder.findTreeTable(target, CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX);
        if (table == null) {
            table = PaletteComponentFinder.findTable(target);
        }
        if (table == null) {
            return false;
        }
        final JTree tree = PaletteComponentFinder.extractTree(table);
        if (tree == null) {
            return false;
        }
        if (state.filteredTreeModel != null && tree != state.tree) {
            state.filteredTreeModel.dispose();
            state.filteredTreeModel = null;
        }
        state.table = table;
        state.tree = tree;
        state.treeModel = tree.getModel() instanceof FilteredTreeModel existing ? existing.delegate : tree.getModel();
        state.unfilteredExpandedPaths = PaletteTreeFilter.captureExpandedPaths(tree);
        return true;
    }

    private boolean ensureLogPortalBinding(final PaletteFilterState state, final JComponent target) {
        if (state.sourceTextPane != null
                && state.sourceDoc != null
                && SwingUtilities.isDescendingFrom(state.sourceTextPane, target)) {
            return false;
        }
        JTextPane textPane = LogPaletteHostStructure.findLogTextPane(target);
        if (textPane == null) {
            textPane = PaletteComponentFinder.findTextPane(target);
        }
        if (textPane == null) {
            return false;
        }
        state.sourceTextPane = textPane;
        if (state.sourceDoc == null) {
            state.sourceDoc = textPane.getDocument();
        }
        PaletteLogFilter.installFilteredDocument(state);
        return true;
    }

    private boolean ensureScenePortalBinding(final PaletteFilterState state, final JComponent target) {
        if (state.table != null && SwingUtilities.isDescendingFrom(state.table, target)) {
            return false;
        }
        final JTable table = PaletteComponentFinder.findTable(target);
        if (table == null) {
            return false;
        }
        state.table = table;
        return true;
    }

    private record FilterViewSnapshot(
            String keyword, String fieldText, boolean showInfo, boolean showWarn, boolean showError) {}

    private record ButtonVisualState(javax.swing.Icon icon, boolean selected) {}

    private record PartsNativeSearchSnapshot(String text, List<ButtonVisualState> buttonStates) {}

    private record FilterTransientToken(List<TreePath> deformerExpanded) {}

    private record ParameterRowSelectionSnapshot(
            javax.swing.LookAndFeel lookAndFeel, Map<JComponent, java.awt.Color> backgrounds) {}

    private ParameterRowSelectionSnapshot captureParameterRowSelection(
            final PaletteFilterState state, final JComponent target) {
        ensureParameterPortalBinding(state, target);
        if (state.rows.isEmpty()) {
            return null;
        }
        final Map<JComponent, java.awt.Color> backgrounds = new java.util.IdentityHashMap<>();
        for (final ParameterFilterRow row : state.rows) {
            final JComponent component = row.component();
            recordComponentBackground(component, backgrounds);
            for (int index = 0; index < component.getComponentCount(); index++) {
                if (component.getComponent(index) instanceof JComponent child) {
                    recordComponentBackground(child, backgrounds);
                }
            }
        }
        return new ParameterRowSelectionSnapshot(UIManager.getLookAndFeel(), backgrounds);
    }

    private static void recordComponentBackground(
            final JComponent component, final Map<JComponent, java.awt.Color> backgrounds) {
        if (component.isBackgroundSet()) {
            final java.awt.Color color = component.getBackground();
            if (color != null) {
                backgrounds.put(component, color);
            }
        }
    }

    private static void applyParameterRowSelection(final Object rawSelection) {
        if (!(rawSelection instanceof ParameterRowSelectionSnapshot snapshot)) {
            return;
        }
        if (snapshot.lookAndFeel() != UIManager.getLookAndFeel()) {
            return;
        }
        for (final Map.Entry<JComponent, java.awt.Color> entry :
                snapshot.backgrounds().entrySet()) {
            final JComponent component = entry.getKey();
            final java.awt.Color desired = entry.getValue();
            if (!Objects.equals(component.getBackground(), desired)) {
                component.setBackground(desired);
            }
        }
    }

    private final class ParameterSelectionOnlyAdapter implements SharedViewStateAdapter {
        private final PaletteFilterState state;

        ParameterSelectionOnlyAdapter(final PaletteFilterState state) {
            this.state = state;
        }

        @Override
        public Object captureViewState(final JComponent target) {
            return null;
        }

        @Override
        public void applyViewState(final JComponent target, final Object stateSnapshot) {
            // Selection-only adapter leaves filter controls untouched.
        }

        @Override
        public Object captureSelectionState(final JComponent target) {
            return captureParameterRowSelection(state, target);
        }

        @Override
        public void applySelectionState(final JComponent target, final Object selectionState) {
            applyParameterRowSelection(selectionState);
        }
    }

    private final class FilterViewStateAdapter implements SharedViewStateAdapter {
        private final PaletteFilterState state;
        private String currentFieldText;
        private boolean closed;

        FilterViewStateAdapter(final PaletteFilterState state) {
            this.state = state;
            this.currentFieldText = state.filterBox != null ? state.filterBox.field.getText() : state.filterText;
        }

        private FilterViewSnapshot snapshot() {
            final String liveFieldText = state.filterBox != null ? state.filterBox.field.getText() : currentFieldText;
            currentFieldText = liveFieldText == null ? "" : liveFieldText;
            return new FilterViewSnapshot(
                    normalize(currentFieldText), currentFieldText, state.showInfo, state.showWarn, state.showError);
        }

        @Override
        public Object captureViewState(final JComponent target) {
            return snapshot();
        }

        @Override
        public boolean isFilterActive(final Object rawState) {
            return rawState instanceof FilterViewSnapshot snap
                    && !snap.keyword().isEmpty();
        }

        @Override
        public void applyViewState(final JComponent target, final Object snapshot) {
            applySnapshot(target, snapshot, false);
        }

        @Override
        public void applyTransientViewState(final JComponent target, final Object snapshot) {
            applySnapshot(target, snapshot, true);
        }

        @Override
        public Object captureTransientState(final JComponent target) {
            final List<TreePath> expanded = state.kind == PaletteKind.DEFORMER && state.tree != null
                    ? PaletteTreeFilter.captureExpandedPaths(state.tree)
                    : null;
            return new FilterTransientToken(expanded);
        }

        @Override
        public void restoreTransientState(final JComponent target, final Object token) {
            if (state.filterBox != null) {
                state.filterBox.setTransientRenderText(null);
            }
            if (state.kind == PaletteKind.LOG) {
                PaletteLogFilter.refreshLogLevelButtons(state);
            }
            if (token instanceof FilterTransientToken transientToken
                    && transientToken.deformerExpanded() != null
                    && state.kind == PaletteKind.DEFORMER
                    && state.tree != null) {
                PaletteTreeFilter.restoreExpandedPaths(state.tree, transientToken.deformerExpanded());
            }
        }

        @Override
        public Object captureSelectionState(final JComponent target) {
            if (state.kind != PaletteKind.PARAMETER) {
                return null;
            }
            return captureParameterRowSelection(state, target);
        }

        @Override
        public void applySelectionState(final JComponent target, final Object selectionState) {
            if (state.kind != PaletteKind.PARAMETER) {
                return;
            }
            applyParameterRowSelection(selectionState);
        }

        @Override
        public void closeViewStateAdapter(final JComponent target) {
            if (closed) {
                return;
            }
            closed = true;
            if (state.filterBox != null) {
                state.filterBox.setTransientRenderText(null);
            }
            if (state.kind == PaletteKind.LOG) {
                state.transientLogDoc = null;
                PaletteLogFilter.refreshLogLevelButtons(state);
                PaletteLogFilter.refreshFilteredLogText(state);
            }
        }

        private boolean treeModelReflectsKeyword(final String keyword) {
            if (state.tree == null || state.treeModel == null) {
                return true;
            }
            if (keyword.isEmpty()) {
                return state.tree.getModel() == state.treeModel;
            }
            return state.filteredTreeModel != null
                    && state.tree.getModel() == state.filteredTreeModel
                    && keyword.equals(state.filteredTreeModel.keyword());
        }

        private void syncLiveFilterFieldText(final String desiredText) {
            if (state.filterBox == null) {
                return;
            }
            final String text = desiredText == null ? "" : desiredText;
            if (text.equals(state.filterBox.field.getText())) {
                return;
            }
            applyingViewState = true;
            try {
                state.filterBox.field.setText(text);
            } finally {
                applyingViewState = false;
            }
        }

        private void refreshTransientLogButtons(final FilterViewSnapshot snapshot) {
            final boolean dark = dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark();
            if (state.infoButton != null) {
                PaletteLogFilter.refreshLogLevelButton(state.infoButton, LogLevel.INFO, snapshot.showInfo(), dark);
            }
            if (state.warnButton != null) {
                PaletteLogFilter.refreshLogLevelButton(state.warnButton, LogLevel.WARN, snapshot.showWarn(), dark);
            }
            if (state.errorButton != null) {
                PaletteLogFilter.refreshLogLevelButton(state.errorButton, LogLevel.ERROR, snapshot.showError(), dark);
            }
        }

        private void applySnapshot(final JComponent target, final Object rawSnapshot, final boolean transientRender) {
            if (!(rawSnapshot instanceof FilterViewSnapshot snapshot)) {
                return;
            }
            final boolean rebound = ensurePortalBinding(state, target);
            if (transientRender) {
                if (state.filterBox != null) {
                    state.filterBox.setTransientRenderText(snapshot.fieldText());
                }
                if (state.kind == PaletteKind.LOG) {
                    refreshTransientLogButtons(snapshot);
                    PaletteLogFilter.applyTransientLogFilter(
                            state, snapshot.keyword(), snapshot.showInfo(), snapshot.showWarn(), snapshot.showError());
                    return;
                }
            } else {
                if (state.filterBox != null) {
                    state.filterBox.setTransientRenderText(null);
                }
                syncLiveFilterFieldText(snapshot.fieldText());
                if (!rebound && snapshot().equals(snapshot)) {
                    if (state.kind != PaletteKind.DEFORMER || treeModelReflectsKeyword(snapshot.keyword())) {
                        if (state.kind != PaletteKind.LOG
                                || state.sourceTextPane == null
                                || state.sourceTextPane.getDocument() != state.transientLogDoc) {
                            return;
                        }
                    }
                }
            }
            state.filterText = snapshot.keyword();
            state.showInfo = snapshot.showInfo();
            state.showWarn = snapshot.showWarn();
            state.showError = snapshot.showError();
            currentFieldText = snapshot.fieldText();
            switch (state.kind) {
                case PARAMETER -> PaletteParameterRows.applyParameterFilter(state, snapshot.fieldText());
                case DEFORMER -> {
                    if (state.tree != null) {
                        PaletteTreeFilter.applyTreeFilter(
                                PaletteFilterHostOperations.this,
                                state,
                                state.tree,
                                snapshot.fieldText(),
                                transientRender);
                    }
                }
                case SCENE -> {
                    state.lastKeyword = snapshot.keyword();
                    if (sceneFilterSink != null) {
                        sceneFilterSink.setSceneFilter(snapshot.keyword());
                    }
                }
                case LOG -> {
                    PaletteLogFilter.refreshLogLevelButtons(state);
                    PaletteLogFilter.refreshFilteredLogText(state);
                    PaletteLogFilter.publishLogFilter(PaletteFilterHostOperations.this, state);
                }
            }
        }
    }

    /**
     * Reuses Cubism's native Parts search field and object-type toggle buttons per view without
     * injecting or hiding filter bars.
     */
    private static final class PartsNativeSearchAdapter implements SharedViewStateAdapter {
        private javax.swing.JTextField nativeField;
        private List<javax.swing.AbstractButton> toggleButtons;

        PartsNativeSearchAdapter(final JComponent target, final javax.swing.JTextField initialField) {
            this.nativeField = initialField;
            this.toggleButtons = PaletteComponentFinder.findNativeSearchToggleButtons(initialField, target);
        }

        private boolean ensureNativeControls(final JComponent target) {
            if (nativeField == null || !SwingUtilities.isDescendingFrom(nativeField, target)) {
                nativeField = PaletteComponentFinder.findNativeFilterField(target);
                toggleButtons = nativeField == null
                        ? List.of()
                        : PaletteComponentFinder.findNativeSearchToggleButtons(nativeField, target);
            }
            return nativeField != null;
        }

        @Override
        public boolean supportsTransientMirror() {
            return false;
        }

        @Override
        public Object captureViewState(final JComponent target) {
            if (!ensureNativeControls(target)) {
                return null;
            }
            final String text = nativeField.getText() == null ? "" : nativeField.getText();
            final List<ButtonVisualState> states = new ArrayList<>(toggleButtons.size());
            for (final javax.swing.AbstractButton button : toggleButtons) {
                states.add(new ButtonVisualState(button.getIcon(), button.isSelected()));
            }
            return new PartsNativeSearchSnapshot(text, List.copyOf(states));
        }

        @Override
        public void applyViewState(final JComponent target, final Object rawState) {
            if (!(rawState instanceof PartsNativeSearchSnapshot desired) || !ensureNativeControls(target)) {
                return;
            }
            final String currentText = nativeField.getText() == null ? "" : nativeField.getText();
            final boolean textDiffers = !Objects.equals(currentText, desired.text());
            final int buttonCount =
                    Math.min(toggleButtons.size(), desired.buttonStates().size());
            final List<javax.swing.AbstractButton> buttonsToToggle = new ArrayList<>();
            for (int index = 0; index < buttonCount; index++) {
                final javax.swing.AbstractButton button = toggleButtons.get(index);
                final ButtonVisualState targetState = desired.buttonStates().get(index);
                if (button.isEnabled() && buttonDiffers(button, targetState)) {
                    buttonsToToggle.add(button);
                }
            }
            if (!textDiffers && buttonsToToggle.isEmpty()) {
                return;
            }
            if (!buttonsToToggle.isEmpty()) {
                // Update text quietly before clicking native toggle buttons so Parts rebuilds once.
                if (textDiffers) {
                    setTextQuietly(nativeField, desired.text());
                }
                for (final javax.swing.AbstractButton button : buttonsToToggle) {
                    button.doClick(0);
                }
                return;
            }
            nativeField.setText(desired.text());
        }

        private static boolean buttonDiffers(final javax.swing.AbstractButton button, final ButtonVisualState desired) {
            return button.getIcon() != desired.icon() || button.isSelected() != desired.selected();
        }

        private static void setTextQuietly(final javax.swing.JTextField field, final String text) {
            final Object prior = field.getClientProperty(CUBISM_TEXT_SETTER_PROPERTY);
            field.putClientProperty(CUBISM_TEXT_SETTER_PROPERTY, Boolean.TRUE);
            try {
                field.setText(text);
            } finally {
                field.putClientProperty(CUBISM_TEXT_SETTER_PROPERTY, prior);
            }
        }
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
        final int demand = classifyStructureEvent(event, true);
        if (demand == 0) return;
        recordDemand(
                demand & ALL_KINDS_MASK,
                (demand >>> DISCOVERY_SHIFT) & ALL_KINDS_MASK,
                (demand >>> LOCAL_DISCOVERY_SHIFT) & ALL_KINDS_MASK);
        requestReconcile();
    }

    boolean isStructuralDemand(final AWTEvent event) {
        return classifyStructureEvent(event, false) != 0;
    }

    /**
     * Classifies a structure event into packed bitmasks (lower bits = dirty kinds, middle bits =
     * full-window discovery-allowed kinds, upper bits = local-subtree discovery kinds). Returns
     * {@code 0} when the event should be ignored.
     */
    private int classifyStructureEvent(final AWTEvent event, final boolean recordCandidates) {
        if (event instanceof WindowEvent window) {
            return classifyWindowEvent(window);
        }
        if (event instanceof ContainerEvent containerEvent) {
            return classifyContainerEvent(containerEvent, recordCandidates);
        }
        if (event instanceof HierarchyEvent hierarchyEvent) {
            return classifyHierarchyEvent(hierarchyEvent);
        }
        return 0;
    }

    private int classifyWindowEvent(final WindowEvent event) {
        final int id = event.getID();
        if (id == WindowEvent.WINDOW_OPENED) {
            final Window window = event.getWindow();
            if (window != null && !PaletteComponentFinder.isVisibleCubismWindow(window)) {
                return 0;
            }
            final int discoveryKinds = unboundRequestedKindsMask();
            return discoveryKinds == 0 ? 0 : packDemand(discoveryKinds, discoveryKinds);
        }
        if (id == WindowEvent.WINDOW_CLOSED) {
            final int boundKinds = boundKindsMask();
            return boundKinds == 0 ? 0 : packDemand(boundKinds, 0);
        }
        return 0;
    }

    private int classifyContainerEvent(final ContainerEvent event, final boolean recordCandidates) {
        final Container container = event.getContainer();
        if (container == null) {
            return 0;
        }
        final Component child = event.getChild();
        if (child != null && isTransientUiComponent(child)) {
            return 0;
        }
        if (container instanceof JLayeredPane layeredPane
                && child != null
                && layeredPane.getLayer(child) >= JLayeredPane.POPUP_LAYER) {
            return 0;
        }
        Window window = null;
        for (Component current = container; current != null; current = current.getParent()) {
            if (isTransientUiAncestor(current)) {
                return 0;
            }
            if (current instanceof Window ancestorWindow) {
                window = ancestorWindow;
                break;
            }
        }
        if (window != null) {
            if (!PaletteComponentFinder.isVisibleCubismWindow(window)) {
                return 0;
            }
        } else if (controllerResolver == null) {
            return 0;
        }

        int affectedBoundMask = 0;
        boolean insideBoundPalette = false;
        for (PaletteKind kind : PaletteKind.values()) {
            final PaletteFilterState state = states.get(kind);
            if (state.controller == null || state.root == null) {
                continue;
            }
            if (isInsideBoundPalette(container, state)) {
                insideBoundPalette = true;
                if (affectsPaletteStructure(child, state) || affectsParameterRowFiltering(child, state)) {
                    affectedBoundMask |= kindBit(kind);
                }
            } else if (affectsPaletteStructure(child, state) || affectsParameterRowFiltering(child, state)) {
                affectedBoundMask |= kindBit(kind);
            }
        }
        if (insideBoundPalette) {
            return affectedBoundMask == 0 ? 0 : packDemand(affectedBoundMask, affectedBoundMask);
        }
        if (event.getID() == ContainerEvent.COMPONENT_ADDED) {
            final int matchedLocalMask = matchUnboundSubtree(child, unboundRequestedKindsMask(), recordCandidates);
            final int dirty = affectedBoundMask | matchedLocalMask;
            return dirty == 0 ? 0 : packDemand(dirty, affectedBoundMask, matchedLocalMask);
        }
        if (event.getID() == ContainerEvent.COMPONENT_REMOVED) {
            return affectedBoundMask == 0 ? 0 : packDemand(affectedBoundMask, 0);
        }
        return 0;
    }

    private int matchUnboundSubtree(final Component child, final int unboundMask, final boolean recordCandidates) {
        if (child == null || unboundMask == 0) {
            return 0;
        }
        int matchedMask = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final int bit = kindBit(kind);
            if ((unboundMask & bit) == 0) {
                continue;
            }
            final Object candidate = findLocalPaletteCandidate(child, kind);
            if (candidate != null) {
                if (recordCandidates) {
                    localDiscoveryCandidates[kind.ordinal()] = candidate;
                }
                matchedMask |= bit;
            }
        }
        return matchedMask;
    }

    private Object findLocalPaletteCandidate(final Component child, final PaletteKind kind) {
        return switch (kind) {
            case SCENE -> {
                final JTable table = PaletteComponentFinder.findRememberedSceneTable(child);
                yield table != null ? table : PaletteComponentFinder.findPaletteRoot(child, PaletteKind.SCENE, null);
            }
            case DEFORMER -> {
                final JTable table =
                        PaletteComponentFinder.findTreeTable(child, CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX);
                yield table != null ? table : PaletteComponentFinder.findPaletteRoot(child, PaletteKind.DEFORMER, null);
            }
            case LOG -> {
                final JTextPane pane = LogPaletteHostStructure.findLogTextPane(child);
                if (pane != null) {
                    yield pane;
                }
                if (controllerResolver != null) {
                    final JTextPane detachedPane = PaletteComponentFinder.findTextPane(child);
                    if (detachedPane != null) {
                        yield detachedPane;
                    }
                }
                yield PaletteComponentFinder.findPaletteRoot(child, PaletteKind.LOG, null);
            }
            case PARAMETER -> {
                final Object root = PaletteComponentFinder.findPaletteRoot(child, PaletteKind.PARAMETER, null);
                if (root != null) {
                    yield root;
                }
                final dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator source = parameterRows;
                if (source != null) {
                    for (dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator.ParameterControlBinding
                            binding : source.parameterControlBindings()) {
                        if (isSameOrDescendant(binding.label(), child)) {
                            final JComponent paramRoot = PaletteComponentFinder.parameterRowsRoot(source);
                            if (paramRoot != null) {
                                yield paramRoot;
                            }
                        }
                    }
                }
                if (PaletteComponentFinder.findParameterToolbarInSubtree(child, 3) != null) {
                    final JComponent paramRoot = PaletteParameterRows.findParameterRowsRoot(this);
                    if (paramRoot != null) {
                        yield paramRoot;
                    }
                    if (controllerResolver != null) {
                        yield child;
                    }
                }
                yield null;
            }
        };
    }

    private int classifyHierarchyEvent(final HierarchyEvent event) {
        if (!(event.getSource() instanceof Component source) || isTransientUiComponent(source)) {
            return 0;
        }
        int affectedMask = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final PaletteFilterState state = states.get(kind);
            final JComponent root = state.root;
            if (root == null) {
                continue;
            }
            if (root == source || SwingUtilities.isDescendingFrom(root, source)) {
                affectedMask |= kindBit(kind);
            } else if (SwingUtilities.isDescendingFrom(source, root)
                    && (affectsPaletteStructure(source, state) || affectsParameterRowFiltering(source, state))) {
                affectedMask |= kindBit(kind);
            }
        }
        return affectedMask == 0 ? 0 : packDemand(affectedMask, 0);
    }

    private static boolean isTransientUiComponent(final Component component) {
        return component instanceof JToolTip
                || component instanceof JPopupMenu
                || component instanceof CellRendererPane
                || component instanceof ComboPopup;
    }

    private static boolean isTransientUiAncestor(final Component component) {
        return isTransientUiComponent(component) || component instanceof JComboBox<?> || component instanceof JTable;
    }

    private static boolean isInsideBoundPalette(final Container container, final PaletteFilterState state) {
        return isSameOrDescendant(container, state.root)
                || isSameOrDescendant(container, state.toolbar)
                || (state.toolbarPlacement != null && isSameOrDescendant(container, state.toolbarPlacement.wrapper))
                || isSameOrDescendant(container, state.wrapper)
                || isSameOrDescendant(container, state.scrollShell)
                || isSameOrDescendant(container, state.toolbarPanel);
    }

    private static boolean affectsPaletteStructure(final Component child, final PaletteFilterState state) {
        if (child == null) {
            return false;
        }
        if (matchesOrContains(child, state.root)
                || matchesOrContains(child, state.toolbar)
                || matchesOrContains(child, state.table)
                || matchesOrContains(child, state.sourceTextPane)
                || matchesOrContains(child, state.scrollShell)
                || matchesOrContains(child, state.wrapper)
                || matchesOrContains(child, state.toolbarPanel)
                || (state.filterBox != null && matchesOrContains(child, state.filterBox.panel))
                || (state.toolbarPlacement != null && matchesOrContains(child, state.toolbarPlacement.wrapper))) {
            return true;
        }
        for (JButton button : state.toolbarButtons.values()) {
            if (matchesOrContains(child, button)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a component mutation can stale the active parameter keyword filter.
     *
     * <p>The check stays inactive while no keyword is set so native palette visibility changes keep
     * their own behavior. Removed rows still count by identity after detachment.</p>
     */
    private static boolean affectsParameterRowFiltering(final Component changed, final PaletteFilterState state) {
        if (changed == null
                || state.kind != PaletteKind.PARAMETER
                || state.filterText.isEmpty()
                || state.root == null) {
            return false;
        }
        for (ParameterFilterRow row : state.rows) {
            if (row.component() == changed) {
                return true;
            }
        }
        if (!SwingUtilities.isDescendingFrom(changed, state.root)) {
            return false;
        }
        for (Component current = changed; current != null && current != state.root; current = current.getParent()) {
            if (isParameterRowComponent(current)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isParameterRowComponent(final Component component) {
        final String className = component.getClass().getName();
        return className.equals(CubismPaletteHostProfile.PARAMETER_ROW_CLASS)
                || className.equals(CubismPaletteHostProfile.PARAMETER_FOLDER_CLASS);
    }

    private static boolean isSameOrDescendant(final Component candidate, final Component ancestor) {
        return ancestor != null && (candidate == ancestor || SwingUtilities.isDescendingFrom(candidate, ancestor));
    }

    private static boolean matchesOrContains(final Component changed, final Component target) {
        return target != null && (changed == target || SwingUtilities.isDescendingFrom(target, changed));
    }

    private static int kindBit(final PaletteKind kind) {
        return 1 << kind.ordinal();
    }

    private static int packDemand(final int dirty, final int discovery) {
        return packDemand(dirty, discovery, 0);
    }

    private static int packDemand(final int dirty, final int windowDiscovery, final int localDiscovery) {
        return (dirty & ALL_KINDS_MASK)
                | ((windowDiscovery & ALL_KINDS_MASK) << DISCOVERY_SHIFT)
                | ((localDiscovery & ALL_KINDS_MASK) << LOCAL_DISCOVERY_SHIFT);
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

    private int boundKindsMask() {
        int mask = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final PaletteFilterState state = states.get(kind);
            if (state.controller != null || state.root != null) {
                mask |= kindBit(kind);
            }
        }
        return mask;
    }

    private int unboundRequestedKindsMask() {
        int mask = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final PaletteFilterState state = states.get(kind);
            if (state.controller != null && state.attached) {
                continue;
            }
            if (hasAnyContribution(kind)) {
                mask |= kindBit(kind);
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
            mask |= kindBit(paletteKind(contribution.paletteId()));
        }
        return mask;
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
            if ((affected & kindBit(kind)) != 0) {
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
            if ((affected & kindBit(kind)) != 0) {
                bumpContributionVersion(kind);
            }
        }
        recordDemand(affected, affected);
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
        int affected = 0;
        for (PaletteKind kind : PaletteKind.values()) {
            final List<PaletteToolbarHostOperations.ButtonContribution> updated = List.copyOf(next.get(kind));
            final List<PaletteToolbarHostOperations.ButtonContribution> previous =
                    toolbarContributions.put(kind, updated);
            if (!Objects.equals(previous, updated)) {
                bumpContributionVersion(kind);
                affected |= kindBit(kind);
            } else if (!updated.isEmpty() && !states.get(kind).attached) {
                affected |= kindBit(kind);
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
                affected |= kindBit(kind);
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
            final int bit = kindBit(kind);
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
                    detach(state);
                }
                continue;
            }
            final long currentVersion = contributionVersion(kind);
            if (state.controller != null
                    && state.attached
                    && state.appliedContributionVersion == currentVersion
                    && bindingIsCurrent(state)) {
                if (kindDirty && filter != null && state.kind == PaletteKind.PARAMETER && !state.filterText.isEmpty()) {
                    PaletteParameterRows.refreshAndApplyParameterFilter(this, state, state.filterText);
                }
                continue;
            }
            if (!attach(state, filter, currentVersion, allowWindowDiscovery, allowLocalDiscovery, localCandidate)) {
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
            java.util.Arrays.fill(localDiscoveryCandidates, null);
            for (PaletteKind kind : PaletteKind.values()) {
                detach(states.get(kind));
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

    // ------------------------------------------------------------------ attach

    private boolean attach(
            final PaletteFilterState state,
            final PaletteFilterRegistry.PaletteFilterContribution contribution,
            final long contributionVersion,
            final boolean allowWindowDiscovery,
            final boolean allowLocalDiscovery,
            final Object localCandidate) {
        if (!bindingIsCurrent(state)) {
            resetBinding(state, true);
        }
        if (state.controller == null) {
            if (!allowWindowDiscovery && !allowLocalDiscovery) {
                return false;
            }
            final Object resolved;
            if (controllerResolver != null) {
                resolved = controllerResolver.resolve(state.kind);
            } else if (localCandidate != null) {
                resolved = localCandidate;
            } else {
                resolved = resolvePaletteController(state.kind, allowWindowDiscovery);
            }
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
        attachCounts[state.kind.ordinal()]++;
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
        } else {
            state.attached = true;
            state.appliedContributionVersion = contributionVersion;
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
        final Container toolbar = state.toolbar;
        if (toolbar != null && (!toolbar.isDisplayable() || !PaletteComponentFinder.isInVisibleCubismWindow(toolbar))) {
            return false;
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
        for (JButton button : state.toolbarButtons.values()) {
            if (button.getParent() == null) {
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
        // Advance generation first so any queued coalesced tree-filter EDT callback becomes a no-op
        // and cannot re-install a FilteredTreeModel onto a detached or re-bound JTree.
        state.treeFilterGeneration++;
        state.treeFilterScheduled = false;
        if (state.filteredTreeModel != null) {
            if (state.tree != null && state.treeModel != null && state.tree.getModel() == state.filteredTreeModel) {
                state.tree.setModel(state.treeModel);
                PaletteComponentFinder.refreshTableModel(state.table);
            }
            state.filteredTreeModel.dispose();
            state.filteredTreeModel = null;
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
        state.unfilteredExpandedPaths = List.of();
        state.tableModel = null;
        state.rows = List.of();
        state.parameterFilterStamp = null;
        state.originalRowVisibility.clear();
        state.lastKeyword = "";
        PaletteLogFilter.resetLogSyncState(state);
        state.filterText = filterText;
        state.attached = false;
        state.appliedContributionVersion = -1L;
    }

    // ------------------------------------------------------- palette resolution

    /**
     * Resolves the palette root per kind using 5.3.02 structural anchors rather
     * than a uniform class-name substring scan.
     */
    private Object resolvePaletteController(final PaletteKind kind, final boolean allowFallbackScan) {
        if (kind == PaletteKind.PARAMETER) {
            final JComponent root = PaletteParameterRows.findParameterRowsRoot(PaletteFilterHostOperations.this);
            if (root != null) {
                return root;
            }
        }
        if (!allowFallbackScan) {
            return null;
        }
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
                // Already attempted above without scanning Window.getWindows().
            }
            case LOG -> {
                final JTextPane pane = LogPaletteHostStructure.findLogTextPane();
                if (pane != null) {
                    return pane;
                }
            }
        }
        // Fallback: class-path hint scan (kept for unknown shapes; fails closed otherwise).
        windowFallbackScans++;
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
            PaletteToolbarSupport.ensureFilterBox(
                    PaletteFilterHostOperations.this, state, toolbar, contribution, text -> {
                        if (applyingViewState) return;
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
            PaletteToolbarSupport.ensureFilterBox(
                    PaletteFilterHostOperations.this, state, toolbar, contribution, text -> {
                        if (applyingViewState) return;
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
            if (!PaletteParameterRows.captureRows(PaletteFilterHostOperations.this, state, component)) {
                lastAttachStatus.put(
                        state.kind,
                        "parameter-rows-not-found root=" + component.getClass().getName());
                return false;
            }
            final Container filterAnchor = PaletteComponentFinder.findParameterFilterAnchor(component, toolbar);
            PaletteToolbarSupport.ensureFilterBox(
                    PaletteFilterHostOperations.this, state, filterAnchor, contribution, text -> {
                        if (applyingViewState) return;
                        PaletteParameterRows.refreshAndApplyParameterFilter(
                                PaletteFilterHostOperations.this, state, text);
                    });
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
            final Class<?> owner = HostClassCache.load(appearance.hostClassLoader(), profile.ownerBinaryName(), false);
            final Method accessor = HostHandleBinder.declaredMethodMember(owner, profile.accessorName());
            if (accessor.getParameterCount() != 0
                    || accessor.getReturnType() != Object.class
                    || !accessor.getDeclaringClass().equals(owner)) {
                return false;
            }
            // HostHandleBinder.declaredMethod already opened reflective access; reaching here
            // confirms the no-arg instance accessor is resolvable and accessible.
            return true;
        } catch (ClassNotFoundException
                | NoSuchMethodException
                | InaccessibleObjectException
                | LinkageError
                | SecurityException unavailable) {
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
        SwingUtilities.invokeLater(runnable);
    }
}

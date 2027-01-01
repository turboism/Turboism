package dev.turboism.ui.table;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.profile.CubismSceneTableProfile;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentEvent;
import java.awt.event.ContainerEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.CellRendererPane;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import javax.swing.event.MouseInputAdapter;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.JTableHeader;

/** Runtime Scene table bridge with attested, fail-closed host member binding. */
public final class SceneTableHostOperations
        implements RuntimeSceneTableService.Host, dev.turboism.ui.filter.PaletteFilterHostOperations.SceneFilterSink {

    private static final int DRAG_THRESHOLD_PX = 4;
    private static final int SCENE_COLUMN_COUNT = 3;
    private static final java.util.regex.Pattern UUID_PATTERN =
            java.util.regex.Pattern.compile("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final String PALETTE_PROPERTY = "dev.turboism.scenePalette";
    static final String VIEW_ONLY_MODE_PROPERTY = "dev.turboism.sceneTable.viewOnlyMode";
    static final String VIEW_ONLY_REASON_PROPERTY = "dev.turboism.sceneTable.viewOnlyReason";
    private static final String UNDO_LABEL_REORDER_SCENES = "Reorder Scenes";
    private static final String DISCOVERY_EVENT_OWNER_ID = "turboism.runtime.scene-table-discovery";

    private final RuntimeSceneTableService service;
    private final ProfileLoader profileLoader;
    private final PaletteLocator paletteLocator;
    private final AuthoritativeReorderCommitter reorderCommitter;
    private final AtomicLong connectionToken = new AtomicLong();
    private volatile State state = State.DISCONNECTED;
    private volatile String filterText = "";
    private volatile List<Object> currentOrder;
    private volatile Object currentOrderContent;
    private volatile String currentOrderFile;
    private volatile Object palette;
    private SceneTableHostProfile.Bound bindings;
    private JTable table;
    private MouseInputAdapter headerClickListener;
    private MouseInputAdapter rowDragListener;
    private SceneTableDragSupport.DragOverlay dragOverlay;
    private ViewOnlyOverlay viewOnlyOverlay;
    private String originalTableToolTip;
    private String originalHeaderToolTip;
    private boolean toolTipsCaptured;
    private final List<MouseListener> nativeMouseListeners = new ArrayList<>();
    private final List<MouseMotionListener> nativeMotionListeners = new ArrayList<>();
    private final Map<Integer, Object> originalHeaders = new LinkedHashMap<>();
    private boolean manualReordering;
    private boolean detaching;
    private AWTEventListener discoveryListener;
    private boolean pendingDiscoveryCheck;
    private boolean pendingWindowDiscovery;
    private final Set<Component> pendingDiscoveryCandidates = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Creates a new {@code SceneTableHostOperations} instance. */
    public SceneTableHostOperations() {
        this(
                SceneTableHostProfile::bindArtifact,
                SceneTableHostOperations::resolvePalette,
                NativeSceneReorderCommitter.INSTANCE);
    }

    SceneTableHostOperations(final ProfileLoader profileLoader, final PaletteLocator paletteLocator) {
        this(profileLoader, paletteLocator, NativeSceneReorderCommitter.INSTANCE);
    }

    SceneTableHostOperations(
            final ProfileLoader profileLoader,
            final PaletteLocator paletteLocator,
            final AuthoritativeReorderCommitter reorderCommitter) {
        this.profileLoader = Objects.requireNonNull(profileLoader, "profileLoader");
        this.paletteLocator = Objects.requireNonNull(paletteLocator, "paletteLocator");
        this.reorderCommitter = Objects.requireNonNull(reorderCommitter, "reorderCommitter");
        service = new RuntimeSceneTableService(this);
    }
    /**
     * Returns the runtime Scene-table service this host operations object backs.
     *
     * @return the service
     */
    public RuntimeSceneTableService service() {
        return service;
    }

    /**
     * Returns the current bridge connection state.
     *
     * @return the state
     */
    public State state() {
        return state;
    }

    @Override
    public boolean available() {
        return state() == State.CONNECTED;
    }

    /**
     * Verifies and pre-binds the actual host contract before Scene palette discovery starts.
     * Unsupported artifacts and artifact-read or member-binding failures never enter polling.
     *
     * @param verifiedArtifact the verified artifact
     * @param hostClassLoader the host class loader
     * @return the connect
     */
    public State connect(final Path verifiedArtifact, final ClassLoader hostClassLoader) {
        Objects.requireNonNull(verifiedArtifact, "verifiedArtifact");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final long token = connectionToken.incrementAndGet();
        final Optional<SceneTableHostProfile.Bound> admitted;
        try {
            admitted = profileLoader.load(verifiedArtifact, hostClassLoader);
        } catch (Exception | LinkageError failure) {
            if (token == connectionToken.get()) state = State.FAILED;
            detachForToken(token);
            return state;
        }
        if (admitted.isEmpty()) {
            if (token == connectionToken.get()) state = State.UNSUPPORTED;
            detachForToken(token);
            return state;
        }
        final SceneTableHostProfile.Bound bound = admitted.orElseThrow();
        if (token != connectionToken.get()) return state;
        state = State.CONNECTING;
        onEdt(() -> {
            if (token != connectionToken.get()) return;
            detachCurrent();
            bindings = bound;
            installDiscoveryListener(bound, token);
            attemptImmediateAttach(bound, token);
        });
        return state;
    }

    private void detachForToken(final long token) {
        onEdt(() -> {
            if (token == connectionToken.get()) detachCurrent();
        });
    }

    private void attemptImmediateAttach(final SceneTableHostProfile.Bound bound, final long token) {
        if (token != connectionToken.get() || state != State.CONNECTING) return;
        final Object nativePalette;
        try {
            nativePalette = paletteLocator.resolve(bound);
        } catch (RuntimeException | LinkageError failure) {
            failConnection(token);
            return;
        }
        if (nativePalette != null) {
            try {
                if (attachNow(nativePalette, bound)) {
                    removeDiscoveryListener();
                    if (token == connectionToken.get()) state = State.CONNECTED;
                }
            } catch (RuntimeException | LinkageError failure) {
                failConnection(token);
            }
        }
    }

    /**
     * Subscribes to document-lifecycle transitions so opening or switching to an Animation
     * document triggers one bounded window-level Scene palette lookup when still connecting.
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
        if (event == null || !event.succeeded()) return;
        final ProjectDocumentLifecycleEvent.Operation op = event.operation();
        if (op != ProjectDocumentLifecycleEvent.Operation.OPEN
                && op != ProjectDocumentLifecycleEvent.Operation.CREATE
                && op != ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE) {
            return;
        }
        if (event.kind().orElse(null) != DocumentKind.ANIMATION_SCENE) {
            return;
        }
        triggerWindowDiscovery();
    }

    /** Schedules one coalesced full-window Scene palette lookup when currently {@link State#CONNECTING}. */
    public void triggerWindowDiscovery() {
        final long token = connectionToken.get();
        if (state != State.CONNECTING) return;
        onEdt(() -> {
            if (token != connectionToken.get() || state != State.CONNECTING) return;
            final SceneTableHostProfile.Bound bound = bindings;
            if (bound == null) return;
            pendingWindowDiscovery = true;
            scheduleDiscoveryDrain(bound, token);
        });
    }

    private void installDiscoveryListener(final SceneTableHostProfile.Bound bound, final long token) {
        removeDiscoveryListener();
        final AWTEventListener listener = event -> {
            if (token != connectionToken.get() || state != State.CONNECTING) return;
            final int id = event.getID();
            if (id == WindowEvent.WINDOW_OPENED) {
                if (event instanceof WindowEvent windowEvent) {
                    final Window window = windowEvent.getWindow();
                    if (window != null && window.getType() == Window.Type.POPUP) return;
                    if (window != null) pendingDiscoveryCandidates.add(window);
                } else if (event.getSource() instanceof Component component) {
                    pendingDiscoveryCandidates.add(component);
                }
                pendingWindowDiscovery = true;
                scheduleDiscoveryDrain(bound, token);
                return;
            }
            final Component candidate =
                    switch (id) {
                        case ContainerEvent.COMPONENT_ADDED ->
                            event instanceof ContainerEvent ce ? ce.getChild() : null;
                        case ComponentEvent.COMPONENT_SHOWN -> event.getSource() instanceof Component c ? c : null;
                        default -> null;
                    };
            if (candidate == null || isTransientUiComponent(candidate)) return;
            if (!candidate.isShowing() && !(candidate instanceof JTable)) return;
            pendingDiscoveryCandidates.add(candidate);
            scheduleDiscoveryDrain(bound, token);
        };
        try {
            Toolkit.getDefaultToolkit()
                    .addAWTEventListener(
                            listener,
                            AWTEvent.COMPONENT_EVENT_MASK | AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
            discoveryListener = listener;
        } catch (RuntimeException ignored) {
            // Headless environments without a functional toolkit rely on immediate lookup.
        }
    }

    private void scheduleDiscoveryDrain(final SceneTableHostProfile.Bound bound, final long token) {
        if (pendingDiscoveryCheck) return;
        pendingDiscoveryCheck = true;
        onEdt(() -> {
            pendingDiscoveryCheck = false;
            final List<Component> candidates =
                    pendingDiscoveryCandidates.isEmpty() ? List.of() : new ArrayList<>(pendingDiscoveryCandidates);
            pendingDiscoveryCandidates.clear();
            final boolean allowWindowFallback = pendingWindowDiscovery;
            pendingWindowDiscovery = false;
            if (token != connectionToken.get() || state != State.CONNECTING) return;
            Object found = null;
            for (Component candidate : candidates) {
                found = findScenePalette(candidate, bound);
                if (found != null) break;
            }
            if (found == null && allowWindowFallback) {
                try {
                    found = paletteLocator.resolve(bound);
                } catch (RuntimeException | LinkageError failure) {
                    failConnection(token);
                    return;
                }
            }
            if (found != null) {
                try {
                    if (attachNow(found, bound)) {
                        removeDiscoveryListener();
                        if (token == connectionToken.get()) state = State.CONNECTED;
                    }
                } catch (RuntimeException | LinkageError failure) {
                    failConnection(token);
                }
            }
        });
    }

    private static boolean isTransientUiComponent(final Component component) {
        return component instanceof JToolTip
                || component instanceof JPopupMenu
                || component instanceof CellRendererPane
                || component instanceof ComboPopup;
    }

    private void removeDiscoveryListener() {
        final AWTEventListener listener = discoveryListener;
        discoveryListener = null;
        pendingDiscoveryCheck = false;
        pendingWindowDiscovery = false;
        pendingDiscoveryCandidates.clear();
        if (listener == null) return;
        try {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
        } catch (RuntimeException ignored) {
            // Toolkit teardown may occur during JVM shutdown.
        }
    }

    private void failConnection(final long token) {
        if (token != connectionToken.get()) return;
        state = State.FAILED;
        detachCurrent();
    }

    private static Object resolvePalette(final SceneTableHostProfile.Bound bound) {
        for (Window window : Window.getWindows()) {
            // A window that is not showing cannot display a palette; skipping it
            // prunes the host's many cached hidden dialogs from the idle poll.
            if (!window.isShowing()) continue;
            final Object palette = findScenePalette(window, bound);
            if (palette != null) return palette;
        }
        return null;
    }

    private static Object findScenePalette(final Component component, final SceneTableHostProfile.Bound bound) {
        if (component instanceof JTable table) {
            final Object remembered = table.getClientProperty(PALETTE_PROPERTY);
            if (remembered instanceof java.lang.ref.WeakReference<?> reference) {
                final Object value = reference.get();
                if (bound.isController(value)) return value;
            }
            for (MouseListener listener : table.getMouseListeners()) {
                if (bound.isNativeSceneRowListener(listener)) {
                    final Object value = bound.listenerPalette(listener);
                    if (bound.isController(value)) return value;
                }
            }
        }
        if (component instanceof Container container && component.isVisible()) {
            for (Component child : container.getComponents()) {
                final Object palette = findScenePalette(child, bound);
                if (palette != null) return palette;
            }
        }
        return null;
    }

    @Override
    public void setSceneFilter(final String keyword) {
        onEdt(() -> {
            final String normalized = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
            if (normalized.equals(filterText)) return;
            filterText = normalized;
            reconcileRowListeners();
            updateViewOnlyIndicator();
            applyViewState();
        });
    }

    private void applyViewState() {
        final JTable currentTable = table;
        final List<Object> rows = tableData();
        if (palette == null || currentTable == null || rows == null) return;
        final List<Object> visible = visibleDocuments();
        final List<Object> projected = projectTableRows(visible);
        if (rows.equals(projected)) return;
        final Object selectedDocument = selectedDocumentForRestore(currentTable);
        rows.clear();
        rows.addAll(projected);
        fireTableChanged(currentTable);
        restoreSelectedDocument(currentTable, visible, selectedDocument);
    }

    private boolean matchesSceneFilter(final Object document, final String keyword) {
        if (keyword == null || keyword.isEmpty()) return true;
        final SceneProjection projection = project(document);
        final String haystack =
                (projection.name() + "\n" + projection.duration() + "\n" + projection.tag()).toLowerCase(Locale.ROOT);
        return haystack.contains(keyword);
    }

    /** Invalidates pending retries and symmetrically restores all host-owned table state. */
    public void disconnect() {
        final long token = connectionToken.incrementAndGet();
        state = State.DISCONNECTED;
        onEdt(() -> {
            if (token == connectionToken.get()) detachCurrent();
        });
    }

    /**
     * Attaches an already-resolved palette only after a verified profile has been admitted.
     *
     * @param nativePalette the native palette
     */
    public void attach(final Object nativePalette) {
        if (nativePalette == null) return;
        final long token = connectionToken.get();
        onEdt(() -> {
            if (token != connectionToken.get()) return;
            final SceneTableHostProfile.Bound bound = bindings;
            if (bound == null) return;
            try {
                if (attachNow(nativePalette, bound)) {
                    removeDiscoveryListener();
                    state = State.CONNECTED;
                }
            } catch (RuntimeException | LinkageError failure) {
                state = State.FAILED;
                detachCurrent();
            }
        });
    }

    private boolean attachNow(final Object nativePalette, final SceneTableHostProfile.Bound bound) {
        if (!SwingUtilities.isEventDispatchThread() || !bound.isController(nativePalette)) return false;
        final Object wrapper = bound.controllerTable(nativePalette);
        final Object swingTable = wrapper == null ? null : bound.tableSwing(wrapper);
        final JTable resolvedTable = swingTable instanceof JTable value ? value : null;
        final Object data = bound.controllerTableData(nativePalette);
        if (resolvedTable == null || !(data instanceof List<?>)) return false;

        detachCurrent();
        bindings = bound;
        palette = nativePalette;
        table = resolvedTable;
        clearViewOrder();
        table.putClientProperty(PALETTE_PROPERTY, new java.lang.ref.WeakReference<>(nativePalette));
        ensureHeaderClickHandler();
        reconcileRowListeners();
        updateViewOnlyIndicator();
        applyViewState();
        service.publishSnapshot(snapshot(effectiveDocuments()));
        return true;
    }

    @Override
    public void setHeader(final String columnId, final String label) {
        final long token = connectionToken.get();
        onEdt(() -> {
            if (token != connectionToken.get()) return;
            final int column = columnIndex(columnId);
            if (table == null || column < 0 || column >= table.getColumnModel().getColumnCount()) return;
            originalHeaders.putIfAbsent(
                    column, table.getColumnModel().getColumn(column).getHeaderValue());
            table.getColumnModel().getColumn(column).setHeaderValue(label);
            if (table.getTableHeader() != null) table.getTableHeader().repaint();
        });
    }

    @Override
    public void setItemPosition(final String itemId, final int position) {
        final long token = connectionToken.get();
        onEdt(() -> {
            if (token != connectionToken.get()) return;
            final List<String> order = effectiveDocuments().stream()
                    .map(this::id)
                    .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            final int source = order.indexOf(itemId);
            if (source < 0 || position < 0 || position >= order.size() || source == position) return;
            order.add(position, order.remove(source));
            applyOrder(order);
        });
    }

    @Override
    public void setItemOrder(final List<String> itemIds) {
        final List<String> requested = List.copyOf(itemIds);
        final long token = connectionToken.get();
        onEdt(() -> {
            if (token == connectionToken.get()) applyOrder(requested);
        });
    }

    @Override
    public void setManualReordering(final boolean enabled) {
        final long token = connectionToken.get();
        onEdt(() -> {
            if (token != connectionToken.get()) return;
            if (enabled == manualReordering) return;
            manualReordering = enabled;
            if (!enabled) clearViewOrder();
            reconcileRowListeners();
            updateViewOnlyIndicator();
            if (!enabled) applyViewState();
        });
    }

    private void applyOrder(final List<String> itemIds) {
        if (palette == null || table == null || bindings == null) return;
        if (itemIds.isEmpty()) {
            clearViewOrder();
            applyViewState();
            return;
        }
        final List<Object> authoritative = authoritativeDocuments();
        final Map<String, Object> documents = new LinkedHashMap<>();
        for (Object document : authoritative) documents.put(id(document), document);
        final List<Object> ordered = new ArrayList<>();
        for (String itemId : itemIds) {
            final Object document = documents.remove(itemId);
            if (document != null) ordered.add(document);
        }
        ordered.addAll(documents.values());
        if (ordered.size() != authoritative.size()) return;
        setViewOrder(ordered);
        applyViewState();
    }

    private boolean needsMappedRowListener() {
        return manualReordering || currentOrder != null || !filterText.isEmpty();
    }

    /**
     * Restores Cubism's native row listener only when the visible row order still maps 1:1 onto
     * the authoritative order. Sorting, filtering, and manual (view-only) order all diverge from
     * that mapping, so those modes keep the mapped listener that translates view rows back to
     * authoritative rows. The mapped listener still only permits dragging when manual reordering
     * is enabled; sort/filter modes use it solely for correct selection and double-click mapping.
     */
    private void reconcileRowListeners() {
        if (detaching || table == null || bindings == null) return;
        if (needsMappedRowListener()) {
            captureAndRemoveNativeRowListeners();
            installRowDragListener();
        } else {
            removeDragListener();
            restoreNativeRowListeners();
        }
    }

    private void installRowDragListener() {
        if (rowDragListener != null) return;
        dragOverlay = new SceneTableDragSupport.DragOverlay(table);
        dragOverlay.attach();
        rowDragListener = new MouseInputAdapter() {
            private int pressedRow = -1;
            private Point pressedPoint;
            private boolean dragging;

            @Override
            public void mousePressed(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                pressedRow = table.rowAtPoint(event.getPoint());
                pressedPoint = event.getPoint();
                dragging = false;
                if (pressedRow >= 0) event.consume();
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                if (pressedRow < 0 || !canDragReorder()) return;
                if (!dragging && pressedPoint != null && pressedPoint.distance(event.getPoint()) >= DRAG_THRESHOLD_PX) {
                    dragging = true;
                    dragOverlay.startDrag(pressedRow, pressedPoint);
                }
                if (!dragging) return;
                dragOverlay.updateDrag(event.getPoint());
                event.consume();
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                final int releasedRow = dragging ? dragOverlay.targetRow() : table.rowAtPoint(event.getPoint());
                if (dragging) dragOverlay.finish();
                if (SwingUtilities.isLeftMouseButton(event) && releasedRow >= 0) {
                    if (dragging && canDragReorder()) moveScene(pressedRow, releasedRow);
                    else openSceneAtRow(releasedRow);
                    event.consume();
                }
                reset();
            }

            private void reset() {
                pressedRow = -1;
                pressedPoint = null;
                dragging = false;
            }
        };
        table.addMouseListener(rowDragListener);
        table.addMouseMotionListener(rowDragListener);
    }

    private void captureAndRemoveNativeRowListeners() {
        for (MouseListener listener : table.getMouseListeners()) {
            if (bindings.isNativeSceneRowListener(listener)) {
                nativeMouseListeners.add(listener);
                table.removeMouseListener(listener);
            }
        }
        for (MouseMotionListener listener : table.getMouseMotionListeners()) {
            if (bindings.isNativeSceneRowListener(listener)) {
                nativeMotionListeners.add(listener);
                table.removeMouseMotionListener(listener);
            }
        }
    }

    private void restoreNativeRowListeners() {
        if (table == null) return;
        for (MouseListener listener : nativeMouseListeners) {
            if (countIdentity(table.getMouseListeners(), listener)
                    < countIdentity(nativeMouseListeners.toArray(), listener)) {
                table.addMouseListener(listener);
            }
        }
        for (MouseMotionListener listener : nativeMotionListeners) {
            if (countIdentity(table.getMouseMotionListeners(), listener)
                    < countIdentity(nativeMotionListeners.toArray(), listener)) {
                table.addMouseMotionListener(listener);
            }
        }
        nativeMouseListeners.clear();
        nativeMotionListeners.clear();
    }

    private void removeDragListener() {
        if (table != null && rowDragListener != null) {
            table.removeMouseListener(rowDragListener);
            table.removeMouseMotionListener(rowDragListener);
        }
        rowDragListener = null;
        if (dragOverlay != null) dragOverlay.detach();
        dragOverlay = null;
    }

    private boolean canDragReorder() {
        return manualReordering && currentOrder == null;
    }

    boolean isViewOnlyMode() {
        return currentOrder != null || !filterText.isEmpty();
    }

    String viewOnlyReason() {
        final boolean sorted = currentOrder != null;
        final boolean filtered = !filterText.isEmpty();
        if (sorted && filtered) return "sort+filter";
        if (sorted) return "sort";
        if (filtered) return "filter";
        return "";
    }

    boolean moveScene(final int sourceRow, final int targetRow) {
        if (!canDragReorder()) return false;
        final List<Object> liveSceneDocs = liveAuthoritativeDocuments();
        if (liveSceneDocs == null) return false;
        final List<Object> beforeOrder = List.copyOf(liveSceneDocs);
        final List<Object> fullOrder = new ArrayList<>(beforeOrder);
        final List<Object> visible = filterVisible(fullOrder);
        if (sourceRow < 0
                || targetRow < 0
                || sourceRow >= visible.size()
                || targetRow >= visible.size()
                || sourceRow == targetRow) return false;

        final Object moving = visible.get(sourceRow);
        final Object target = visible.get(targetRow);
        fullOrder.remove(moving);
        int insertion = fullOrder.indexOf(target);
        if (insertion < 0) return false;
        if (sourceRow < targetRow) insertion++;
        fullOrder.add(insertion, moving);
        final List<Object> afterOrder = List.copyOf(fullOrder);

        final Object currentPalette = palette;
        final Object content = currentContent();
        final SceneTableHostProfile.Bound currentBindings = bindings;
        if (currentPalette == null || content == null || currentBindings == null) return false;

        final boolean committed = reorderCommitter.commit(
                currentPalette,
                content,
                liveSceneDocs,
                beforeOrder,
                afterOrder,
                currentBindings,
                this::onAuthoritativeOrderMutated);
        if (!committed) return false;

        clearViewOrder();
        applyViewState();

        final List<String> orderedIds = afterOrder.stream().map(this::id).toList();
        final SceneTableService.TableSnapshot changed = snapshot(afterOrder);
        service.publishItemOrderChanged(
                new SceneTableService.ItemOrderChanged(changed.tableId(), changed.scopeId(), orderedIds));
        service.publishSnapshot(changed);
        syncSelectedRow(targetRow);
        return true;
    }

    private void onAuthoritativeOrderMutated() {
        onEdt(() -> {
            if (detaching || palette == null || table == null || bindings == null) return;
            applyViewState();
            service.publishSnapshot(snapshot(effectiveDocuments()));
        });
    }

    private void syncSelectedRow(final int viewRow) {
        if (viewRow < 0 || table == null || viewRow >= table.getRowCount()) return;
        final List<Object> visible = visibleDocuments();
        if (viewRow >= visible.size()) return;
        final int nativeRow = indexOfIdentityOrId(authoritativeDocuments(), visible.get(viewRow));
        if (nativeRow < 0) return;
        final int selectedBefore = bindings.controllerSelectedRow(palette);
        bindings.controllerSelectRow(palette, nativeRow);
        if (bindings.controllerSelectedRow(palette) != nativeRow && selectedBefore != nativeRow) {
            bindings.controllerSelectRowFallback(palette, nativeRow);
        }
        table.getSelectionModel().setSelectionInterval(viewRow, viewRow);
        table.scrollRectToVisible(table.getCellRect(viewRow, 0, true));
        table.repaint();
    }

    private void openSceneAtRow(final int row) {
        final List<Object> visible = visibleDocuments();
        if (row < 0 || row >= visible.size()) return;
        syncSelectedRow(row);
        final Object document = visible.get(row);
        final Object completePack = bindings.controllerCompletePack(palette);
        final Object viewContext = completePack == null ? null : bindings.completePackViewContext(completePack);
        final Object currentDocument = viewContext == null ? null : bindings.viewContextDoc(viewContext);
        if (bindings.isModelingDocument(currentDocument)) {
            bindings.documentOpenScene(document);
        } else if (bindings.isSceneDocument(currentDocument)) {
            bindings.documentSwitchSceneDefault(document);
        }
        table.repaint();
    }

    private void ensureHeaderClickHandler() {
        final JTableHeader header = table.getTableHeader();
        if (header == null) return;
        headerClickListener = new MouseInputAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                final JTableHeader source = (JTableHeader) event.getSource();
                if (source.getResizingColumn() != null || source.getDraggedColumn() != null) return;
                final int viewColumn = source.columnAtPoint(event.getPoint());
                if (viewColumn >= 0 && viewColumn < 3) {
                    service.publishSnapshot(snapshot(effectiveDocuments()));
                    service.publishHeaderClick(columnId(viewColumn));
                }
            }
        };
        header.addMouseListener(headerClickListener);
    }

    private SceneTableService.TableSnapshot snapshot(final List<Object> documents) {
        final List<SceneTableService.Column> columns = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            final Object header =
                    table == null || index >= table.getColumnModel().getColumnCount()
                            ? columnId(index)
                            : table.getColumnModel().getColumn(index).getHeaderValue();
            columns.add(new SceneTableService.Column(columnId(index), String.valueOf(header)));
        }
        final List<SceneTableService.Item> items = new ArrayList<>();
        for (Object document : documents) {
            final SceneProjection projection = project(document);
            final Map<String, String> cells = new LinkedHashMap<>();
            cells.put("name", projection.name());
            cells.put("duration", projection.duration());
            cells.put("tag", projection.tag());
            items.add(new SceneTableService.Item(projection.id(), cells));
        }
        return new SceneTableService.TableSnapshot(SceneTableService.SCENE_TABLE_ID, scopeId(), columns, items);
    }

    private List<Object> projectTableRows(final List<Object> documents) {
        final List<Object> projected = new ArrayList<>(documents.size() * SCENE_COLUMN_COUNT);
        for (Object document : documents) {
            final SceneProjection projection = project(document);
            projected.add(projection.name());
            projected.add(projection.duration());
            projected.add(projection.tag());
        }
        return projected;
    }

    private Object selectedDocumentForRestore(final JTable currentTable) {
        if (currentTable.getSelectedRow() < 0 || palette == null || bindings == null) return null;
        final int nativeRow = bindings.controllerSelectedRow(palette);
        final List<Object> authoritative = authoritativeDocuments();
        return nativeRow >= 0 && nativeRow < authoritative.size() ? authoritative.get(nativeRow) : null;
    }

    private static void restoreSelectedDocument(
            final JTable currentTable, final List<Object> visible, final Object selectedDocument) {
        if (selectedDocument == null) return;
        final int viewRow = indexOfIdentityOrId(visible, selectedDocument);
        if (viewRow >= 0 && viewRow < currentTable.getRowCount()) {
            currentTable.getSelectionModel().setSelectionInterval(viewRow, viewRow);
        }
    }

    private void rewriteTableRows(final List<Object> rows, final List<Object> documents) {
        rows.clear();
        rows.addAll(projectTableRows(documents));
    }

    private static void fireTableChanged(final JTable table) {
        if (table.getModel() instanceof AbstractTableModel model) model.fireTableDataChanged();
        table.revalidate();
        table.repaint();
    }

    private List<Object> effectiveDocuments() {
        final List<Object> authoritative = authoritativeDocuments();
        if (currentOrder == null || !orderScopeMatches()) return authoritative;
        final Map<String, Object> current = new LinkedHashMap<>();
        for (Object document : authoritative) current.put(id(document), document);
        final List<Object> reconciled = new ArrayList<>();
        for (Object ordered : currentOrder) {
            final Object document = current.remove(id(ordered));
            if (document != null) reconciled.add(document);
        }
        reconciled.addAll(current.values());
        currentOrder = new ArrayList<>(reconciled);
        return reconciled;
    }

    private List<Object> visibleDocuments() {
        return filterVisible(effectiveDocuments());
    }

    private List<Object> filterVisible(final List<Object> documents) {
        final List<Object> visible = new ArrayList<>();
        for (Object document : documents) {
            if (matchesSceneFilter(document, filterText)) visible.add(document);
        }
        return visible;
    }

    private List<Object> authoritativeDocuments() {
        final List<Object> live = liveAuthoritativeDocuments();
        return live == null ? new ArrayList<>() : new ArrayList<>(live);
    }

    // instanceof List<?> verifies the host scene-docs list before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    private List<Object> liveAuthoritativeDocuments() {
        if (palette == null || bindings == null) return null;
        final Object content = bindings.controllerContent(palette);
        if (content == null) return null;
        final Object value = bindings.contentSceneDocs(content);
        return value instanceof List<?> list ? (List<Object>) list : null;
    }

    // instanceof List<?> verifies the host table-data list before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    private List<Object> tableData() {
        if (palette == null || bindings == null) return null;
        final Object value = bindings.controllerTableData(palette);
        return value instanceof List<?> list ? (List<Object>) list : null;
    }

    private void setViewOrder(final List<Object> ordered) {
        currentOrder = new ArrayList<>(ordered);
        currentOrderContent = currentContent();
        currentOrderFile = currentFileKey();
        reconcileRowListeners();
        updateViewOnlyIndicator();
    }

    private void clearViewOrder() {
        currentOrder = null;
        currentOrderContent = null;
        currentOrderFile = null;
        reconcileRowListeners();
        updateViewOnlyIndicator();
    }

    private static final String VIEW_ONLY_BADGE_SORT_KEY = "view_only.badge.sort";
    private static final String VIEW_ONLY_BADGE_FILTER_KEY = "view_only.badge.filter";
    private static final String VIEW_ONLY_BADGE_SORT_FILTER_KEY = "view_only.badge.sort_filter";
    private static final String VIEW_ONLY_TOOLTIP_KEY = "view_only.tooltip";
    private static final String VIEW_ONLY_REASON_SORT_FILTER = "sort+filter";
    private static final String VIEW_ONLY_REASON_SORT = "sort";

    private void updateViewOnlyIndicator() {
        final JTable currentTable = table;
        if (detaching || currentTable == null) return;
        final boolean viewOnly = isViewOnlyMode();
        final String reason = viewOnlyReason();
        currentTable.putClientProperty(VIEW_ONLY_MODE_PROPERTY, viewOnly ? Boolean.TRUE : null);
        currentTable.putClientProperty(VIEW_ONLY_REASON_PROPERTY, viewOnly ? reason : null);
        final JTableHeader header = currentTable.getTableHeader();
        if (!toolTipsCaptured) {
            originalTableToolTip = currentTable.getToolTipText();
            originalHeaderToolTip = header == null ? null : header.getToolTipText();
            toolTipsCaptured = true;
        }
        if (viewOnly) {
            final Locale locale = Locale.getDefault();
            final String badgeKey =
                    switch (reason) {
                        case VIEW_ONLY_REASON_SORT_FILTER -> VIEW_ONLY_BADGE_SORT_FILTER_KEY;
                        case VIEW_ONLY_REASON_SORT -> VIEW_ONLY_BADGE_SORT_KEY;
                        default -> VIEW_ONLY_BADGE_FILTER_KEY;
                    };
            final String badgeText = SceneTableText.text(locale, badgeKey);
            final String tip = SceneTableText.format(locale, VIEW_ONLY_TOOLTIP_KEY, badgeText);
            currentTable.setToolTipText(tip);
            if (header != null) header.setToolTipText(tip);
            if (viewOnlyOverlay == null) {
                viewOnlyOverlay = new ViewOnlyOverlay(currentTable);
            }
            viewOnlyOverlay.showBadge(badgeText);
        } else {
            restoreViewOnlyIndicator(currentTable);
        }
    }

    private void restoreViewOnlyIndicator(final JTable currentTable) {
        if (currentTable == null) return;
        currentTable.putClientProperty(VIEW_ONLY_MODE_PROPERTY, null);
        currentTable.putClientProperty(VIEW_ONLY_REASON_PROPERTY, null);
        if (toolTipsCaptured) {
            currentTable.setToolTipText(originalTableToolTip);
            final JTableHeader header = currentTable.getTableHeader();
            if (header != null) header.setToolTipText(originalHeaderToolTip);
        }
        if (viewOnlyOverlay != null) {
            viewOnlyOverlay.detach();
            viewOnlyOverlay = null;
        }
    }

    private boolean orderScopeMatches() {
        final Object content = currentContent();
        final String file = currentFileKey();
        if (content != currentOrderContent || !Objects.equals(file, currentOrderFile)) {
            clearViewOrder();
            return false;
        }
        return true;
    }

    private Object currentContent() {
        return palette == null || bindings == null ? null : bindings.controllerContent(palette);
    }

    private String currentFileKey() {
        final Object content = currentContent();
        if (content == null) return null;
        final Object value = bindings.contentFile(content);
        return value instanceof File file
                ? file.toPath().toAbsolutePath().normalize().toString()
                : text(value);
    }

    private String scopeId() {
        final Object content = currentContent();
        if (content == null) return "";
        final Object file = bindings.contentFile(content);
        final String source;
        if (file instanceof File value) {
            source = "file:" + value.toPath().toAbsolutePath().normalize();
        } else {
            final List<String> identifiers = new ArrayList<>();
            for (Object document : authoritativeDocuments()) identifiers.add(id(document));
            identifiers.sort(String::compareTo);
            if (identifiers.isEmpty()) return "";
            source = "scenes:" + String.join("\n", identifiers);
        }
        return Sha256.hex(source);
    }

    private String id(final Object document) {
        final Object source = bindings.documentSceneSource(document);
        return source == null ? "" : idFromSource(source);
    }

    private String idFromSource(final Object source) {
        final String value = text(bindings.sourceGuid(source)).trim();
        final java.util.regex.Matcher matcher = UUID_PATTERN.matcher(value);
        return (matcher.find() ? matcher.group() : value).toLowerCase(Locale.ROOT);
    }

    private SceneProjection project(final Object document) {
        final Object source = bindings.documentSceneSource(document);
        if (source == null) return new SceneProjection("", "", "0", "");
        final String name = text(bindings.sourceSceneName(source));
        final Object movieInfo = bindings.sourceMovieInfo(source);
        final String duration = movieInfo == null ? "0" : text(bindings.movieInfoDisplayDuration(movieInfo));
        final String tag = text(bindings.sourceTag(source));
        return new SceneProjection(idFromSource(source), name, duration, tag);
    }

    private record SceneProjection(String id, String name, String duration, String tag) {}

    private void detachCurrent() {
        detaching = true;
        removeDiscoveryListener();
        try {
            final JTable currentTable = table;
            if (currentTable != null) {
                try {
                    removeDragListener();
                    restoreNativeRowListeners();
                    restoreViewOnlyIndicator(currentTable);
                    restoreHeaders();
                    restoreAuthoritativeRows();
                    if (currentTable.getTableHeader() != null && headerClickListener != null) {
                        currentTable.getTableHeader().removeMouseListener(headerClickListener);
                    }
                } catch (RuntimeException | LinkageError ignored) {
                    // Best-effort restoration; always finish tearing the bridge down.
                } finally {
                    clearPaletteProperty();
                }
            }
            headerClickListener = null;
            originalHeaders.clear();
            toolTipsCaptured = false;
            originalTableToolTip = null;
            originalHeaderToolTip = null;
            nativeMouseListeners.clear();
            nativeMotionListeners.clear();
            clearViewOrder();
            manualReordering = false;
            filterText = "";
            table = null;
            palette = null;
            bindings = null;
        } finally {
            detaching = false;
        }
    }

    private void clearPaletteProperty() {
        final Object property = table.getClientProperty(PALETTE_PROPERTY);
        if (property instanceof java.lang.ref.WeakReference<?> reference && reference.get() == palette) {
            table.putClientProperty(PALETTE_PROPERTY, null);
        }
    }

    private void restoreHeaders() {
        for (Map.Entry<Integer, Object> entry : originalHeaders.entrySet()) {
            final int index = entry.getKey();
            if (index >= 0 && index < table.getColumnModel().getColumnCount()) {
                table.getColumnModel().getColumn(index).setHeaderValue(entry.getValue());
            }
        }
        if (!originalHeaders.isEmpty() && table.getTableHeader() != null) {
            table.getTableHeader().repaint();
        }
    }

    private void restoreAuthoritativeRows() {
        final List<Object> rows = tableData();
        if (rows == null) return;
        rewriteTableRows(rows, authoritativeDocuments());
        fireTableChanged(table);
    }

    private static int indexOfIdentityOrId(final List<Object> documents, final Object target) {
        for (int index = 0; index < documents.size(); index++) {
            if (documents.get(index) == target) return index;
        }
        return -1;
    }

    private static int countIdentity(final Object[] values, final Object target) {
        return (int) Arrays.stream(values).filter(value -> value == target).count();
    }

    private static int columnIndex(final String id) {
        return switch (id) {
            case "name" -> 0;
            case "duration" -> 1;
            case "tag" -> 2;
            default -> -1;
        };
    }

    private static String columnId(final int index) {
        return switch (index) {
            case 0 -> "name";
            case 1 -> "duration";
            case 2 -> "tag";
            default -> "column-" + index;
        };
    }

    private static String text(final Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static void onEdt(final Runnable operation) {
        EdtDispatch.post("scene-table EDT update", operation);
    }

    @FunctionalInterface
    interface ProfileLoader {
        Optional<SceneTableHostProfile.Bound> load(Path artifact, ClassLoader loader) throws Exception;
    }

    @FunctionalInterface
    interface PaletteLocator {
        Object resolve(SceneTableHostProfile.Bound profile);
    }

    @FunctionalInterface
    interface AuthoritativeReorderCommitter {
        boolean commit(
                Object palette,
                Object content,
                List<Object> liveSceneDocs,
                List<Object> beforeOrder,
                List<Object> afterOrder,
                SceneTableHostProfile.Bound bindings,
                Runnable onUndoRedo);
    }

    /**
     * Commits an authoritative scene reorder to both {@code CAnimation._scenes} (persisted in
     * {@code .can3}) and {@code contentSceneDocs} inside Cubism's native Undo envelope, marks the
     * animation document modified, and refreshes the project.
     */
    private enum NativeSceneReorderCommitter implements AuthoritativeReorderCommitter {
        INSTANCE;

        private static final String METHOD_GET_CURRENT_EDIT_MODE = "getCurrentEditMode";
        private static final String METHOD_BEGIN_EDIT = "beginEdit";
        private static final String METHOD_END_EDIT = "endEdit";
        private static final String METHOD_ADD_EDIT = hostSymbol("undoManager.addEdit");
        private static final String METHOD_ADD_UNDO_REDO_LISTENER = "addUndoRedoListener";
        private static final String METHOD_GET_ANIMATION = "getAnimation";
        private static final String METHOD_GET_SCENES = "get_scenes";
        private static final String METHOD_UPDATE_PROJECT = "updateProject";
        private static final String METHOD_UPDATE_ALL_DOCS_MODIFIED = "updateLastModifiedTimeOfAllDocs";
        private static final String METHOD_UPDATE_LAST_MODIFIED = "updateLastModifiedTime";
        private static final String METHOD_UPDATE_MODIFIED_FALLBACK = "updateModified";
        private static final String METHOD_SET_MODIFIED_FALLBACK = "setModified";

        @Override
        public boolean commit(
                final Object palette,
                final Object content,
                final List<Object> liveSceneDocs,
                final List<Object> beforeOrder,
                final List<Object> afterOrder,
                final SceneTableHostProfile.Bound bindings,
                final Runnable onUndoRedo) {
            final Object completePack = bindings.controllerCompletePack(palette);
            final Object sceneDoc = resolveSceneDocument(completePack, liveSceneDocs, bindings);
            final List<Object> animationScenes = resolveAnimationScenes(content);
            final List<Object> afterSources =
                    animationScenes == null ? null : projectSceneSources(afterOrder, animationScenes, bindings);
            final Object editMode = sceneDoc == null ? null : invokeNoArg(sceneDoc, METHOD_GET_CURRENT_EDIT_MODE);
            Object editGroup = null;
            if (editMode != null) {
                editGroup = invokeMethod(
                        editMode, METHOD_BEGIN_EDIT, new Class<?>[] {String.class}, UNDO_LABEL_REORDER_SCENES);
            }
            boolean completed = false;
            try {
                if (editGroup != null) {
                    final boolean undoRegistered = registerUndoEntry(
                            editGroup,
                            content,
                            liveSceneDocs,
                            animationScenes,
                            completePack,
                            sceneDoc,
                            bindings,
                            onUndoRedo);
                    if (!undoRegistered) {
                        return false;
                    }
                }
                if (animationScenes != null && afterSources != null) {
                    animationScenes.clear();
                    animationScenes.addAll(afterSources);
                }
                liveSceneDocs.clear();
                liveSceneDocs.addAll(afterOrder);
                markDirtyAndRefresh(completePack, content, sceneDoc);
                completed = true;
                return true;
            } finally {
                if (editMode != null && editGroup != null) {
                    endEdit(editMode, !completed);
                }
            }
        }

        private static Object resolveSceneDocument(
                final Object completePack,
                final List<Object> liveSceneDocs,
                final SceneTableHostProfile.Bound bindings) {
            if (completePack != null) {
                final Object viewContext = bindings.completePackViewContext(completePack);
                final Object currentDoc = viewContext == null ? null : bindings.viewContextDoc(viewContext);
                if (bindings.isSceneDocument(currentDoc)) return currentDoc;
            }
            for (Object doc : liveSceneDocs) {
                if (bindings.isSceneDocument(doc)) return doc;
            }
            return null;
        }

        // instanceof List<?> verifies the host animation-scenes list before narrowing to List<Object>.
        @SuppressWarnings("unchecked")
        private static List<Object> resolveAnimationScenes(final Object content) {
            final Object animation = invokeNoArg(content, METHOD_GET_ANIMATION);
            final Object scenes = animation == null ? null : invokeNoArg(animation, METHOD_GET_SCENES);
            return scenes instanceof List<?> list ? (List<Object>) list : null;
        }

        private static List<Object> projectSceneSources(
                final List<Object> orderedDocs,
                final List<Object> liveSources,
                final SceneTableHostProfile.Bound bindings) {
            final List<Object> sources = new ArrayList<>(orderedDocs.size());
            for (final Object doc : orderedDocs) {
                final Object source = bindings.documentSceneSource(doc);
                if (source == null || !liveSources.contains(source)) {
                    return null;
                }
                sources.add(source);
            }
            return sources.size() == liveSources.size() ? sources : null;
        }

        private static void syncSceneDocsToSources(
                final List<Object> liveSceneDocs,
                final List<Object> liveSources,
                final SceneTableHostProfile.Bound bindings) {
            final Map<Object, Object> docBySource = new java.util.IdentityHashMap<>(liveSceneDocs.size());
            for (final Object doc : liveSceneDocs) {
                final Object source = bindings.documentSceneSource(doc);
                if (source != null) {
                    docBySource.put(source, doc);
                }
            }
            final List<Object> reorderedDocs = new ArrayList<>(liveSceneDocs.size());
            for (final Object source : liveSources) {
                final Object doc = docBySource.remove(source);
                if (doc != null) {
                    reorderedDocs.add(doc);
                }
            }
            for (final Object doc : liveSceneDocs) {
                if (!reorderedDocs.contains(doc)) {
                    reorderedDocs.add(doc);
                }
            }
            liveSceneDocs.clear();
            liveSceneDocs.addAll(reorderedDocs);
        }

        private static boolean registerUndoEntry(
                final Object editGroup,
                final Object content,
                final List<Object> liveSceneDocs,
                final List<Object> animationScenes,
                final Object completePack,
                final Object sceneDoc,
                final SceneTableHostProfile.Bound bindings,
                final Runnable onUndoRedo) {
            try {
                final ClassLoader loader = editGroup.getClass().getClassLoader();
                final Class<?> undoBase = HostClassCache.load(loader, CubismSceneTableProfile.UNDOABLE_CLASS, false);
                final Object undoable = createReversibleUndo(
                        loader, content, liveSceneDocs, animationScenes, completePack, sceneDoc, bindings, onUndoRedo);
                if (undoable == null) {
                    return false;
                }
                final java.lang.reflect.Method addEdit =
                        HostHandleBinder.publicMethod(editGroup.getClass(), METHOD_ADD_EDIT, undoBase, boolean.class);
                final Object result = HostHandleBinder.invokeMethod(addEdit, editGroup, undoable, Boolean.TRUE);
                return !Boolean.FALSE.equals(result);
            } catch (Exception | LinkageError failure) {
                return false;
            }
        }

        private static Object createReversibleUndo(
                final ClassLoader loader,
                final Object content,
                final List<Object> liveSceneDocs,
                final List<Object> animationScenes,
                final Object completePack,
                final Object sceneDoc,
                final SceneTableHostProfile.Bound bindings,
                final Runnable onUndoRedo) {
            // Prefer ListUndo on CAnimation._scenes because CSceneSource implements ICopyable and
            // ListUndo preserves live element references without triggering SimpleUndo's CArrayList warning.
            if (animationScenes instanceof ArrayList<?>) {
                try {
                    final Class<?> listUndo =
                            HostClassCache.load(loader, CubismSceneTableProfile.LIST_UNDO_CLASS, false);
                    final java.lang.reflect.Constructor<?> ctor =
                            HostHandleBinder.publicConstructor(listUndo, String.class, ArrayList.class);
                    final Object undo = HostHandleBinder.newInstance(ctor, UNDO_LABEL_REORDER_SCENES, animationScenes);
                    attachUndoListener(undo, () -> {
                        syncSceneDocsToSources(liveSceneDocs, animationScenes, bindings);
                        markDirtyAndRefresh(completePack, content, sceneDoc);
                        onUndoRedo.run();
                    });
                    return undo;
                } catch (Exception | LinkageError ignored) {
                    // Fall through to SimpleUndo only for non-CArrayList copyable targets.
                }
            }
            try {
                final Class<?> simpleUndo =
                        HostClassCache.load(loader, CubismSceneTableProfile.SIMPLE_UNDO_CLASS, false);
                final Class<?> copyable = HostClassCache.load(loader, CubismSceneTableProfile.COPYABLE_CLASS, false);
                final boolean isCArrayList = CubismSceneTableProfile.C_ARRAY_LIST_CLASS.equals(
                        liveSceneDocs.getClass().getName());
                if (!isCArrayList && copyable.isInstance(liveSceneDocs)) {
                    for (java.lang.reflect.Constructor<?> ctor : simpleUndo.getConstructors()) {
                        final Class<?>[] params = ctor.getParameterTypes();
                        if (params.length == 3 && params[0] == String.class && params[1].isAssignableFrom(copyable)) {
                            final Object undo =
                                    HostHandleBinder.newInstance(ctor, UNDO_LABEL_REORDER_SCENES, liveSceneDocs, null);
                            attachUndoListener(undo, () -> {
                                markDirtyAndRefresh(completePack, content, sceneDoc);
                                onUndoRedo.run();
                            });
                            return undo;
                        }
                    }
                }
            } catch (Exception | LinkageError ignored) {
                // Fail closed when neither ListUndo nor safe SimpleUndo applies.
            }
            return null;
        }

        private static void attachUndoListener(final Object undo, final Runnable callback) {
            try {
                for (java.lang.reflect.Method method : undo.getClass().getMethods()) {
                    if (!method.getName().equals(METHOD_ADD_UNDO_REDO_LISTENER) || method.getParameterCount() != 1) {
                        continue;
                    }
                    final Class<?> listenerType = method.getParameterTypes()[0];
                    if (!listenerType.isInterface()) continue;
                    final Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                            listenerType.getClassLoader(),
                            new Class<?>[] {listenerType},
                            (ignoredProxy, ignoredMethod, ignoredArgs) -> {
                                callback.run();
                                return null;
                            });
                    HostHandleBinder.invokeMethod(method, undo, proxy);
                    return;
                }
            } catch (Exception | LinkageError ignored) {
                // Listener attachment is best-effort.
            }
        }

        private static void markDirtyAndRefresh(
                final Object completePack, final Object content, final Object sceneDoc) {
            if (completePack != null) {
                invokeNoArg(completePack, METHOD_UPDATE_PROJECT);
            }
            if (content != null) {
                if (invokeNoArg(content, METHOD_UPDATE_ALL_DOCS_MODIFIED) == null) {
                    invokeMethod(content, METHOD_SET_MODIFIED_FALLBACK, new Class<?>[] {boolean.class}, Boolean.TRUE);
                }
            }
            if (sceneDoc != null) {
                invokeNoArg(sceneDoc, METHOD_UPDATE_LAST_MODIFIED);
                invokeNoArg(sceneDoc, METHOD_UPDATE_MODIFIED_FALLBACK);
            }
        }

        private static void endEdit(final Object editMode, final boolean cancel) {
            for (java.lang.reflect.Method method : editMode.getClass().getMethods()) {
                if (!method.getName().equals(METHOD_END_EDIT)) continue;
                final Class<?>[] params = method.getParameterTypes();
                try {
                    if (params.length == 2 && (params[0] == boolean.class || params[0] == Boolean.class)) {
                        HostHandleBinder.invokeMethod(method, editMode, Boolean.valueOf(cancel), null);
                        return;
                    }
                    if (params.length == 1 && (params[0] == boolean.class || params[0] == Boolean.class)) {
                        HostHandleBinder.invokeMethod(method, editMode, Boolean.valueOf(cancel));
                        return;
                    }
                } catch (Exception | LinkageError ignored) {
                    return;
                }
            }
        }

        private static Object invokeNoArg(final Object target, final String methodName) {
            return invokeMethod(target, methodName, new Class<?>[0]);
        }

        private static Object invokeMethod(
                final Object target, final String methodName, final Class<?>[] types, final Object... args) {
            if (target == null) return null;
            try {
                final java.lang.reflect.Method method =
                        HostHandleBinder.publicMethod(target.getClass(), methodName, types);
                return HostHandleBinder.invokeMethod(method, target, args);
            } catch (Exception | LinkageError ignored) {
                return null;
            }
        }
    }

    /** Non-intercepting Swing badge indicating temporary view-only sort or filter mode. */
    static final class ViewOnlyOverlay extends javax.swing.JPanel {
        private static final int PAD_X = 8;
        private static final int PAD_Y = 2;
        private static final int MARGIN = 4;
        private static final int ARC = 10;
        private static final java.awt.Color BADGE_BG = new java.awt.Color(245, 185, 65, 225);
        private static final java.awt.Color BADGE_BORDER = new java.awt.Color(176, 118, 16, 240);
        private static final java.awt.Color BADGE_FG = new java.awt.Color(42, 28, 4);

        private final JTable table;
        private final java.awt.event.ComponentAdapter resizeListener = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(final java.awt.event.ComponentEvent event) {
                syncBounds();
            }

            @Override
            public void componentMoved(final java.awt.event.ComponentEvent event) {
                syncBounds();
            }
        };
        private javax.swing.JLayeredPane attachedLayered;
        private boolean tableListenerAttached;
        private String badgeText = "";

        ViewOnlyOverlay(final JTable table) {
            this.table = table;
            setOpaque(false);
            setFocusable(false);
            setVisible(false);
        }

        @Override
        public boolean contains(final int x, final int y) {
            return false;
        }

        void showBadge(final String text) {
            badgeText = text == null ? "" : text;
            attach();
            setVisible(!badgeText.isEmpty());
            repaint();
        }

        void detach() {
            badgeText = "";
            setVisible(false);
            if (tableListenerAttached) {
                table.removeComponentListener(resizeListener);
                tableListenerAttached = false;
            }
            if (attachedLayered != null) {
                attachedLayered.removeComponentListener(resizeListener);
                attachedLayered = null;
            }
            if (getParent() != null) {
                getParent().remove(this);
            }
        }

        private void attach() {
            final javax.swing.JRootPane root = SwingUtilities.getRootPane(table);
            final javax.swing.JLayeredPane layered = root == null ? null : root.getLayeredPane();
            if (layered == null) return;
            if (!tableListenerAttached) {
                table.addComponentListener(resizeListener);
                tableListenerAttached = true;
            }
            if (attachedLayered != layered) {
                if (attachedLayered != null) {
                    attachedLayered.removeComponentListener(resizeListener);
                }
                if (getParent() != null) getParent().remove(this);
                layered.add(this, javax.swing.JLayeredPane.PALETTE_LAYER);
                layered.addComponentListener(resizeListener);
                attachedLayered = layered;
            }
            syncBounds();
        }

        private void syncBounds() {
            final javax.swing.JLayeredPane layered = attachedLayered;
            if (layered == null) return;
            setBounds(0, 0, layered.getWidth(), layered.getHeight());
            repaint();
        }

        @Override
        protected void paintComponent(final java.awt.Graphics graphics) {
            super.paintComponent(graphics);
            if (badgeText.isEmpty() || getParent() == null) return;
            final java.awt.Graphics2D g = (java.awt.Graphics2D) graphics.create();
            try {
                g.setRenderingHint(
                        java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g.setFont(table.getFont()
                        .deriveFont(
                                java.awt.Font.BOLD,
                                Math.max(10f, table.getFont().getSize2D() - 1f)));
                final java.awt.FontMetrics fm = g.getFontMetrics();
                final int textW = fm.stringWidth(badgeText);
                final int textH = fm.getHeight();
                final int pillW = textW + PAD_X * 2;
                final int pillH = textH + PAD_Y * 2;
                final java.awt.Rectangle tableRect = SwingUtilities.convertRectangle(
                        table, new java.awt.Rectangle(0, 0, table.getWidth(), table.getHeight()), this);
                final int x = Math.max(MARGIN, tableRect.x + tableRect.width - pillW - MARGIN);
                final int y = Math.max(MARGIN, tableRect.y + MARGIN);
                g.setColor(BADGE_BG);
                g.fillRoundRect(x, y, pillW, pillH, ARC, ARC);
                g.setColor(BADGE_BORDER);
                g.drawRoundRect(x, y, pillW - 1, pillH - 1, ARC, ARC);
                g.setColor(BADGE_FG);
                g.drawString(badgeText, x + PAD_X, y + PAD_Y + fm.getAscent());
            } finally {
                g.dispose();
            }
        }
    }

    /** Connection state of the scene-table host binding. */
    public enum State {
        /** No host connection is bound. */
        DISCONNECTED,
        /** The connected host does not support scene-table operations. */
        UNSUPPORTED,
        /** A host connection is being established. */
        CONNECTING,
        /** The scene-table host is bound and live. */
        CONNECTED,
        /** The binding failed; the failure is recorded for diagnostics. */
        FAILED
    }
}

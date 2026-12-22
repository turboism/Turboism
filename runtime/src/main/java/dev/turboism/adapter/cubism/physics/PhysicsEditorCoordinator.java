package dev.turboism.adapter.cubism.physics;

import dev.turboism.adapter.cubism.editor.NativePhysicsParameterOverview;
import dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.sdk.cubism.physics.PhysicsEditorContribution;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.awt.Graphics;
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
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;

/** Runtime-owned physics editor lifecycle, native UI attachment, and transactional bulk mutation. */
public final class PhysicsEditorCoordinator implements PhysicsEditorService, AutoCloseable {
    private static final String INSTALL_MARKER = "turboism.physics.controller";
    private static final String STATE_MARKER = "turboism.physics.state";
    private static final int ENABLE_COLUMN = 0;
    private static final int PRIORITY_COLUMN = 1;

    private final Object lock = new Object();
    private final RuntimePreviewSurfaceRegistry previewSurfaces;
    private final Supplier<java.util.Locale> effectiveLocale;
    private final Supplier<Optional<String>> activeModelIdentity;
    private final boolean ownsPreviewSurfaces;
    private PhysicsEditorContribution contribution;
    private final List<Controller> controllers = new ArrayList<>();
    private final List<WeakReference<NativePhysicsParameterOverview>> parameterOverviews = new ArrayList<>();
    private final Map<String, Map<String, Boolean>> retainedByModel = new HashMap<>();
    private final Map<IdentityWeakKey, Map<String, Boolean>> retainedBySourceList = new HashMap<>();
    private final ReferenceQueue<Object> sourceListQueue = new ReferenceQueue<>();
    private boolean closed;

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

    /** Removes retained group overrides for a closed model or document identity. */
    public void removeModel(final String modelId) {
        if (modelId == null || modelId.isBlank()) return;
        synchronized (lock) {
            retainedByModel.remove(modelId);
            expungeStaleSourceKeysLocked();
        }
    }

    @Override
    public Registration contribute(final PhysicsEditorContribution requested) {
        Objects.requireNonNull(requested, "contribution");
        synchronized (lock) {
            if (closed) throw new IllegalStateException("physics editor coordinator is closed");
            if (contribution != null)
                throw new IllegalStateException("physics editor contribution is already registered");
            contribution = requested;
        }
        return () -> clearContribution(requested);
    }

    /**
     * Attaches the registered contribution to a newly constructed host Physics Settings panel.
     *
     * <p>Does nothing when the coordinator is closed or no contribution has been registered. The
     * actual installation is marshalled onto the Swing event dispatch thread, so this may be called
     * from whatever host thread built the panel.
     *
     * @param panel the host panel to attach to
     * @param profile reviewed selectors for the running host build
     * @throws NullPointerException if either argument is {@code null}
     */
    public void onPanelConstructed(final Object panel, final PhysicsEditorHostProfile profile) {
        Objects.requireNonNull(panel, "panel");
        Objects.requireNonNull(profile, "profile");
        final PhysicsEditorContribution active;
        synchronized (lock) {
            if (closed || contribution == null) return;
            active = contribution;
        }
        runOnEdt(() -> install(panel, profile, active));
    }

    /**
     * Attaches the parameter input/output overview to a newly constructed simulator parameter
     * panel when a contribution is active.
     *
     * <p>Non-simulator parameter panels and hosts without the reviewed layout are ignored. The
     * installation is marshalled onto the Swing event dispatch thread.</p>
     *
     * @param panel the host parameter list panel, never {@code null}
     */
    public void onParameterPanelConstructed(final Object panel) {
        Objects.requireNonNull(panel, "panel");
        final PhysicsEditorContribution active;
        synchronized (lock) {
            if (closed || contribution == null) return;
            active = contribution;
        }
        runOnEdt(() -> installParameterOverview(panel, active));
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

    /**
     * Accepted for compatibility and ignored.
     *
     * <p>The recording state machine belongs to the plugin that drives it; the runtime no longer
     * keeps a recorder per preview. See {@link PhysicsEditorService#gifCommand} for the
     * replacement.</p>
     *
     * @param command the ignored command
     * @deprecated the plugin records through
     *     {@link dev.turboism.sdk.cubism.preview.PreviewFrameService}
     */
    @Override
    @Deprecated(forRemoval = true)
    public void gifCommand(final GifCommand command) {
        Objects.requireNonNull(command, "command");
    }

    @Override
    public void close() {
        final List<Controller> stale;
        final List<NativePhysicsParameterOverview> staleOverviews;
        synchronized (lock) {
            if (closed) return;
            closed = true;
            contribution = null;
            retainedByModel.clear();
            retainedBySourceList.clear();
            expungeStaleSourceKeysLocked();
            stale = List.copyOf(controllers);
            controllers.clear();
            staleOverviews = liveParameterOverviews();
            parameterOverviews.clear();
        }
        runOnEdt(() -> {
            stale.forEach(Controller::close);
            staleOverviews.forEach(NativePhysicsParameterOverview::close);
        });
        if (ownsPreviewSurfaces) previewSurfaces.close();
    }

    // Contribution clearing is scoped to the exact instance that registered it.
    @SuppressWarnings("ReferenceEquality")
    private void clearContribution(final PhysicsEditorContribution expected) {
        final List<Controller> stale;
        final List<NativePhysicsParameterOverview> staleOverviews;
        synchronized (lock) {
            if (contribution != expected) return;
            contribution = null;
            retainedByModel.clear();
            retainedBySourceList.clear();
            expungeStaleSourceKeysLocked();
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

    // The active contribution is a handle: a replaced instance invalidates the deferred install.
    @SuppressWarnings("ReferenceEquality")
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

    @SuppressWarnings("ReferenceEquality")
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

        private void install(final PhysicsEditorContribution contribution) throws Exception {
            retainOnReopen = contribution.retainEnabledGroupsOnReopen();
            if (contribution.headerSelectAll()) {
                header.setDefaultRenderer(new HeaderRenderer(this, originalRenderer));
                header.addMouseListener(this);
                table.addPropertyChangeListener("model", this);
                attach(table.getModel());
            }
            if (retainOnReopen) {
                restoreRetained();
                remember(sources());
            }
            repaint();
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
            final List<Object> result = new ArrayList<>();
            if (rawSources instanceof Iterable<?> iterable) {
                iterable.forEach(result::add);
            }
            final Object scopeAnchor = rawSources != null ? rawSources : (sourceSet != null ? sourceSet : outer);
            return new SourceScope(resolveActiveModelId(), scopeAnchor, result);
        }

        private String identity(final Object source) throws Exception {
            final Object value = invoke(source, profile.identityGetter());
            return value == null ? Integer.toHexString(System.identityHashCode(source)) : value.toString();
        }

        private boolean enabled(final Object source) throws Exception {
            return Boolean.TRUE.equals(invoke(source, profile.enableGetter()));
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
            table.removePropertyChangeListener("model", this);
            if (model != null) model.removeTableModelListener(this);
            header.setDefaultRenderer(originalRenderer);
            header.putClientProperty(STATE_MARKER, null);
            table.putClientProperty(INSTALL_MARKER, null);
            header.repaint();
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
        ReflectAccess.open(method);
        return method.invoke(target, arguments);
    }

    private static Method method(final Class<?> type, final String name, final int parameterCount)
            throws NoSuchMethodException {
        // Cached hierarchy walk; the cache applies the non-public access policy once at resolution.
        return MethodHandleCache.declaredByArity(type, name, parameterCount);
    }

    /** Fail-closed field read: an absent or unopenable field stays a reflective failure. */
    private static Object field(final Object target, final String name) throws Exception {
        final Field field = ReflectAccess.findField(target == null ? null : target.getClass(), name);
        if (field == null) throw new NoSuchFieldException(name);
        return field.get(target);
    }

    private static void runOnEdt(final Runnable action) {
        EdtDispatch.post("physics coordinator EDT update", action);
    }
}

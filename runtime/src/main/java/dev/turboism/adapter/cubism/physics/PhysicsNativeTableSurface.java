package dev.turboism.adapter.cubism.physics;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.table.HeaderCheckState;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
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

/** Native physics groups table surface extracted from {@link PhysicsEditorCoordinator}. */
final class PhysicsNativeTableSurface extends MouseAdapter
        implements HostTableSurface, TableModelListener, PropertyChangeListener, ListSelectionListener {
    private final PhysicsEditorCoordinator coordinator;
    final Object retentionKey = new Object();
    final JTable table;
    private final JTableHeader header;
    private final Object outer;
    private final PhysicsEditorHostProfile profile;
    private final TableCellRenderer originalRenderer;
    private final Map<Integer, ColumnHeaderControl> headerControls = new HashMap<>();
    private final List<PhysicsEditorCoordinator.RowSubscription> rowSubscriptions = new ArrayList<>();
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
    boolean initializing;
    private boolean rowSyncPending;
    volatile boolean closing;
    volatile boolean closed;

    PhysicsNativeTableSurface(
            final PhysicsEditorCoordinator coordinator,
            final JTable table,
            final Object outer,
            final PhysicsEditorHostProfile profile) {
        this.coordinator = coordinator;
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
            final PhysicsEditorCoordinator.SourceScope scope = currentSourceScope();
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
        PhysicsEditorCoordinator.runOnEdt(() -> {
            if (closed) return;
            if (headerControls.isEmpty()) {
                header.setDefaultRenderer(new SurfaceHeaderRenderer(headerControls, originalRenderer));
                header.addMouseListener(this);
            }
            headerControls.put(columnIndex, control);
            repaintColumn(columnIndex);
        });
        return () -> PhysicsEditorCoordinator.runOnEdt(() -> {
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
        PhysicsEditorCoordinator.runOnEdt(() -> {
            final ColumnHeaderControl control = headerControls.get(columnIndex);
            if (control != null) {
                control.state = state;
                repaintColumn(columnIndex);
            }
        });
    }

    @Override
    public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
        return subscribeRowChangesInternal(null, listener);
    }

    Registration subscribeRowChanges(final PluginEventOwnerKey owner, final Consumer<List<HostTableRow>> listener) {
        return subscribeRowChangesInternal(Objects.requireNonNull(owner, "owner"), listener);
    }

    private Registration subscribeRowChangesInternal(
            final PluginEventOwnerKey owner, final Consumer<List<HostTableRow>> listener) {
        Objects.requireNonNull(listener, "listener");
        final String operationId = owner != null ? PhysicsEditorCoordinator.TABLE_ROWS_OPERATION_ID : null;
        final PhysicsEditorCoordinator.RowSubscription subscription;
        synchronized (coordinator.lock) {
            if (closed || coordinator.closed) return () -> {};
            subscription = bindRowSubscriptionLocked(owner, operationId, listener);
            rowSubscriptions.add(subscription);
        }
        PhysicsEditorCoordinator.runOnEdt(this::ensureRowListening);
        return () -> {
            final Registration toClose;
            synchronized (coordinator.lock) {
                toClose = rowSubscriptions.remove(subscription) ? subscription.registration() : null;
            }
            if (toClose != null) {
                toClose.close();
            }
        };
    }

    private PhysicsEditorCoordinator.RowSubscription bindRowSubscriptionLocked(
            final PluginEventOwnerKey owner, final String operationId, final Consumer<List<HostTableRow>> listener) {
        final Consumer<PhysicsEditorCoordinator.TableRowChangeEvent> callback = event -> {
            if (event.surface() == PhysicsNativeTableSurface.this) {
                listener.accept(event.rows());
            }
        };
        final Registration registration;
        if (owner == null) {
            registration = coordinator.eventBroker.subscribeInternal(
                    coordinator.internalOwner,
                    PhysicsEditorCoordinator.TableRowChangeEvent.class,
                    EventPriority.NORMAL,
                    callback);
        } else if (coordinator.eventBroker.isSynchronousOnly()) {
            Registration bound;
            try {
                bound = coordinator.eventBroker.subscribeInternal(
                        owner,
                        PhysicsEditorCoordinator.TableRowChangeEvent.class,
                        EventPriority.NORMAL,
                        operationId,
                        callback);
            } catch (IllegalStateException unknownOnFallback) {
                bound = coordinator.eventBroker.subscribeInternal(
                        coordinator.eventBroker.pluginOwner(owner.pluginId()),
                        PhysicsEditorCoordinator.TableRowChangeEvent.class,
                        EventPriority.NORMAL,
                        operationId,
                        callback);
            }
            registration = bound;
        } else {
            registration = coordinator.eventBroker.subscribeInternal(
                    owner,
                    PhysicsEditorCoordinator.TableRowChangeEvent.class,
                    EventPriority.NORMAL,
                    operationId,
                    callback);
        }
        return new PhysicsEditorCoordinator.RowSubscription(owner, operationId, listener, registration);
    }

    void migrateRowListenersLocked(final List<Registration> previousRegistrations) {
        final List<PhysicsEditorCoordinator.RowSubscription> existing = List.copyOf(rowSubscriptions);
        rowSubscriptions.clear();
        for (PhysicsEditorCoordinator.RowSubscription subscription : existing) {
            previousRegistrations.add(subscription.registration());
            rowSubscriptions.add(bindRowSubscriptionLocked(
                    subscription.owner(), subscription.operationId(), subscription.listener()));
        }
    }

    void drainRowRegistrationsLocked(final List<Registration> target) {
        for (PhysicsEditorCoordinator.RowSubscription subscription : rowSubscriptions) {
            target.add(subscription.registration());
        }
        rowSubscriptions.clear();
    }

    @Override
    public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
        Objects.requireNonNull(desiredStates, "desiredStates");
        if (closed || desiredStates.isEmpty()) return;
        PhysicsEditorCoordinator.runOnEdt(() -> {
            if (closed) return;
            try {
                final List<Object> sources = currentSourceScope().sources();
                if (!hasEnableChanges(sources, desiredStates)) return;
                if (initializing) {
                    applyInitialRowEnabledStates(sources, desiredStates);
                } else {
                    applyTransactionalRowEnabledStates(sources, desiredStates);
                }
                coordinator.notifyPhysicsStateChanged();
                publishRowsIfChanged();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        PhysicsEditorCoordinator.DIAGNOSTIC_COMPONENT,
                        "Physics table bulk update failed safely",
                        failure);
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
                    PhysicsEditorCoordinator.invoke(source, profile.enableSetter(), value);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            for (int index = 0; index < sources.size(); index++) {
                try {
                    final Object source = sources.get(index);
                    if (enabled(source) != previous[index]) {
                        PhysicsEditorCoordinator.invoke(source, profile.enableSetter(), previous[index]);
                    }
                } catch (Throwable rollbackFailure) {
                    FatalErrors.rethrowIfFatal(rollbackFailure);
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
        PhysicsEditorCoordinator.syncTableModelColumn(table, sources, profile.enableGetter());
    }

    private void applyTransactionalRowEnabledStates(
            final List<Object> sources, final Map<String, Boolean> desiredStates) throws Exception {
        final int[] selectedRows = table.getSelectedRows();
        final Object checkpoint = PhysicsEditorCoordinator.invoke(outer, profile.checkpointMethod());
        try {
            for (final Object source : sources) {
                final Boolean value = desiredStates.get(identity(source));
                if (value != null && value != enabled(source)) {
                    PhysicsEditorCoordinator.invoke(source, profile.enableSetter(), value);
                }
            }
            PhysicsEditorCoordinator.invoke(outer, profile.commitMethod());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (checkpoint != null) {
                try {
                    PhysicsEditorCoordinator.invoke(outer, profile.rollbackMethod());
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
        PhysicsEditorCoordinator.syncTableModelColumn(table, sources, profile.enableGetter());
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
        coordinator.notifyPhysicsStateChanged();
        publishRowsIfChanged();
    }

    @Override
    public void valueChanged(final ListSelectionEvent event) {
        if (closed) return;
        coordinator.notifyPhysicsStateChanged();
    }

    @Override
    public void propertyChange(final PropertyChangeEvent event) {
        if (closed) return;
        if (PhysicsEditorCoordinator.TABLE_MODEL_PROPERTY.equals(event.getPropertyName())) {
            attachModel((TableModel) event.getNewValue());
            coordinator.notifyPhysicsStateChanged();
            publishRowsIfChanged();
        } else if (PhysicsEditorCoordinator.SELECTION_MODEL_PROPERTY.equals(event.getPropertyName())) {
            attachSelectionModel((ListSelectionModel) event.getNewValue());
            coordinator.notifyPhysicsStateChanged();
        }
    }

    private void syncRowsFromHostInteraction() {
        if (closed) return;
        publishRowsIfChanged();
        if (!rowSyncPending) {
            rowSyncPending = true;
            EdtDispatch.postDeferred("physics-native-table-surface", () -> {
                rowSyncPending = false;
                if (!closed) {
                    publishRowsIfChanged();
                }
            });
        }
    }

    void publishRowsIfChanged() {
        if (closed) return;
        final List<HostTableRow> current = rows();
        if (current.equals(lastPublishedRows)) return;
        lastPublishedRows = current;
        coordinator.notifyPhysicsStateChanged();
        final RuntimeEventBroker broker;
        synchronized (coordinator.lock) {
            if (closed || coordinator.closed || rowSubscriptions.isEmpty()) return;
            broker = coordinator.eventBroker;
        }
        if (broker != null) {
            broker.publishRuntime(new PhysicsEditorCoordinator.TableRowChangeEvent(this, current));
        }
    }

    void ensureRowListening() {
        if (closed || listenerInstalled) return;
        listenerInstalled = true;
        lastPublishedRows = rows();
        table.addPropertyChangeListener(PhysicsEditorCoordinator.TABLE_MODEL_PROPERTY, this);
        table.addPropertyChangeListener(PhysicsEditorCoordinator.SELECTION_MODEL_PROPERTY, this);
        table.addMouseListener(tableInputListener);
        table.addMouseMotionListener(tableInputListener);
        attachModel(table.getModel());
        attachSelectionModel(table.getSelectionModel());
    }

    void installDisposalListener() {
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
        final boolean detachedFromParent = (flags & HierarchyEvent.PARENT_CHANGED) != 0L && table.getParent() == null;
        if (lostDisplayability || detachedFromParent) {
            scheduleDisposalCheckOnEdt();
        }
    }

    private void scheduleDisposalCheckOnEdt() {
        if (closed || closing || disposalCheckPending) return;
        disposalCheckPending = true;
        EdtDispatch.postDeferred("physics-native-table-surface", () -> {
            disposalCheckPending = false;
            if (closed || closing) return;
            if (table.isDisplayable()) {
                everDisplayable = true;
                return;
            }
            if (everDisplayable || table.getParent() == null) {
                coordinator.disposeTableSurface(this);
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
                PhysicsEditorCoordinator.STATE_MARKER,
                control == null ? null : control.state.name().toLowerCase());
        header.repaint(header.getHeaderRect(columnIndex));
    }

    PhysicsEditorCoordinator.SourceScope currentSourceScope() throws Exception {
        final Object sourceSet = PhysicsEditorCoordinator.invoke(outer, profile.sourceSetGetter());
        final Object rawSources =
                sourceSet == null ? null : PhysicsEditorCoordinator.invoke(sourceSet, profile.sourcesGetter());
        final List<Object> result = PhysicsEditorCoordinator.collectSources(rawSources);
        final Object scopeAnchor = rawSources != null ? rawSources : (sourceSet != null ? sourceSet : outer);
        return new PhysicsEditorCoordinator.SourceScope(coordinator.resolveActiveModelId(), scopeAnchor, result);
    }

    private String identity(final Object source) throws Exception {
        return PhysicsEditorCoordinator.stableIdentity(source, profile.identityGetter());
    }

    private boolean enabled(final Object source) throws Exception {
        return PhysicsEditorCoordinator.readEnabledFlag(source, profile.enableGetter());
    }

    void close() {
        if (closed) return;
        closed = true;
        closing = true;
        if (disposalListenerInstalled) {
            table.removeHierarchyListener(disposalListener);
            disposalListenerInstalled = false;
        }
        if (listenerInstalled) {
            table.removePropertyChangeListener(PhysicsEditorCoordinator.TABLE_MODEL_PROPERTY, this);
            table.removePropertyChangeListener(PhysicsEditorCoordinator.SELECTION_MODEL_PROPERTY, this);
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
            header.putClientProperty(PhysicsEditorCoordinator.STATE_MARKER, null);
        }
        final List<Registration> toClose = new ArrayList<>();
        synchronized (coordinator.lock) {
            drainRowRegistrationsLocked(toClose);
        }
        for (Registration registration : toClose) {
            registration.close();
        }
        table.putClientProperty(PhysicsEditorCoordinator.SURFACE_MARKER, null);
        header.repaint();
    }

    static final class ColumnHeaderControl {
        HeaderCheckState state;
        final Runnable onClick;

        ColumnHeaderControl(final HeaderCheckState state, final Runnable onClick) {
            this.state = state;
            this.onClick = onClick;
        }
    }

    static final class SurfaceHeaderRenderer implements TableCellRenderer {
        private final Map<Integer, ColumnHeaderControl> controls;
        private final TableCellRenderer delegate;
        private final DefaultTableCellRenderer fallback = new DefaultTableCellRenderer();
        private final JCheckBox checkbox = new JCheckBox();

        SurfaceHeaderRenderer(final Map<Integer, ColumnHeaderControl> controls, final TableCellRenderer delegate) {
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

    record CheckBoxStateIcon(Icon delegate, JCheckBox source, boolean indeterminate) implements Icon {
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
}

package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GUID;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.ID_STRING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.guidValue;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;

/**
 * Shared Cubism host reflection, widget styling, row synchronization, and event-driven Swing/AWT
 * listener coordination for {@link NativePhysicsParameterOverview} and
 * {@link NativePhysicsParameterPanelSurface}.
 */
final class NativePhysicsParameterSurfaceSupport {

    static final String PARAMETER_PANEL_CLASS =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.parameterPanelClass");
    static final String SIMULATOR_ATTRIBUTE_OWNER_CLASS =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.simulatorAttributeOwnerClass");
    static final String BORDER_PANE_CLASS = "com.live2d.ui.container.CBorderPane";
    static final String MODEL_CLASS = "com.live2d.cubism.doc.model.CModel";
    static final String C_VBOX_CLASS = "com.live2d.ui.container.CVBox";
    static final String C_LABEL_CLASS = "com.live2d.ui.control.CLabel";
    static final String C_COLOR_CLASS = "com.live2d.type.CColor";
    static final String C_INSETS_CLASS = "com.live2d.type.CInsets";
    static final String PARAM_ROW_PACKAGE_PREFIX =
            "com.live2d.cubism.view.palette.timeline.insidePanel.attribute.foldable.";

    static final String SELECTED_PHYSICS_SETTING_GETTER = "getSelectedPhysicsSetting";
    static final String GROUP_GUID_GETTER = "getGuid";
    static final String GUID_UUID_GETTER = hostSymbol("guid.getUuidString");
    static final String OUTPUT_DESTINATION_GETTER = "getDestination";
    static final String ROW_VALUE_GETTER =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowValueGetter");
    static final String ROW_DATA_ID_GETTER =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataIdGetter");
    static final String PARAMETER_ID_GETTER = "getId";
    static final String ROW_PANES_FIELD =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowPanesField");
    static final String ROW_DATA_FIELD =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataField");
    static final String PARAMETER_ROW_POPUP_GETTER = hostSymbol("paramRowPane.getOnPopupEvent");
    static final String PARAMETER_ROW_POPUP_SETTER = "setOnPopupEvent";
    static final String C_WIDGET_SET_OPAQUE = "setOpaque";
    static final String C_WIDGET_SET_BACKGROUND = "setBackgroundColor";
    static final String C_WIDGET_SET_PADDING = "setPadding";
    static final String C_WIDGET_SET_SPACING = "setSpacing";
    static final String C_WIDGET_SET_FONT_SIZE = "setFontSize";
    static final String C_WIDGET_SET_TEXT_COLOR = "setTextColor";
    static final String C_WIDGET_SET_TOOLTIP = "setToolTipText";
    static final String C_WIDGET_REPAINT = "repaint";
    static final String C_WIDGET_REVALIDATE = "revalidate";
    static final String C_CONTAINER_ADD = "unaryPlus";
    static final String C_CONTAINER_REMOVE_ALL = "removeAll";
    static final String C_WIDGET_GET_COMPONENT = hostSymbol("cWidget.getJComponent");
    static final String BORDER_PANE_GET_TOP = "getTop";
    static final String BORDER_PANE_SET_TOP = "setTop";
    static final String PARAMETER_LABEL_GETTER = hostSymbol("cLabel.getJLabel");
    static final String DIAGNOSTIC_COMPONENT = "physics-editor";
    static final String EMPTY_TEXT = "";

    static final float INITIAL_ROW_VALUE = 0.0F;
    static final int OUTER_PADDING = 4;
    static final int SECTION_PADDING_X = 4;
    static final int SECTION_PADDING_Y = 3;
    static final int SECTION_GAP = 3;
    static final int ROW_GAP = 1;
    static final int TITLE_FONT_SIZE = 12;

    private static final String SIGNATURE_NONE = "none";
    private static final String SIGNATURE_EMPTY = "empty";
    private static final String SIGNATURE_FIELD_SEPARATOR = ":";

    private static final long INTERACTION_EVENT_MASK = AWTEvent.MOUSE_EVENT_MASK
            | AWTEvent.MOUSE_MOTION_EVENT_MASK
            | AWTEvent.MOUSE_WHEEL_EVENT_MASK
            | AWTEvent.KEY_EVENT_MASK;
    private static final long HIERARCHY_WATCH_FLAGS =
            HierarchyEvent.DISPLAYABILITY_CHANGED | HierarchyEvent.PARENT_CHANGED | HierarchyEvent.SHOWING_CHANGED;

    private static final float LUMINANCE_RED_WEIGHT = 0.299F;
    private static final float LUMINANCE_GREEN_WEIGHT = 0.587F;
    private static final float LUMINANCE_BLUE_WEIGHT = 0.114F;
    private static final float MAX_COLOR_VALUE = 255.0F;

    private static final ReflectCaches.PerClassCache<SimulatorOwnerFieldCache> SIMULATOR_OWNER_CACHE =
            ReflectCaches.perClass(NativePhysicsParameterSurfaceSupport::resolveSimulatorOwnerFieldCache);
    private static final ReflectCaches.PerClassCache<RowDuplicateBinding> ROW_DUPLICATE_CACHE =
            ReflectCaches.perClass(NativePhysicsParameterSurfaceSupport::resolveRowDuplicateBinding);

    private NativePhysicsParameterSurfaceSupport() {}

    static Object findSimulatorOwner(final Object parameterPanel) {
        final SimulatorOwnerFieldCache cache = SIMULATOR_OWNER_CACHE.get(parameterPanel.getClass());
        final Field matched = cache.matchedField;
        if (matched != null) {
            final Object value = readSimulatorOwnerField(matched, parameterPanel);
            if (value != null) {
                return value;
            }
        }
        for (final Field field : cache.candidateFields) {
            final Object value = readSimulatorOwnerField(field, parameterPanel);
            if (value != null) {
                cache.matchedField = field;
                return value;
            }
        }
        return null;
    }

    private static Object readSimulatorOwnerField(final Field field, final Object parameterPanel) {
        try {
            final Object value = field.get(parameterPanel);
            if (value != null
                    && SIMULATOR_ATTRIBUTE_OWNER_CLASS.equals(value.getClass().getName())) {
                return value;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Candidate field is not readable on this instance.
        }
        return null;
    }

    static SimulatorOwnerFieldCache simulatorOwnerFieldCache(final Class<?> panelClass) {
        return SIMULATOR_OWNER_CACHE.get(panelClass);
    }

    static RowDuplicateBinding rowDuplicateBinding(final Class<?> paneClass) {
        return ROW_DUPLICATE_CACHE.get(paneClass);
    }

    private static SimulatorOwnerFieldCache resolveSimulatorOwnerFieldCache(final Class<?> panelClass) {
        final List<Field> exact = new ArrayList<>();
        final List<Field> fallback = new ArrayList<>();
        for (final Field field : HostHandleBinder.declaredFields(panelClass)) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                continue;
            }
            try {
                HostHandleBinder.open(field);
                if (SIMULATOR_ATTRIBUTE_OWNER_CLASS.equals(field.getType().getName())) {
                    exact.add(field);
                } else {
                    fallback.add(field);
                }
            } catch (RuntimeException ignored) {
                // Non-openable fields cannot hold the simulator attribute owner.
            }
        }
        exact.addAll(fallback);
        return new SimulatorOwnerFieldCache(exact.toArray(Field[]::new));
    }

    private static RowDuplicateBinding resolveRowDuplicateBinding(final Class<?> paneClass) {
        Constructor<?> constructor = null;
        for (final Constructor<?> candidate : HostHandleBinder.declaredConstructors(paneClass)) {
            if (candidate.getParameterCount() == 1
                    && candidate.getParameterTypes()[0].getName().startsWith(PARAM_ROW_PACKAGE_PREFIX)) {
                constructor = candidate;
                break;
            }
        }
        if (constructor == null) {
            return null;
        }
        final Class<?> modelType = constructor.getParameterTypes()[0];
        Field modelField = null;
        for (final Field field : HostHandleBinder.declaredFields(paneClass)) {
            if (modelType.equals(field.getType())) {
                modelField = field;
                break;
            }
        }
        if (modelField == null) {
            return null;
        }
        HostHandleBinder.open(modelField);
        HostHandleBinder.open(constructor);
        return new RowDuplicateBinding(constructor, modelField);
    }

    static final class SimulatorOwnerFieldCache {
        private final Field[] candidateFields;
        private volatile Field matchedField;

        private SimulatorOwnerFieldCache(final Field[] candidateFields) {
            this.candidateFields = candidateFields;
        }

        Field matchedField() {
            return matchedField;
        }
    }

    record RowDuplicateBinding(Constructor<?> constructor, Field modelField) {}

    static Method findNoArgMethod(final Class<?> type, final String returnTypeName) {
        for (final Method method : type.getMethods()) {
            if (method.getParameterCount() == 0
                    && returnTypeName.equals(method.getReturnType().getName())) {
                return HostHandleBinder.open(method);
            }
        }
        return null;
    }

    static List<Object> readFieldList(final Object target, final String name) throws Exception {
        final Field field = HostHandleBinder.findField(target.getClass(), name);
        if (field == null) {
            return null;
        }
        final Object value = field.get(target);
        return value instanceof List<?> list ? new ArrayList<>(list) : null;
    }

    static String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return EMPTY_TEXT;
        }
        final Object value = HostHandleBinder.tryInvokeZeroArg(rawGuid, GUID_UUID_GETTER);
        return value instanceof String text ? text : rawGuid.toString();
    }

    static Map<String, String> readParameterIds(final Object parameterSet) {
        if (parameterSet == null) {
            return Map.of();
        }
        final Map<String, String> byGuid = new LinkedHashMap<>();
        for (final Object parameter : asList(invoke(parameterSet, GET_PARAMETERS))) {
            if (parameter == null) {
                continue;
            }
            final String guid = guidValue(invoke(parameter, GET_GUID));
            if (guid.isEmpty()) {
                continue;
            }
            final String id = parameterIdString(parameter);
            if (!id.isBlank()) {
                byGuid.putIfAbsent(guid, id);
            }
        }
        return byGuid;
    }

    static String parameterIdString(final Object parameter) {
        final Object id = invoke(parameter, PARAMETER_ID_GETTER);
        if (id == null) {
            return EMPTY_TEXT;
        }
        final String text = invokeString(id, ID_STRING);
        return text.isBlank() ? id.toString() : text;
    }

    static String invokeString(final Object target, final String getter) {
        if (target == null) {
            return EMPTY_TEXT;
        }
        try {
            final Object value = invoke(target, getter);
            return value instanceof String text ? text : EMPTY_TEXT;
        } catch (RuntimeException | LinkageError ignored) {
            return EMPTY_TEXT;
        }
    }

    static Object createLabel(final ClassLoader loader, final String text, final Color color, final String tooltip) {
        final Object label = newInstance(type(loader, C_LABEL_CLASS), new Class<?>[] {String.class}, text);
        invoke(label, C_WIDGET_SET_TEXT_COLOR, toCColor(loader, color));
        if (tooltip != null) {
            invoke(label, C_WIDGET_SET_TOOLTIP, tooltip);
        }
        invoke(label, C_WIDGET_SET_FONT_SIZE, Integer.valueOf(TITLE_FONT_SIZE));
        final Object swingLabel = HostHandleBinder.tryInvokeZeroArg(label, PARAMETER_LABEL_GETTER);
        if (swingLabel instanceof javax.swing.JLabel jLabel && jLabel.getFont() != null) {
            jLabel.setFont(jLabel.getFont().deriveFont(Font.BOLD, (float) TITLE_FONT_SIZE));
        }
        return label;
    }

    static Object createGraphHost(final ClassLoader loader, final PhysicsResponseGraphCanvas canvas) {
        final Object host = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(host, C_WIDGET_SET_OPAQUE, Boolean.FALSE);
        final Object swingContainer = invoke(host, C_WIDGET_GET_COMPONENT);
        if (swingContainer instanceof Container container) {
            container.setLayout(new java.awt.BorderLayout());
            container.add(canvas, java.awt.BorderLayout.CENTER);
        }
        return host;
    }

    static Object toCColor(final ClassLoader loader, final Color color) {
        return newInstance(type(loader, C_COLOR_CLASS), new Class<?>[] {Color.class}, color);
    }

    static Object newInsets(
            final ClassLoader loader, final int top, final int left, final int bottom, final int right) {
        return newInstance(
                type(loader, C_INSETS_CLASS),
                new Class<?>[] {int.class, int.class, int.class, int.class},
                Integer.valueOf(top),
                Integer.valueOf(left),
                Integer.valueOf(bottom),
                Integer.valueOf(right));
    }

    static float luminance(final Color color) {
        return (LUMINANCE_RED_WEIGHT * color.getRed()
                        + LUMINANCE_GREEN_WEIGHT * color.getGreen()
                        + LUMINANCE_BLUE_WEIGHT * color.getBlue())
                / MAX_COLOR_VALUE;
    }

    static void repaintChangedRows(final List<RowHandle> rows) {
        boolean changed = false;
        for (final RowHandle row : rows) {
            final float value = readFloat(invoke(row.sourceData(), ROW_VALUE_GETTER), row.lastValue());
            if (Float.compare(value, row.lastValue()) != 0) {
                row.lastValue(value);
                changed = true;
            }
        }
        if (changed) {
            for (final RowHandle row : rows) {
                invoke(row.widget(), C_WIDGET_REPAINT);
            }
        }
    }

    static String sourceGenerationSignature(final Object parameterPanel) {
        final Object value = HostHandleBinder.readField(parameterPanel, ROW_PANES_FIELD);
        if (!(value instanceof List<?> panes)) {
            return SIGNATURE_NONE;
        }
        if (panes.isEmpty()) {
            return SIGNATURE_EMPTY;
        }
        return panes.size()
                + SIGNATURE_FIELD_SEPARATOR
                + System.identityHashCode(panes.get(0))
                + SIGNATURE_FIELD_SEPARATOR
                + System.identityHashCode(panes.get(panes.size() - 1));
    }

    static final class RowHandle {
        private final Object sourceData;
        private final Object widget;
        private float lastValue;

        RowHandle(final Object sourceData, final Object widget, final float lastValue) {
            this.sourceData = sourceData;
            this.widget = widget;
            this.lastValue = lastValue;
        }

        Object sourceData() {
            return sourceData;
        }

        Object widget() {
            return widget;
        }

        float lastValue() {
            return lastValue;
        }

        void lastValue(final float value) {
            this.lastValue = value;
        }
    }

    record RowSource(Object data, Object originalPane) {
        Object duplicate() throws Exception {
            final RowDuplicateBinding binding = ROW_DUPLICATE_CACHE.get(originalPane.getClass());
            if (binding == null) {
                return null;
            }
            final Object model = binding.modelField().get(originalPane);
            final Object duplicate = HostHandleBinder.newInstance(binding.constructor(), model);
            invoke(duplicate, C_WIDGET_SET_OPAQUE, Boolean.FALSE);
            final Object popup = HostHandleBinder.tryInvokeZeroArg(originalPane, PARAMETER_ROW_POPUP_GETTER);
            if (popup != null) {
                invoke(duplicate, PARAMETER_ROW_POPUP_SETTER, popup);
            }
            return duplicate;
        }
    }

    record RowIndex(Map<String, RowSource> byParameterId) {
        static RowIndex read(final Object parameterPanel) throws Exception {
            final List<Object> dataRows = readFieldList(parameterPanel, ROW_DATA_FIELD);
            final List<Object> rowPanes = readFieldList(parameterPanel, ROW_PANES_FIELD);
            if (dataRows == null || rowPanes == null || dataRows.size() != rowPanes.size()) {
                return null;
            }
            final Map<String, RowSource> byId = new LinkedHashMap<>();
            for (int index = 0; index < dataRows.size(); index++) {
                final Object data = dataRows.get(index);
                final Object pane = rowPanes.get(index);
                if (data == null || pane == null) {
                    continue;
                }
                final String idText = invokeString(invoke(data, ROW_DATA_ID_GETTER), ID_STRING);
                if (!idText.isBlank()) {
                    byId.putIfAbsent(idText, new RowSource(data, pane));
                }
            }
            return new RowIndex(byId);
        }
    }

    /**
     * Event-driven Swing/AWT listener coordinator for native parameter panel attachments.
     *
     * <p>Reacts strictly to hierarchy, container, window, and window-scoped AWT interaction events
     * with coalesced {@link SwingUtilities#invokeLater} refreshes and zero timers or polling loops.</p>
     */
    static final class PanelEventBridge {
        private final BooleanSupplier closedSupplier;
        private final BooleanSupplier renderingSupplier;
        private final BooleanSupplier awtEventFilter;
        private final Runnable onRefresh;
        private final Runnable onDragRowSync;
        private final Runnable onClose;
        private final AtomicBoolean refreshPending = new AtomicBoolean();
        private final AtomicBoolean dragRowSyncPending = new AtomicBoolean();
        private final List<Container> observedContainers = new ArrayList<>();

        private final HierarchyListener hierarchyListener = this::handleHierarchyChanged;
        private final ContainerListener containerListener = new ContainerAdapter() {
            @Override
            public void componentAdded(final ContainerEvent event) {
                if (!closedSupplier.getAsBoolean() && !renderingSupplier.getAsBoolean()) {
                    requestRefresh();
                }
            }

            @Override
            public void componentRemoved(final ContainerEvent event) {
                if (!closedSupplier.getAsBoolean() && !renderingSupplier.getAsBoolean()) {
                    requestRefresh();
                }
            }
        };
        private final WindowListener windowListener = new WindowAdapter() {
            @Override
            public void windowOpened(final WindowEvent event) {
                requestRefresh();
            }

            @Override
            public void windowActivated(final WindowEvent event) {
                requestRefresh();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                if (everDisplayable && (observedComponent == null || !observedComponent.isDisplayable())) {
                    onClose.run();
                }
            }
        };
        private final AWTEventListener awtEventListener = this::handleAwtEvent;

        private Component observedComponent;
        private volatile Window boundWindow;
        private boolean awtListenerInstalled;
        private boolean everDisplayable;

        PanelEventBridge(
                final BooleanSupplier closedSupplier,
                final BooleanSupplier renderingSupplier,
                final BooleanSupplier awtEventFilter,
                final Runnable onRefresh,
                final Runnable onClose) {
            this(closedSupplier, renderingSupplier, awtEventFilter, onRefresh, null, onClose);
        }

        PanelEventBridge(
                final BooleanSupplier closedSupplier,
                final BooleanSupplier renderingSupplier,
                final BooleanSupplier awtEventFilter,
                final Runnable onRefresh,
                final Runnable onDragRowSync,
                final Runnable onClose) {
            this.closedSupplier = closedSupplier;
            this.renderingSupplier = renderingSupplier;
            this.awtEventFilter = awtEventFilter;
            this.onRefresh = onRefresh;
            this.onDragRowSync = onDragRowSync;
            this.onClose = onClose;
        }

        void installOnEdt(final Object borderPane, final Object fallbackWidget, final Object parameterPanel) {
            Object candidate = HostHandleBinder.tryInvokeZeroArg(borderPane, C_WIDGET_GET_COMPONENT);
            if (!(candidate instanceof Component) && fallbackWidget != null) {
                candidate = HostHandleBinder.tryInvokeZeroArg(fallbackWidget, C_WIDGET_GET_COMPONENT);
            }
            if (candidate instanceof Component swingComponent) {
                observedComponent = swingComponent;
                if (swingComponent.isDisplayable()) {
                    everDisplayable = true;
                }
                swingComponent.addHierarchyListener(hierarchyListener);
                if (swingComponent instanceof Container container) {
                    attachContainerListener(container);
                }
                rebindWindowOnEdt();
            }
            final Object rawPanelComponent = HostHandleBinder.tryInvokeZeroArg(parameterPanel, C_WIDGET_GET_COMPONENT);
            if (rawPanelComponent instanceof Container container) {
                attachContainerListener(container);
            }
            try {
                Toolkit.getDefaultToolkit().addAWTEventListener(awtEventListener, INTERACTION_EVENT_MASK);
                awtListenerInstalled = true;
            } catch (SecurityException | HeadlessException ignored) {
                // Restricted or headless environments without toolkit listeners rely on direct Swing callbacks.
            }
        }

        void requestRefresh() {
            if (closedSupplier.getAsBoolean()) {
                return;
            }
            if (refreshPending.compareAndSet(false, true)) {
                EdtDispatch.postDeferred("native-physics-parameter-surface-support", () -> {
                    refreshPending.set(false);
                    onRefresh.run();
                });
            }
        }

        void requestDragRowSync() {
            if (closedSupplier.getAsBoolean() || onDragRowSync == null) {
                return;
            }
            if (dragRowSyncPending.compareAndSet(false, true)) {
                EdtDispatch.postDeferred("native-physics-parameter-surface-support", () -> {
                    dragRowSyncPending.set(false);
                    if (!closedSupplier.getAsBoolean()) {
                        onDragRowSync.run();
                    }
                });
            }
        }

        Component observedComponent() {
            return observedComponent;
        }

        boolean wasDisplayed() {
            return everDisplayable;
        }

        boolean checkDisplayable(final Object candidateComponent) {
            if (candidateComponent instanceof Component swingComponent && swingComponent.isDisplayable()) {
                everDisplayable = true;
                return true;
            }
            if (everDisplayable) {
                onClose.run();
                return false;
            }
            return true;
        }

        void detachOnEdt() {
            refreshPending.set(false);
            dragRowSyncPending.set(false);
            if (observedComponent != null) {
                observedComponent.removeHierarchyListener(hierarchyListener);
                observedComponent = null;
            }
            for (final Container container : observedContainers) {
                container.removeContainerListener(containerListener);
            }
            observedContainers.clear();
            final Window window = boundWindow;
            boundWindow = null;
            if (window != null) {
                window.removeWindowListener(windowListener);
            }
            if (awtListenerInstalled) {
                awtListenerInstalled = false;
                try {
                    Toolkit.getDefaultToolkit().removeAWTEventListener(awtEventListener);
                } catch (SecurityException | HeadlessException ignored) {
                    // Toolkit listener already unavailable.
                }
            }
        }

        // Swing Container deduplication intentionally compares component instance identity.
        @SuppressWarnings("ReferenceEquality")
        private void attachContainerListener(final Container container) {
            for (final Container existing : observedContainers) {
                if (existing == container) {
                    return;
                }
            }
            observedContainers.add(container);
            container.addContainerListener(containerListener);
        }

        private void handleHierarchyChanged(final HierarchyEvent event) {
            if (closedSupplier.getAsBoolean()) {
                return;
            }
            if ((event.getChangeFlags() & HIERARCHY_WATCH_FLAGS) == 0L) {
                return;
            }
            final Component component = observedComponent;
            if (component == null) {
                return;
            }
            if (component.isDisplayable()) {
                everDisplayable = true;
                rebindWindowOnEdt();
                requestRefresh();
            } else if (everDisplayable) {
                onClose.run();
            } else {
                rebindWindowOnEdt();
            }
        }

        // Swing Window rebinding intentionally compares window instance identity.
        @SuppressWarnings("ReferenceEquality")
        private void rebindWindowOnEdt() {
            if (closedSupplier.getAsBoolean() || observedComponent == null) {
                return;
            }
            final Window current = SwingUtilities.getWindowAncestor(observedComponent);
            final Window previous = boundWindow;
            if (previous == current) {
                return;
            }
            if (previous != null) {
                previous.removeWindowListener(windowListener);
            }
            boundWindow = current;
            if (current != null) {
                current.addWindowListener(windowListener);
            }
        }

        // AWT event filtering intentionally compares target window instance identity.
        @SuppressWarnings("ReferenceEquality")
        private void handleAwtEvent(final AWTEvent event) {
            if (closedSupplier.getAsBoolean() || !awtEventFilter.getAsBoolean()) {
                return;
            }
            final int id = event.getID();
            final boolean isDrag = id == MouseEvent.MOUSE_DRAGGED;
            if (!isDrag && !isFullRefreshInteractionEvent(id)) {
                return;
            }
            if (isDrag && onDragRowSync == null) {
                return;
            }
            final Window window = boundWindow;
            if (window == null) {
                return;
            }
            final Object source = event.getSource();
            if (!(source instanceof Component component)) {
                return;
            }
            final Window eventWindow = source instanceof Window w ? w : SwingUtilities.getWindowAncestor(component);
            if (eventWindow != window) {
                return;
            }
            if (isDrag) {
                requestDragRowSync();
                return;
            }
            requestRefresh();
        }

        private static boolean isFullRefreshInteractionEvent(final int id) {
            return id == MouseEvent.MOUSE_PRESSED
                    || id == MouseEvent.MOUSE_RELEASED
                    || id == MouseEvent.MOUSE_CLICKED
                    || id == MouseEvent.MOUSE_WHEEL
                    || id == KeyEvent.KEY_RELEASED;
        }
    }
}

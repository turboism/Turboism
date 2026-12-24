package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_GUID;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.ID_STRING;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.PARAMETER_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.PHYSICS_SETTINGS_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.guidValue;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.NativePhysicsSimulatorBridge.type;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SectionTone;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Runtime-backed {@link HostPanelSurface} for the native Physics Simulator parameter list panel.
 *
 * <p>Exposes slot attachment for arbitrary plugin-defined sections, native parameter row embedding,
 * and live simulator parameter state updates without hardcoding any plugin UI policy.</p>
 */
public final class NativePhysicsParameterPanelSurface implements HostPanelSurface, AutoCloseable {

    private static final String PARAMETER_PANEL_CLASS =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.parameterPanelClass");
    private static final String SIMULATOR_ATTRIBUTE_OWNER_CLASS =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.simulatorAttributeOwnerClass");
    private static final String BORDER_PANE_CLASS = "com.live2d.ui.container.CBorderPane";
    private static final String MODEL_CLASS = "com.live2d.cubism.doc.model.CModel";
    private static final String C_VBOX_CLASS = "com.live2d.ui.container.CVBox";
    private static final String C_LABEL_CLASS = "com.live2d.ui.control.CLabel";
    private static final String C_COLOR_CLASS = "com.live2d.type.CColor";
    private static final String C_INSETS_CLASS = "com.live2d.type.CInsets";
    private static final String PARAM_ROW_PACKAGE_PREFIX =
            "com.live2d.cubism.view.palette.timeline.insidePanel.attribute.foldable.";

    private static final String SELECTED_PHYSICS_SETTING_GETTER = "getSelectedPhysicsSetting";
    private static final String GROUP_GUID_GETTER = "getGuid";
    private static final String GUID_UUID_GETTER = "getUuidString";
    private static final String OUTPUT_DESTINATION_GETTER = "getDestination";
    private static final String ROW_VALUE_GETTER =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowValueGetter");
    private static final String ROW_DATA_ID_GETTER =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataIdGetter");
    private static final String PARAMETER_ID_GETTER = "getId";
    private static final String ROW_PANES_FIELD =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowPanesField");
    private static final String ROW_DATA_FIELD =
            ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataField");
    private static final String PARAMETER_ROW_POPUP_GETTER = "getOnPopupEvent";
    private static final String PARAMETER_ROW_POPUP_SETTER = "setOnPopupEvent";
    private static final String C_WIDGET_SET_OPAQUE = "setOpaque";
    private static final String C_WIDGET_SET_BACKGROUND = "setBackgroundColor";
    private static final String C_WIDGET_SET_PADDING = "setPadding";
    private static final String C_WIDGET_SET_SPACING = "setSpacing";
    private static final String C_WIDGET_SET_FONT_SIZE = "setFontSize";
    private static final String C_WIDGET_SET_TEXT_COLOR = "setTextColor";
    private static final String C_WIDGET_SET_TOOLTIP = "setToolTipText";
    private static final String C_WIDGET_REPAINT = "repaint";
    private static final String C_WIDGET_REVALIDATE = "revalidate";
    private static final String C_CONTAINER_ADD = "unaryPlus";
    private static final String C_CONTAINER_REMOVE_ALL = "removeAll";
    private static final String C_WIDGET_GET_COMPONENT = "getJComponent";
    private static final String BORDER_PANE_GET_TOP = "getTop";
    private static final String BORDER_PANE_SET_TOP = "setTop";
    private static final String PARAMETER_LABEL_GETTER = "getJLabel";
    private static final String PANEL_BACKGROUND_KEY = "Panel.background";
    private static final String DIAGNOSTIC_COMPONENT = "physics-editor";
    private static final String LOG_REFRESH_FAILED = "Physics parameter panel surface refresh failed safely";
    private static final String LOG_REMOVE_FAILED = "Physics parameter panel surface removal failed safely";
    private static final String EMPTY_TEXT = "";
    private static final String SIGNATURE_NONE = "none";
    private static final String SIGNATURE_EMPTY = "empty";
    private static final String SIGNATURE_FIELD_SEPARATOR = ":";

    private static final long INTERACTION_EVENT_MASK = AWTEvent.MOUSE_EVENT_MASK
            | AWTEvent.MOUSE_MOTION_EVENT_MASK
            | AWTEvent.MOUSE_WHEEL_EVENT_MASK
            | AWTEvent.KEY_EVENT_MASK;
    private static final long HIERARCHY_WATCH_FLAGS =
            HierarchyEvent.DISPLAYABILITY_CHANGED | HierarchyEvent.PARENT_CHANGED | HierarchyEvent.SHOWING_CHANGED;
    private static final float INITIAL_ROW_VALUE = 0.0F;
    private static final int OUTER_PADDING = 4;
    private static final int SECTION_PADDING_X = 4;
    private static final int SECTION_PADDING_Y = 3;
    private static final int SECTION_GAP = 3;
    private static final int ROW_GAP = 1;
    private static final int TITLE_FONT_SIZE = 12;
    private static final float DARK_LUMINANCE_THRESHOLD = 0.5F;
    private static final float LUMINANCE_RED_WEIGHT = 0.299F;
    private static final float LUMINANCE_GREEN_WEIGHT = 0.587F;
    private static final float LUMINANCE_BLUE_WEIGHT = 0.114F;
    private static final float MAX_COLOR_VALUE = 255.0F;

    private static final Color LIGHT_NEUTRAL_BG = new Color(0xE8E8E8);
    private static final Color LIGHT_NEUTRAL_TEXT = new Color(0x222222);
    private static final Color LIGHT_WARM_BG = new Color(0xFFE0B2);
    private static final Color LIGHT_WARM_TEXT = new Color(0x4A2C00);
    private static final Color LIGHT_COOL_BG = new Color(0xCCE5FF);
    private static final Color LIGHT_COOL_TEXT = new Color(0x0D3153);
    private static final Color LIGHT_POSITIVE_BG = new Color(0xD2EFD8);
    private static final Color LIGHT_POSITIVE_TEXT = new Color(0x123D22);
    private static final Color LIGHT_OUTER_BG = new Color(0xF2F2F2);

    private static final Color DARK_NEUTRAL_BG = new Color(0x383A40);
    private static final Color DARK_NEUTRAL_TEXT = new Color(0xE6E6E6);
    private static final Color DARK_WARM_BG = new Color(0x5A4020);
    private static final Color DARK_WARM_TEXT = new Color(0xFFE8C2);
    private static final Color DARK_COOL_BG = new Color(0x1E3D5A);
    private static final Color DARK_COOL_TEXT = new Color(0xDCEEFF);
    private static final Color DARK_POSITIVE_BG = new Color(0x21452D);
    private static final Color DARK_POSITIVE_TEXT = new Color(0xD9F6E0);
    private static final Color DARK_OUTER_BG = new Color(0x2B2D30);

    private final Object parameterPanel;
    private final Object attributeOwner;
    private final Method modelGetter;
    private final Object borderPane;
    private final ClassLoader loader;
    private final Palette palette;
    private final Runnable onClosed;
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final List<Consumer<PhysicsSimulatorParameterState>> stateListeners = new CopyOnWriteArrayList<>();
    private final List<RowHandle> rows = new ArrayList<>();
    private final List<Container> observedContainers = new ArrayList<>();

    private final HierarchyListener hierarchyListener = this::handleHierarchyChanged;
    private final ContainerListener containerListener = new ContainerAdapter() {
        @Override
        public void componentAdded(final ContainerEvent event) {
            if (!closed && !rendering) {
                requestRefresh();
            }
        }

        @Override
        public void componentRemoved(final ContainerEvent event) {
            if (!closed && !rendering) {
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
                close();
            }
        }
    };
    private final AWTEventListener awtEventListener = this::handleAwtEvent;

    private final Object slotLock = new Object();
    private Component observedComponent;
    private volatile Window boundWindow;
    private boolean awtListenerInstalled;
    private boolean rendering;
    private Object slotRoot;
    private SlotAttachment activeAttachment;
    private volatile PhysicsSimulatorParameterState latestState = PhysicsSimulatorParameterState.EMPTY;
    private Object cachedModel;
    private Object settingsSet;
    private Object parameterSet;
    private Map<String, String> parameterIdsByGuid = Map.of();
    private String lastRowGeneration;
    private boolean everDisplayable;
    private boolean failureReported;
    private volatile boolean closed;

    private NativePhysicsParameterPanelSurface(
            final Object parameterPanel,
            final Object attributeOwner,
            final Method modelGetter,
            final Object borderPane,
            final Runnable onClosed) {
        this.parameterPanel = parameterPanel;
        this.attributeOwner = attributeOwner;
        this.modelGetter = modelGetter;
        this.borderPane = borderPane;
        this.loader = parameterPanel.getClass().getClassLoader();
        this.palette = paletteFor(UIManager.getColor(PANEL_BACKGROUND_KEY));
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
    }

    /**
     * Wraps a newly constructed native Physics Simulator parameter list panel.
     *
     * @param parameterPanel native panel instance
     * @param onClosed callback invoked once when the surface closes
     * @return live surface handle, or {@code null} for non-simulator panels
     */
    public static NativePhysicsParameterPanelSurface tryCreate(final Object parameterPanel, final Runnable onClosed) {
        if (parameterPanel == null
                || !PARAMETER_PANEL_CLASS.equals(parameterPanel.getClass().getName())) {
            return null;
        }
        if (!SwingUtilities.isEventDispatchThread()) {
            return null;
        }
        try {
            final Object owner = findSimulatorOwner(parameterPanel);
            if (owner == null) {
                return null;
            }
            final Method borderPaneGetter = findNoArgMethod(parameterPanel.getClass(), BORDER_PANE_CLASS);
            final Method modelGetter = findNoArgMethod(owner.getClass(), MODEL_CLASS);
            if (borderPaneGetter == null || modelGetter == null) {
                return null;
            }
            final Object borderPane = borderPaneGetter.invoke(parameterPanel);
            if (borderPane == null) {
                return null;
            }
            final NativePhysicsParameterPanelSurface surface =
                    new NativePhysicsParameterPanelSurface(parameterPanel, owner, modelGetter, borderPane, onClosed);
            surface.installListenersOnEdt();
            return surface;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /** Schedules one coalesced EDT refresh pass if the surface is open. */
    public void requestRefresh() {
        if (closed) {
            return;
        }
        if (refreshPending.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                refreshPending.set(false);
                refreshSafely();
            });
        }
    }

    @Override
    public String surfaceId() {
        return HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID;
    }

    @Override
    public Registration attachSectionedContent(
            final SlotPosition position,
            final List<HostPanelSection> sections,
            final Consumer<String> onSectionHeaderClick) {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(sections, "sections");
        if (position != SlotPosition.TOP) {
            throw new UnsupportedOperationException("physics simulator parameter panel only supports SlotPosition.TOP");
        }
        if (closed) {
            return () -> {};
        }
        final SlotAttachment attachment = new SlotAttachment(List.copyOf(sections), onSectionHeaderClick);
        synchronized (slotLock) {
            if (closed) {
                return () -> {};
            }
            activeAttachment = attachment;
        }
        EdtDispatch.post("physics panel slot attach", () -> renderAttachmentSafely(attachment));
        requestRefresh();
        return () -> detachAttachment(attachment);
    }

    @Override
    public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(sections, "sections");
        final SlotAttachment target;
        synchronized (slotLock) {
            if (closed || activeAttachment == null) {
                return;
            }
            activeAttachment.sections = List.copyOf(sections);
            target = activeAttachment;
        }
        EdtDispatch.post("physics panel slot update", () -> renderAttachmentSafely(target));
    }

    @Override
    public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
        return closed ? Optional.empty() : Optional.of(latestState);
    }

    @Override
    public Registration subscribePhysicsParameterState(final Consumer<PhysicsSimulatorParameterState> listener) {
        Objects.requireNonNull(listener, "listener");
        if (closed) {
            return () -> {};
        }
        stateListeners.add(listener);
        listener.accept(latestState);
        requestRefresh();
        return () -> stateListeners.remove(listener);
    }

    /**
     * Reports whether a plugin currently holds an attached slot on this surface.
     *
     * @return {@code true} when a plugin attachment is currently mounted
     */
    public boolean hasAttachedContent() {
        synchronized (slotLock) {
            return activeAttachment != null;
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        if (!SwingUtilities.isEventDispatchThread()) {
            EdtDispatch.post("physics panel surface close", this::close);
            return;
        }
        if (closed) {
            return;
        }
        closed = true;
        refreshPending.set(false);
        detachListenersOnEdt();
        stateListeners.clear();
        rows.clear();
        synchronized (slotLock) {
            activeAttachment = null;
        }
        removeSlotRootOnEdt();
        onClosed.run();
    }

    private void installListenersOnEdt() {
        final Object panelComponent = ReflectAccess.tryInvokeZeroArg(borderPane, C_WIDGET_GET_COMPONENT);
        if (panelComponent instanceof Component swingComponent) {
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
        final Object rawPanelComponent = ReflectAccess.tryInvokeZeroArg(parameterPanel, C_WIDGET_GET_COMPONENT);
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

    private void attachContainerListener(final Container container) {
        for (final Container existing : observedContainers) {
            if (existing == container) {
                return;
            }
        }
        observedContainers.add(container);
        container.addContainerListener(containerListener);
    }

    private void detachListenersOnEdt() {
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

    private void handleHierarchyChanged(final HierarchyEvent event) {
        if (closed) {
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
            close();
        } else {
            rebindWindowOnEdt();
        }
    }

    @SuppressWarnings("ReferenceEquality")
    private void rebindWindowOnEdt() {
        if (closed || observedComponent == null) {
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

    @SuppressWarnings("ReferenceEquality")
    private void handleAwtEvent(final AWTEvent event) {
        if (closed || !hasActiveConsumer()) {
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
        if (event instanceof MouseEvent mouseEvent && mouseEvent.getID() == MouseEvent.MOUSE_MOVED) {
            return;
        }
        requestRefresh();
    }

    private boolean hasActiveConsumer() {
        if (!stateListeners.isEmpty()) {
            return true;
        }
        synchronized (slotLock) {
            return activeAttachment != null;
        }
    }

    @SuppressWarnings("ReferenceEquality")
    private void detachAttachment(final SlotAttachment attachment) {
        final boolean shouldClear;
        synchronized (slotLock) {
            shouldClear = activeAttachment == attachment;
            if (shouldClear) {
                activeAttachment = null;
            }
        }
        if (shouldClear) {
            EdtDispatch.post("physics panel slot detach", this::removeSlotRootOnEdt);
        }
    }

    private void removeSlotRootOnEdt() {
        rows.clear();
        final Object root = slotRoot;
        slotRoot = null;
        if (root == null) {
            return;
        }
        try {
            if (invoke(borderPane, BORDER_PANE_GET_TOP) == root) {
                invoke(borderPane, BORDER_PANE_SET_TOP, (Object) null);
                invoke(borderPane, C_WIDGET_REVALIDATE);
                invoke(borderPane, C_WIDGET_REPAINT);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REMOVE_FAILED, failure);
        }
    }

    private void refreshSafely() {
        if (closed) {
            return;
        }
        try {
            refresh();
            failureReported = false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (!failureReported) {
                failureReported = true;
                dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REFRESH_FAILED, failure);
            }
        }
    }

    private void refresh() throws Exception {
        if (!SwingUtilities.isEventDispatchThread()) {
            return;
        }
        final Object panelComponent = observedComponent != null
                ? observedComponent
                : ReflectAccess.tryInvokeZeroArg(borderPane, C_WIDGET_GET_COMPONENT);
        if (panelComponent instanceof Component swingComponent && swingComponent.isDisplayable()) {
            everDisplayable = true;
        } else if (everDisplayable) {
            close();
            return;
        }
        if (!hasActiveConsumer()) {
            return;
        }
        final Object model = modelGetter.invoke(attributeOwner);
        if (model == null) {
            return;
        }
        if (model != cachedModel) {
            cachedModel = model;
            final Object source = invoke(model, GET_SOURCE);
            settingsSet = source == null ? null : invoke(source, PHYSICS_SETTINGS_SET_GETTER);
            parameterSet = invoke(model, PARAMETER_SET_GETTER);
            parameterIdsByGuid = readParameterIds(parameterSet);
            lastRowGeneration = null;
        }
        final PhysicsSimulatorParameterState nextState = readSimulatorState();
        if (!nextState.equals(latestState)) {
            latestState = nextState;
            for (final Consumer<PhysicsSimulatorParameterState> listener : stateListeners) {
                listener.accept(nextState);
            }
        }
        final String rowGeneration = sourceGenerationSignature();
        if (!rowGeneration.equals(lastRowGeneration)) {
            lastRowGeneration = rowGeneration;
            final SlotAttachment current;
            synchronized (slotLock) {
                current = activeAttachment;
            }
            if (current != null) {
                renderAttachmentOnEdt(current);
            }
        }
        repaintChangedRows();
    }

    private PhysicsSimulatorParameterState readSimulatorState() {
        if (settingsSet == null) {
            return PhysicsSimulatorParameterState.EMPTY;
        }
        final Object selected = invoke(settingsSet, SELECTED_PHYSICS_SETTING_GETTER);
        final String selectedGuid = guidText(selected);
        String selectedGroupName = EMPTY_TEXT;
        final Set<String> inputParameterIds = new LinkedHashSet<>();
        final Set<String> outputParameterIds = new LinkedHashSet<>();
        for (final Object group : asList(invoke(settingsSet, GET_SOURCES))) {
            if (group == null) {
                continue;
            }
            final String groupGuid = guidText(invoke(group, GROUP_GUID_GETTER));
            final String groupName = NativePhysicsSimulatorBridge.groupNameOf(group);
            final String groupId = NativePhysicsSimulatorBridge.groupIdOf(group);
            if (selectedGuid.equals(groupGuid)) {
                selectedGroupName = groupName.isBlank() ? groupId : groupName;
                for (final Object input : asList(invoke(group, GET_INPUTS))) {
                    if (input == null) {
                        continue;
                    }
                    final String parameterId = parameterIdsByGuid.get(guidValue(invoke(input, GET_SOURCE)));
                    if (parameterId != null) {
                        inputParameterIds.add(parameterId);
                    }
                }
            }
            for (final Object output : asList(invoke(group, GET_OUTPUTS))) {
                if (output == null) {
                    continue;
                }
                final String parameterId = parameterIdsByGuid.get(guidValue(invoke(output, OUTPUT_DESTINATION_GETTER)));
                if (parameterId != null) {
                    outputParameterIds.add(parameterId);
                }
            }
        }
        return new PhysicsSimulatorParameterState(
                selectedGroupName, List.copyOf(inputParameterIds), List.copyOf(outputParameterIds));
    }

    @SuppressWarnings("ReferenceEquality")
    private void renderAttachmentSafely(final SlotAttachment attachment) {
        if (closed) {
            return;
        }
        synchronized (slotLock) {
            if (activeAttachment != attachment) {
                return;
            }
        }
        try {
            renderAttachmentOnEdt(attachment);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REFRESH_FAILED, failure);
        }
    }

    private void renderAttachmentOnEdt(final SlotAttachment attachment) throws Exception {
        rendering = true;
        try {
            if (slotRoot == null) {
                if (invoke(borderPane, BORDER_PANE_GET_TOP) != null) {
                    return;
                }
                slotRoot = createSlotRoot();
                invoke(borderPane, BORDER_PANE_SET_TOP, slotRoot);
            }
            final RowIndex rowIndex = RowIndex.read(parameterPanel);
            invoke(slotRoot, C_CONTAINER_REMOVE_ALL);
            rows.clear();
            for (final HostPanelSection section : attachment.sections) {
                addSection(section, rowIndex, attachment.onHeaderClick);
            }
            invoke(slotRoot, C_WIDGET_REVALIDATE);
            invoke(slotRoot, C_WIDGET_REPAINT);
            invoke(borderPane, C_WIDGET_REVALIDATE);
            invoke(borderPane, C_WIDGET_REPAINT);
        } finally {
            rendering = false;
        }
    }

    private void addSection(
            final HostPanelSection section, final RowIndex rowIndex, final Consumer<String> onHeaderClick)
            throws Exception {
        final ToneColors colors = palette.colorsFor(section.tone());
        final Object container = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(container, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(container, C_WIDGET_SET_BACKGROUND, toCColor(colors.background()));
        invoke(
                container,
                C_WIDGET_SET_PADDING,
                newInsets(SECTION_PADDING_Y, SECTION_PADDING_X, SECTION_PADDING_Y, SECTION_PADDING_X));
        invoke(container, C_WIDGET_SET_SPACING, Integer.valueOf(ROW_GAP));
        final Object titleLabel = createLabel(section.title(), colors.text(), section.tooltip());
        if (section.clickableHeader() && onHeaderClick != null) {
            invoke(
                    container,
                    C_CONTAINER_ADD,
                    createClickableHeaderBar(titleLabel, () -> onHeaderClick.accept(section.id())));
        } else {
            invoke(container, C_CONTAINER_ADD, titleLabel);
        }
        for (final HostPanelItem item : section.items()) {
            if (item instanceof HostPanelItem.Text textItem) {
                invoke(container, C_CONTAINER_ADD, createLabel(textItem.text(), colors.text(), textItem.tooltip()));
            } else if (item instanceof HostPanelItem.NativeParameterRow rowItem && rowIndex != null) {
                final RowSource source = rowIndex.byParameterId().get(rowItem.parameterId());
                if (source == null) {
                    continue;
                }
                final Object duplicate = source.duplicate();
                if (duplicate != null) {
                    final float value = readFloat(invoke(source.data(), ROW_VALUE_GETTER), INITIAL_ROW_VALUE);
                    rows.add(new RowHandle(source.data(), duplicate, value));
                    invoke(container, C_CONTAINER_ADD, duplicate);
                }
            }
        }
        invoke(slotRoot, C_CONTAINER_ADD, container);
    }

    private Object createClickableHeaderBar(final Object titleLabel, final Runnable onClick) {
        final Object titleBar = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(titleBar, C_WIDGET_SET_OPAQUE, Boolean.FALSE);
        invoke(titleBar, C_CONTAINER_ADD, titleLabel);
        final Set<Component> targets = Collections.newSetFromMap(new IdentityHashMap<>());
        addComponentTarget(targets, ReflectAccess.tryInvokeZeroArg(titleLabel, PARAMETER_LABEL_GETTER));
        addComponentTarget(targets, ReflectAccess.tryInvokeZeroArg(titleLabel, C_WIDGET_GET_COMPONENT));
        addComponentTarget(targets, ReflectAccess.tryInvokeZeroArg(titleBar, C_WIDGET_GET_COMPONENT));
        for (final Component target : targets) {
            attachClick(target, onClick);
        }
        return titleBar;
    }

    private static void addComponentTarget(final Set<Component> targets, final Object candidate) {
        if (candidate instanceof Component component) {
            targets.add(component);
        }
    }

    private static void attachClick(final Component component, final Runnable onClick) {
        component.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        component.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) {
                    onClick.run();
                }
            }
        });
    }

    private Object createSlotRoot() {
        final Object root = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(root, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(root, C_WIDGET_SET_BACKGROUND, toCColor(palette.outerBackground()));
        invoke(root, C_WIDGET_SET_PADDING, newInsets(OUTER_PADDING, OUTER_PADDING, OUTER_PADDING, OUTER_PADDING));
        invoke(root, C_WIDGET_SET_SPACING, Integer.valueOf(SECTION_GAP));
        return root;
    }

    private Object createLabel(final String text, final Color color, final String tooltip) {
        final Object label = newInstance(type(loader, C_LABEL_CLASS), new Class<?>[] {String.class}, text);
        invoke(label, C_WIDGET_SET_TEXT_COLOR, toCColor(color));
        if (tooltip != null) {
            invoke(label, C_WIDGET_SET_TOOLTIP, tooltip);
        }
        invoke(label, C_WIDGET_SET_FONT_SIZE, Integer.valueOf(TITLE_FONT_SIZE));
        final Object swingLabel = ReflectAccess.tryInvokeZeroArg(label, PARAMETER_LABEL_GETTER);
        if (swingLabel instanceof javax.swing.JLabel jLabel && jLabel.getFont() != null) {
            jLabel.setFont(jLabel.getFont().deriveFont(Font.BOLD, (float) TITLE_FONT_SIZE));
        }
        return label;
    }

    private void repaintChangedRows() {
        boolean changed = false;
        for (final RowHandle row : rows) {
            final float value = readFloat(invoke(row.sourceData, ROW_VALUE_GETTER), row.lastValue());
            if (Float.compare(value, row.lastValue()) != 0) {
                row.lastValue(value);
                changed = true;
            }
        }
        if (changed) {
            for (final RowHandle row : rows) {
                invoke(row.widget, C_WIDGET_REPAINT);
            }
        }
    }

    private String sourceGenerationSignature() {
        final Object value = ReflectAccess.readField(parameterPanel, ROW_PANES_FIELD);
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

    private Map<String, String> readParameterIds(final Object parameterSet) {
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

    private static String parameterIdString(final Object parameter) {
        final Object id = invoke(parameter, PARAMETER_ID_GETTER);
        if (id == null) {
            return EMPTY_TEXT;
        }
        final String text = invokeString(id, ID_STRING);
        return text.isBlank() ? id.toString() : text;
    }

    private static String invokeString(final Object target, final String getter) {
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

    private Object toCColor(final Color color) {
        return newInstance(type(loader, C_COLOR_CLASS), new Class<?>[] {Color.class}, color);
    }

    private Object newInsets(final int top, final int left, final int bottom, final int right) {
        return newInstance(
                type(loader, C_INSETS_CLASS),
                new Class<?>[] {int.class, int.class, int.class, int.class},
                Integer.valueOf(top),
                Integer.valueOf(left),
                Integer.valueOf(bottom),
                Integer.valueOf(right));
    }

    private static List<Object> readFieldList(final Object target, final String name) throws Exception {
        final Field field = ReflectAccess.findField(target.getClass(), name);
        if (field == null) {
            return null;
        }
        final Object value = field.get(target);
        return value instanceof List<?> list ? new ArrayList<>(list) : null;
    }

    private static Object findSimulatorOwner(final Object parameterPanel) {
        for (final Field field : parameterPanel.getClass().getDeclaredFields()) {
            try {
                ReflectAccess.open(field);
                final Object value = field.get(parameterPanel);
                if (value != null
                        && SIMULATOR_ATTRIBUTE_OWNER_CLASS.equals(
                                value.getClass().getName())) {
                    return value;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Non-openable fields cannot hold the simulator attribute owner.
            }
        }
        return null;
    }

    private static Method findNoArgMethod(final Class<?> type, final String returnTypeName) {
        for (final Method method : type.getMethods()) {
            if (method.getParameterCount() == 0
                    && returnTypeName.equals(method.getReturnType().getName())) {
                return ReflectAccess.open(method);
            }
        }
        return null;
    }

    private static String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return EMPTY_TEXT;
        }
        final Object value = ReflectAccess.tryInvokeZeroArg(rawGuid, GUID_UUID_GETTER);
        return value instanceof String text ? text : rawGuid.toString();
    }

    private static Palette paletteFor(final Color panelBackground) {
        final Color base = panelBackground == null ? LIGHT_OUTER_BG : panelBackground;
        final boolean dark = luminance(base) < DARK_LUMINANCE_THRESHOLD;
        if (dark) {
            return new Palette(
                    DARK_OUTER_BG,
                    new ToneColors(DARK_NEUTRAL_BG, DARK_NEUTRAL_TEXT),
                    new ToneColors(DARK_WARM_BG, DARK_WARM_TEXT),
                    new ToneColors(DARK_COOL_BG, DARK_COOL_TEXT),
                    new ToneColors(DARK_POSITIVE_BG, DARK_POSITIVE_TEXT));
        }
        return new Palette(
                LIGHT_OUTER_BG,
                new ToneColors(LIGHT_NEUTRAL_BG, LIGHT_NEUTRAL_TEXT),
                new ToneColors(LIGHT_WARM_BG, LIGHT_WARM_TEXT),
                new ToneColors(LIGHT_COOL_BG, LIGHT_COOL_TEXT),
                new ToneColors(LIGHT_POSITIVE_BG, LIGHT_POSITIVE_TEXT));
    }

    private static float luminance(final Color color) {
        return (LUMINANCE_RED_WEIGHT * color.getRed()
                        + LUMINANCE_GREEN_WEIGHT * color.getGreen()
                        + LUMINANCE_BLUE_WEIGHT * color.getBlue())
                / MAX_COLOR_VALUE;
    }

    private record ToneColors(Color background, Color text) {}

    private record Palette(
            Color outerBackground, ToneColors neutral, ToneColors warm, ToneColors cool, ToneColors positive) {
        private ToneColors colorsFor(final SectionTone tone) {
            return switch (tone) {
                case NEUTRAL -> neutral;
                case ACCENT_WARM -> warm;
                case ACCENT_COOL -> cool;
                case ACCENT_POSITIVE -> positive;
            };
        }
    }

    private static final class SlotAttachment {
        private volatile List<HostPanelSection> sections;
        private final Consumer<String> onHeaderClick;

        private SlotAttachment(final List<HostPanelSection> sections, final Consumer<String> onHeaderClick) {
            this.sections = sections;
            this.onHeaderClick = onHeaderClick;
        }
    }

    private static final class RowHandle {
        private final Object sourceData;
        private final Object widget;
        private float lastValue;

        private RowHandle(final Object sourceData, final Object widget, final float lastValue) {
            this.sourceData = sourceData;
            this.widget = widget;
            this.lastValue = lastValue;
        }

        private float lastValue() {
            return lastValue;
        }

        private void lastValue(final float value) {
            this.lastValue = value;
        }
    }

    private record RowSource(Object data, Object originalPane) {
        private Object duplicate() throws Exception {
            final Class<?> paneClass = originalPane.getClass();
            Constructor<?> constructor = null;
            for (final Constructor<?> candidate : paneClass.getDeclaredConstructors()) {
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
            for (final Field field : paneClass.getDeclaredFields()) {
                if (modelType.equals(field.getType())) {
                    modelField = field;
                    break;
                }
            }
            if (modelField == null) {
                return null;
            }
            ReflectAccess.open(modelField);
            final Object model = modelField.get(originalPane);
            ReflectAccess.open(constructor);
            final Object duplicate = constructor.newInstance(model);
            invoke(duplicate, C_WIDGET_SET_OPAQUE, Boolean.FALSE);
            final Object popup = ReflectAccess.tryInvokeZeroArg(originalPane, PARAMETER_ROW_POPUP_GETTER);
            if (popup != null) {
                invoke(duplicate, PARAMETER_ROW_POPUP_SETTER, popup);
            }
            return duplicate;
        }
    }

    private record RowIndex(Map<String, RowSource> byParameterId) {
        private static RowIndex read(final Object parameterPanel) throws Exception {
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
}

package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_GET_TOP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.BORDER_PANE_SET_TOP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_CONTAINER_ADD;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_CONTAINER_REMOVE_ALL;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_VBOX_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_GET_COMPONENT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_REPAINT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_REVALIDATE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_BACKGROUND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_OPAQUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_PADDING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.C_WIDGET_SET_SPACING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.DIAGNOSTIC_COMPONENT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.EMPTY_TEXT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.GROUP_GUID_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.INITIAL_ROW_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.MODEL_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.OUTER_PADDING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.OUTPUT_DESTINATION_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.PARAMETER_LABEL_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.PARAMETER_PANEL_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.ROW_GAP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.ROW_VALUE_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_GAP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_PADDING_X;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SECTION_PADDING_Y;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.SELECTED_PHYSICS_SETTING_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.createGraphHost;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.createLabel;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.findNoArgMethod;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.findSimulatorOwner;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.guidText;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.newInsets;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.readParameterIds;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.repaintChangedRows;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.sourceGenerationSignature;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.toCColor;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.PARAMETER_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.PHYSICS_SETTINGS_SET_GETTER;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.guidValue;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.PanelEventBridge;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.RowHandle;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.RowIndex;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport.RowSource;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SectionTone;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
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

    private static final String LOOK_AND_FEEL_PROPERTY = "lookAndFeel";
    private static final String LOG_REFRESH_FAILED = "Physics parameter panel surface refresh failed safely";
    private static final String LOG_REMOVE_FAILED = "Physics parameter panel surface removal failed safely";
    private static final String INTERNAL_OWNER_ID = "turboism.runtime.physics-parameter-panel-surface";
    /** Operation identifier recorded for physics parameter-state subscriber failures. */
    public static final String PARAMETER_STATE_OPERATION_ID = "cubism.physics.panel.parameter-state.observe";

    private record ParameterStateChangedEvent(
            NativePhysicsParameterPanelSurface source, PhysicsSimulatorParameterState state)
            implements EventBus.TurboismEvent {}

    private final Object parameterPanel;
    private final Object attributeOwner;
    private final Method modelGetter;
    private final Object borderPane;
    private final ClassLoader loader;
    private final Runnable onClosed;
    private final AtomicBoolean themeRefreshPending = new AtomicBoolean();
    private final Object listenerLock = new Object();
    private final List<StateListenerBinding> stateListeners = new ArrayList<>();
    private final List<RowHandle> rows = new ArrayList<>();
    private final List<PhysicsResponseGraphCanvas> graphCanvases = new ArrayList<>();
    private final PanelEventBridge eventBridge;
    private volatile RuntimeEventBroker eventBroker;
    private Registration physicsSettingsLifecycleSubscription;

    private final PropertyChangeListener lookAndFeelListener = this::handleLookAndFeelChanged;

    private final Object slotLock = new Object();
    private boolean lookAndFeelListenerInstalled;
    private boolean rendering;
    private Object slotRoot;
    private final Map<AttachmentHandle, SlotAttachment> attachments = new LinkedHashMap<>();
    private volatile PhysicsSimulatorParameterState latestState = PhysicsSimulatorParameterState.EMPTY;
    private Object cachedModel;
    private Object settingsSet;
    private Object parameterSet;
    private Map<String, String> parameterIdsByGuid = Map.of();
    private String lastRowGeneration;
    private volatile Boolean lastRenderedDark;
    private String lastRenderedRowGeneration;
    private List<List<HostPanelSection>> lastRenderedSectionsByAttachment;
    private List<Consumer<String>> lastRenderedClickHandlers;
    private boolean failureReported;
    private volatile boolean closed;

    private NativePhysicsParameterPanelSurface(
            final Object parameterPanel,
            final Object attributeOwner,
            final Method modelGetter,
            final Object borderPane,
            final Runnable onClosed,
            final RuntimeEventBroker eventBroker) {
        this.parameterPanel = parameterPanel;
        this.attributeOwner = attributeOwner;
        this.modelGetter = modelGetter;
        this.borderPane = borderPane;
        this.loader = parameterPanel.getClass().getClassLoader();
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        this.eventBroker = eventBroker != null ? eventBroker : RuntimeEventBroker.synchronousOnly();
        this.eventBridge = new PanelEventBridge(
                () -> closed,
                () -> rendering,
                this::hasActiveConsumer,
                this::refreshSafely,
                this::syncRowsOnDragSafely,
                this::close);
        synchronized (listenerLock) {
            rebindPhysicsSettingsLifecycleLocked(this.eventBroker);
        }
    }

    /**
     * Wraps a newly constructed native Physics Simulator parameter list panel.
     *
     * @param parameterPanel native panel instance
     * @param onClosed callback invoked once when the surface closes
     * @return live surface handle, or {@code null} for non-simulator panels
     */
    public static NativePhysicsParameterPanelSurface tryCreate(final Object parameterPanel, final Runnable onClosed) {
        return tryCreate(parameterPanel, onClosed, RuntimeEventBroker.synchronousOnly());
    }

    /**
     * Wraps a newly constructed native Physics Simulator parameter list panel using the supplied
     * {@link RuntimeEventBroker} for parameter-state notifications.
     *
     * @param parameterPanel native panel instance
     * @param onClosed callback invoked once when the surface closes
     * @param eventBroker runtime event broker for parameter-state fanout
     * @return live surface handle, or {@code null} for non-simulator panels
     */
    public static NativePhysicsParameterPanelSurface tryCreate(
            final Object parameterPanel, final Runnable onClosed, final RuntimeEventBroker eventBroker) {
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
            final Object borderPane = HostHandleBinder.invokeMethod(borderPaneGetter, parameterPanel);
            if (borderPane == null) {
                return null;
            }
            final NativePhysicsParameterPanelSurface surface = new NativePhysicsParameterPanelSurface(
                    parameterPanel, owner, modelGetter, borderPane, onClosed, eventBroker);
            surface.installListenersOnEdt();
            return surface;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Attaches the live {@link RuntimeEventBroker} for parameter-state fanout, rebinding any
     * active subscriptions seamlessly.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        synchronized (listenerLock) {
            if (closed || eventBroker == broker) {
                return;
            }
            eventBroker = broker;
            rebindPhysicsSettingsLifecycleLocked(broker);
            for (final StateListenerBinding binding : stateListeners) {
                binding.rebindLocked(broker);
            }
        }
    }

    private void rebindPhysicsSettingsLifecycleLocked(final RuntimeEventBroker broker) {
        if (physicsSettingsLifecycleSubscription != null) {
            physicsSettingsLifecycleSubscription.close();
            physicsSettingsLifecycleSubscription = null;
        }
        if (closed || broker == null) {
            return;
        }
        final PluginEventOwnerKey owner = broker.pluginOwner(INTERNAL_OWNER_ID);
        physicsSettingsLifecycleSubscription = broker.subscribeInternal(
                owner, PhysicsSettingsLifecycleEvent.After.class, EventPriority.NORMAL, event -> {
                    if (!closed && event != null && event.succeeded()) {
                        requestRefresh();
                    }
                });
    }

    /** Schedules one coalesced EDT refresh pass if the surface is open. */
    public void requestRefresh() {
        eventBridge.requestRefresh();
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
        final AttachmentHandle handle = new AttachmentHandle();
        synchronized (slotLock) {
            if (closed) {
                return () -> {};
            }
            attachments.put(handle, attachment);
        }
        EdtDispatch.post("physics panel slot attach", this::renderAllAttachmentsSafely);
        requestRefresh();
        return handle;
    }

    @Override
    public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(sections, "sections");
        final List<HostPanelSection> immutableSections = List.copyOf(sections);
        final boolean dark = TurboismThemeTokens.isDark();
        synchronized (slotLock) {
            if (closed) {
                return;
            }
            final SlotAttachment target = attachments.get(handle);
            if (target == null) {
                return;
            }
            if (target.sections.equals(immutableSections)
                    && lastRenderedDark != null
                    && lastRenderedDark.booleanValue() == dark) {
                return;
            }
            target.sections = immutableSections;
        }
        EdtDispatch.post("physics panel slot update", this::renderAllAttachmentsSafely);
    }

    @Override
    public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
        return closed ? Optional.empty() : Optional.of(latestState);
    }

    @Override
    public Registration subscribePhysicsParameterState(final Consumer<PhysicsSimulatorParameterState> listener) {
        return subscribePhysicsParameterStateInternal(null, listener);
    }

    /**
     * Subscribes a plugin-owned simulator parameter state listener bound to {@code owner} with
     * failure attribution under {@link #PARAMETER_STATE_OPERATION_ID}.
     *
     * @param owner calling plugin event owner key, never {@code null}
     * @param listener parameter state listener, never {@code null}
     * @return registration handle that detaches the listener when closed
     */
    public Registration subscribePhysicsParameterState(
            final PluginEventOwnerKey owner, final Consumer<PhysicsSimulatorParameterState> listener) {
        return subscribePhysicsParameterStateInternal(Objects.requireNonNull(owner, "owner"), listener);
    }

    private Registration subscribePhysicsParameterStateInternal(
            final PluginEventOwnerKey owner, final Consumer<PhysicsSimulatorParameterState> listener) {
        Objects.requireNonNull(listener, "listener");
        final StateListenerBinding binding =
                new StateListenerBinding(this, owner, owner != null ? PARAMETER_STATE_OPERATION_ID : null, listener);
        synchronized (listenerLock) {
            if (closed) {
                return () -> {};
            }
            binding.rebindLocked(eventBroker);
            stateListeners.add(binding);
        }
        listener.accept(latestState);
        requestRefresh();
        return () -> {
            synchronized (listenerLock) {
                if (stateListeners.remove(binding)) {
                    binding.closeLocked();
                }
            }
        };
    }

    /**
     * Reports whether a plugin currently holds an attached slot on this surface.
     *
     * @return {@code true} when a plugin attachment is currently mounted
     */
    public boolean hasAttachedContent() {
        synchronized (slotLock) {
            return !attachments.isEmpty();
        }
    }

    /**
     * Resolves the backing {@code CPhysicsSettingsSourceSet} from the simulator model owner without
     * scanning group lists or mutating UI state.
     *
     * @return the native physics settings source set, or {@code null} when unavailable
     */
    public Object resolvePhysicsSettingsSet() {
        try {
            final Object model = HostHandleBinder.invokeMethod(modelGetter, attributeOwner);
            if (model == null) {
                return null;
            }
            final Object modelSource = invoke(model, GET_SOURCE);
            return modelSource == null ? null : invoke(modelSource, PHYSICS_SETTINGS_SET_GETTER);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Reports whether this simulator panel ever became displayable inside a native window.
     *
     * @return {@code true} after the panel has been shown in a displayable window hierarchy
     */
    public boolean wasDisplayed() {
        return eventBridge.wasDisplayed();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        EdtDispatch.post("physics panel surface close", this::closeOnEdt);
    }

    private void closeOnEdt() {
        if (closed) {
            return;
        }
        closed = true;
        themeRefreshPending.set(false);
        detachListenersOnEdt();
        synchronized (listenerLock) {
            if (physicsSettingsLifecycleSubscription != null) {
                physicsSettingsLifecycleSubscription.close();
                physicsSettingsLifecycleSubscription = null;
            }
            for (final StateListenerBinding binding : stateListeners) {
                binding.closeLocked();
            }
            stateListeners.clear();
        }
        rows.clear();
        graphCanvases.clear();
        synchronized (slotLock) {
            attachments.clear();
        }
        removeSlotRootOnEdt();
        onClosed.run();
    }

    private void installListenersOnEdt() {
        eventBridge.installOnEdt(borderPane, null, parameterPanel);
        if (!lookAndFeelListenerInstalled) {
            UIManager.addPropertyChangeListener(lookAndFeelListener);
            lookAndFeelListenerInstalled = true;
        }
    }

    private void handleLookAndFeelChanged(final java.beans.PropertyChangeEvent event) {
        if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName()) && !closed) {
            requestThemeRefresh();
        }
    }

    private void requestThemeRefresh() {
        if (closed) {
            return;
        }
        if (themeRefreshPending.compareAndSet(false, true)) {
            EdtDispatch.postDeferred("native-physics-parameter-panel-surface", () -> {
                themeRefreshPending.set(false);
                if (closed) {
                    return;
                }
                final boolean hasAttachments;
                synchronized (slotLock) {
                    hasAttachments = !attachments.isEmpty();
                }
                if (hasAttachments) {
                    renderAllAttachmentsSafely();
                }
            });
        }
    }

    private void detachListenersOnEdt() {
        eventBridge.detachOnEdt();
        if (lookAndFeelListenerInstalled) {
            lookAndFeelListenerInstalled = false;
            UIManager.removePropertyChangeListener(lookAndFeelListener);
        }
    }

    private boolean hasActiveConsumer() {
        synchronized (listenerLock) {
            if (!stateListeners.isEmpty()) {
                return true;
            }
        }
        synchronized (slotLock) {
            return !attachments.isEmpty();
        }
    }

    private void detachAttachment(final AttachmentHandle handle) {
        final boolean removed;
        final boolean empty;
        synchronized (slotLock) {
            removed = attachments.remove(handle) != null;
            empty = attachments.isEmpty();
        }
        if (!removed) {
            return;
        }
        if (empty) {
            EdtDispatch.post("physics panel slot detach", this::removeSlotRootOnEdt);
        } else {
            EdtDispatch.post("physics panel slot detach", this::renderAllAttachmentsSafely);
        }
    }

    private void removeSlotRootOnEdt() {
        rows.clear();
        graphCanvases.clear();
        lastRenderedDark = null;
        lastRenderedRowGeneration = null;
        lastRenderedSectionsByAttachment = null;
        lastRenderedClickHandlers = null;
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

    private void syncRowsOnDragSafely() {
        if (closed || rendering || rows.isEmpty() || !SwingUtilities.isEventDispatchThread()) {
            return;
        }
        try {
            repaintChangedRows(rows);
            failureReported = false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (!failureReported) {
                failureReported = true;
                dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REFRESH_FAILED, failure);
            }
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
        final Object panelComponent = eventBridge.observedComponent() != null
                ? eventBridge.observedComponent()
                : HostHandleBinder.tryInvokeZeroArg(borderPane, C_WIDGET_GET_COMPONENT);
        if (!eventBridge.checkDisplayable(panelComponent)) {
            return;
        }
        if (!hasActiveConsumer()) {
            return;
        }
        final Object model = HostHandleBinder.invokeMethod(modelGetter, attributeOwner);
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
            eventBroker.publishRuntime(new ParameterStateChangedEvent(this, nextState));
        }
        final String rowGeneration = sourceGenerationSignature(parameterPanel);
        if (!rowGeneration.equals(lastRowGeneration)) {
            lastRowGeneration = rowGeneration;
            final List<SlotAttachment> snapshot = snapshotAttachments();
            if (!snapshot.isEmpty()) {
                renderAttachmentsOnEdt(snapshot);
            }
        }
        repaintChangedRows(rows);
    }

    private PhysicsSimulatorParameterState readSimulatorState() {
        if (settingsSet == null) {
            return PhysicsSimulatorParameterState.EMPTY;
        }
        final Object selected = invoke(settingsSet, SELECTED_PHYSICS_SETTING_GETTER);
        final String selectedGuid = guidText(selected);
        String selectedGroupName = EMPTY_TEXT;
        String selectedGroupId = EMPTY_TEXT;
        Object selectedGroupObject = null;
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
                selectedGroupObject = group;
                selectedGroupId = groupId;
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
        final String settingsRevision = PhysicsSettingsRevisionFingerprint.compute(
                settingsSet, selectedGroupObject, selectedGroupId, selectedGroupName, parameterIdsByGuid);
        return new PhysicsSimulatorParameterState(
                selectedGroupName,
                List.copyOf(inputParameterIds),
                List.copyOf(outputParameterIds),
                selectedGroupId,
                settingsRevision);
    }

    private List<SlotAttachment> snapshotAttachments() {
        synchronized (slotLock) {
            return attachments.isEmpty() ? List.of() : List.copyOf(attachments.values());
        }
    }

    private void renderAllAttachmentsSafely() {
        if (closed) {
            return;
        }
        final List<SlotAttachment> snapshot = snapshotAttachments();
        if (snapshot.isEmpty()) {
            removeSlotRootOnEdt();
            return;
        }
        try {
            renderAttachmentsOnEdt(snapshot);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(DIAGNOSTIC_COMPONENT, LOG_REFRESH_FAILED, failure);
        }
    }

    private void renderAttachmentsOnEdt(final List<SlotAttachment> snapshot) throws Exception {
        rendering = true;
        try {
            final boolean dark = TurboismThemeTokens.isDark();
            final String rowGeneration = sourceGenerationSignature(parameterPanel);
            final List<List<HostPanelSection>> currentSectionsByAttachment = new ArrayList<>(snapshot.size());
            final List<Consumer<String>> currentClickHandlers = new ArrayList<>(snapshot.size());
            for (final SlotAttachment attachment : snapshot) {
                currentSectionsByAttachment.add(attachment.sections);
                currentClickHandlers.add(attachment.onHeaderClick);
            }
            if (slotRoot != null
                    && lastRenderedDark != null
                    && lastRenderedDark.booleanValue() == dark
                    && Objects.equals(rowGeneration, lastRenderedRowGeneration)
                    && tryUpdateGraphsInPlace(currentSectionsByAttachment, currentClickHandlers, dark)) {
                lastRenderedSectionsByAttachment = List.copyOf(currentSectionsByAttachment);
                lastRenderedClickHandlers = List.copyOf(currentClickHandlers);
                return;
            }
            final Palette currentPalette = resolvePalette(dark);
            if (slotRoot == null) {
                if (invoke(borderPane, BORDER_PANE_GET_TOP) != null) {
                    return;
                }
                slotRoot = createSlotRoot(currentPalette);
                invoke(borderPane, BORDER_PANE_SET_TOP, slotRoot);
            } else {
                invoke(slotRoot, C_WIDGET_SET_BACKGROUND, toCColor(loader, currentPalette.outerBackground()));
            }
            final RowIndex rowIndex = RowIndex.read(parameterPanel);
            invoke(slotRoot, C_CONTAINER_REMOVE_ALL);
            rows.clear();
            graphCanvases.clear();
            for (int index = 0; index < currentSectionsByAttachment.size(); index++) {
                final Consumer<String> clickHandler = currentClickHandlers.get(index);
                for (final HostPanelSection section : currentSectionsByAttachment.get(index)) {
                    addSection(section, rowIndex, clickHandler, currentPalette, dark);
                }
            }
            lastRenderedDark = Boolean.valueOf(dark);
            lastRenderedRowGeneration = rowGeneration;
            lastRenderedSectionsByAttachment = List.copyOf(currentSectionsByAttachment);
            lastRenderedClickHandlers = List.copyOf(currentClickHandlers);
            invoke(borderPane, C_WIDGET_REVALIDATE);
            invoke(borderPane, C_WIDGET_REPAINT);
        } finally {
            rendering = false;
        }
    }

    private boolean tryUpdateGraphsInPlace(
            final List<List<HostPanelSection>> nextByAttachment,
            final List<Consumer<String>> nextClickHandlers,
            final boolean dark) {
        if (lastRenderedSectionsByAttachment == null
                || lastRenderedClickHandlers == null
                || lastRenderedSectionsByAttachment.size() != nextByAttachment.size()
                || lastRenderedClickHandlers.size() != nextClickHandlers.size()) {
            return false;
        }
        final List<HostPanelItem.ResponseGraph> nextGraphs = new ArrayList<>(graphCanvases.size());
        for (int attachmentIndex = 0; attachmentIndex < nextByAttachment.size(); attachmentIndex++) {
            if (lastRenderedClickHandlers.get(attachmentIndex) != nextClickHandlers.get(attachmentIndex)) {
                return false;
            }
            final List<HostPanelSection> previousSections = lastRenderedSectionsByAttachment.get(attachmentIndex);
            final List<HostPanelSection> nextSections = nextByAttachment.get(attachmentIndex);
            if (previousSections.size() != nextSections.size()) {
                return false;
            }
            for (int sectionIndex = 0; sectionIndex < nextSections.size(); sectionIndex++) {
                final HostPanelSection previousSection = previousSections.get(sectionIndex);
                final HostPanelSection nextSection = nextSections.get(sectionIndex);
                if (!previousSection.id().equals(nextSection.id())
                        || !previousSection.title().equals(nextSection.title())
                        || !Objects.equals(previousSection.tooltip(), nextSection.tooltip())
                        || previousSection.tone() != nextSection.tone()
                        || previousSection.clickableHeader() != nextSection.clickableHeader()
                        || previousSection.items().size() != nextSection.items().size()) {
                    return false;
                }
                for (int itemIndex = 0; itemIndex < nextSection.items().size(); itemIndex++) {
                    final HostPanelItem previousItem = previousSection.items().get(itemIndex);
                    final HostPanelItem nextItem = nextSection.items().get(itemIndex);
                    if (previousItem instanceof HostPanelItem.ResponseGraph
                            && nextItem instanceof HostPanelItem.ResponseGraph nextGraph) {
                        nextGraphs.add(nextGraph);
                    } else if (!previousItem.equals(nextItem)) {
                        return false;
                    }
                }
            }
        }
        if (nextGraphs.size() != graphCanvases.size()) {
            return false;
        }
        boolean anySizeChanged = false;
        for (int i = 0; i < nextGraphs.size(); i++) {
            if (graphCanvases.get(i).updateGraph(nextGraphs.get(i), dark)) {
                anySizeChanged = true;
            }
        }
        if (anySizeChanged) {
            invoke(borderPane, C_WIDGET_REVALIDATE);
        }
        return true;
    }

    private void addSection(
            final HostPanelSection section,
            final RowIndex rowIndex,
            final Consumer<String> onHeaderClick,
            final Palette currentPalette,
            final boolean dark)
            throws Exception {
        final ToneColors colors = currentPalette.colorsFor(section.tone());
        final Object container = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(container, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(container, C_WIDGET_SET_BACKGROUND, toCColor(loader, colors.background()));
        invoke(
                container,
                C_WIDGET_SET_PADDING,
                newInsets(loader, SECTION_PADDING_Y, SECTION_PADDING_X, SECTION_PADDING_Y, SECTION_PADDING_X));
        invoke(container, C_WIDGET_SET_SPACING, Integer.valueOf(ROW_GAP));
        final Object titleLabel = createLabel(loader, section.title(), colors.text(), section.tooltip());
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
                invoke(
                        container,
                        C_CONTAINER_ADD,
                        createLabel(loader, textItem.text(), colors.text(), textItem.tooltip()));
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
            } else if (item instanceof HostPanelItem.ResponseGraph graphItem) {
                final PhysicsResponseGraphCanvas canvas = new PhysicsResponseGraphCanvas(graphItem, dark);
                graphCanvases.add(canvas);
                invoke(container, C_CONTAINER_ADD, createGraphHost(loader, canvas));
            }
        }
        invoke(slotRoot, C_CONTAINER_ADD, container);
    }

    private Object createClickableHeaderBar(final Object titleLabel, final Runnable onClick) {
        final Object titleBar = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(titleBar, C_WIDGET_SET_OPAQUE, Boolean.FALSE);
        invoke(titleBar, C_CONTAINER_ADD, titleLabel);
        final Set<Component> targets = Collections.newSetFromMap(new IdentityHashMap<>());
        addComponentTarget(targets, HostHandleBinder.tryInvokeZeroArg(titleLabel, PARAMETER_LABEL_GETTER));
        addComponentTarget(targets, HostHandleBinder.tryInvokeZeroArg(titleLabel, C_WIDGET_GET_COMPONENT));
        addComponentTarget(targets, HostHandleBinder.tryInvokeZeroArg(titleBar, C_WIDGET_GET_COMPONENT));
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

    private Object createSlotRoot(final Palette currentPalette) {
        final Object root = newInstance(type(loader, C_VBOX_CLASS), new Class<?>[0]);
        invoke(root, C_WIDGET_SET_OPAQUE, Boolean.TRUE);
        invoke(root, C_WIDGET_SET_BACKGROUND, toCColor(loader, currentPalette.outerBackground()));
        invoke(
                root,
                C_WIDGET_SET_PADDING,
                newInsets(loader, OUTER_PADDING, OUTER_PADDING, OUTER_PADDING, OUTER_PADDING));
        invoke(root, C_WIDGET_SET_SPACING, Integer.valueOf(SECTION_GAP));
        return root;
    }

    static Palette resolvePalette(final boolean dark) {
        final TurboismThemeTokens.BannerColors warmBanner = TurboismThemeTokens.warningBanner(dark);
        final TurboismThemeTokens.BannerColors coolBanner = TurboismThemeTokens.infoBanner(dark);
        final TurboismThemeTokens.BannerColors positiveBanner = TurboismThemeTokens.successBanner(dark);
        return new Palette(
                TurboismThemeTokens.surfaceSubtleBackground(dark),
                new ToneColors(TurboismThemeTokens.cardBackground(dark), TurboismThemeTokens.textPrimary(dark)),
                new ToneColors(warmBanner.background(), warmBanner.foreground()),
                new ToneColors(coolBanner.background(), coolBanner.foreground()),
                new ToneColors(positiveBanner.background(), positiveBanner.foreground()));
    }

    record ToneColors(Color background, Color text) {}

    record Palette(Color outerBackground, ToneColors neutral, ToneColors warm, ToneColors cool, ToneColors positive) {
        ToneColors colorsFor(final SectionTone tone) {
            return switch (tone) {
                case NEUTRAL -> neutral;
                case ACCENT_WARM -> warm;
                case ACCENT_COOL -> cool;
                case ACCENT_POSITIVE -> positive;
            };
        }
    }

    private static final class StateListenerBinding {
        private final NativePhysicsParameterPanelSurface source;
        private final PluginEventOwnerKey owner;
        private final String operationId;
        private final Consumer<PhysicsSimulatorParameterState> listener;
        private Registration registration;

        private StateListenerBinding(
                final NativePhysicsParameterPanelSurface source,
                final PluginEventOwnerKey owner,
                final String operationId,
                final Consumer<PhysicsSimulatorParameterState> listener) {
            this.source = source;
            this.owner = owner;
            this.operationId = operationId;
            this.listener = listener;
        }

        private void rebindLocked(final RuntimeEventBroker broker) {
            closeLocked();
            final Consumer<ParameterStateChangedEvent> callback = event -> {
                if (event.source() == source) {
                    listener.accept(event.state());
                }
            };
            if (owner == null) {
                final PluginEventOwnerKey internalOwner = broker.pluginOwner(INTERNAL_OWNER_ID);
                registration = broker.subscribeInternal(
                        internalOwner, ParameterStateChangedEvent.class, EventPriority.NORMAL, callback);
                return;
            }
            if (broker.isSynchronousOnly()) {
                try {
                    registration = broker.subscribeInternal(
                            owner, ParameterStateChangedEvent.class, EventPriority.NORMAL, operationId, callback);
                } catch (IllegalStateException unknownOnFallback) {
                    registration = broker.subscribeInternal(
                            broker.pluginOwner(owner.pluginId()),
                            ParameterStateChangedEvent.class,
                            EventPriority.NORMAL,
                            operationId,
                            callback);
                }
                return;
            }
            registration = broker.subscribeInternal(
                    owner, ParameterStateChangedEvent.class, EventPriority.NORMAL, operationId, callback);
        }

        private void closeLocked() {
            final Registration current = registration;
            registration = null;
            if (current != null) {
                current.close();
            }
        }
    }

    private final class AttachmentHandle implements Registration {
        private final AtomicBoolean released = new AtomicBoolean();

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) {
                detachAttachment(this);
            }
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
}

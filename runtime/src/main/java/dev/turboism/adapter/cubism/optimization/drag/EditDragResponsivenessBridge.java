package dev.turboism.adapter.cubism.optimization.drag;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * Loader-neutral runtime coordinator for canvas {@code MOUSE_DRAGGED} coalescing, drag-scoped
 * inspector and deformer-tree update deferral with release flush, and same-cursor elision.
 *
 * <p>All consults cross through standard JDK functional interfaces registered in
 * {@link System#getProperties()} so rewritten host classes never reference Turboism types.</p>
 */
public final class EditDragResponsivenessBridge implements AutoCloseable {

    /** Shared preference property gating edit-mode acceleration features. */
    public static final String ENABLE_PROPERTY = EditDragResponsivenessTarget.ENABLE_PROPERTY;

    /** Explicit validation override property isolated from the persisted launcher preference. */
    public static final String VALIDATION_PROPERTY = EditDragResponsivenessTarget.VALIDATION_PROPERTY;

    /** Property key for canvas drag press notification ({@code BiPredicate<Object, Object>}). */
    public static final String PRESS_PROPERTY = "turboism.edit-drag.press";

    /** Property key for drag event coalescing ({@code BiPredicate<Object, Object>}). */
    public static final String DRAG_PROPERTY = "turboism.edit-drag.drag";

    /** Property key for release-entry state transition ({@code BiPredicate<Object, Object>}). */
    public static final String RELEASE_BEGIN_PROPERTY = "turboism.edit-drag.release-begin";

    /** Property key for release-exit deferred flush ({@code BiPredicate<Object, Object>}). */
    public static final String RELEASE_END_PROPERTY = "turboism.edit-drag.release-end";

    /** Property key for {@code ViewCtrlInspector.update(int)} deferral ({@code Predicate<Object>}). */
    public static final String DEFER_INSPECTOR_PROPERTY = "turboism.edit-drag.defer-inspector";

    /** Property key for internal inspector {@code d.a(List)} deferral ({@code Predicate<Object>}). */
    public static final String DEFER_INSPECTOR_APPLY_PROPERTY = "turboism.edit-drag.defer-inspector-apply";

    /** Property key for {@code DeformerSelectorUiFactory.updateWidget()} deferral ({@code Predicate<Object>}). */
    public static final String DEFER_DEFORMER_SELECTOR_PROPERTY = "turboism.edit-drag.defer-deformer-selector";

    /** Property key for {@code ViewCtrlDeformer.update(boolean, boolean)} deferral ({@code BiPredicate<Object, Object>}). */
    public static final String DEFER_DEFORMER_PALETTE_PROPERTY = "turboism.edit-drag.defer-deformer-palette";

    /** Property key for {@code CWidget.setCursor(CCursor)} same-cursor elision ({@code BiPredicate<Object, Object>}). */
    public static final String CURSOR_PROPERTY = "turboism.edit-drag.cursor";

    /** Property key for pre-render latest-drag pull at {@code GLJPanelWrapper$c.display} ({@code Predicate<Object>}). */
    public static final String PRE_RENDER_DRAG_PROPERTY = "turboism.edit-drag.pre-render";

    /** Property key for {@code CWidget.repaint()} suppression during inline pre-render pump ({@code Predicate<Object>}). */
    public static final String REPAINT_ELIDE_PROPERTY = "turboism.edit-drag.repaint-elide";

    /** Property key exposing diagnostic counters ({@code Supplier<Map<String, Long>>}). */
    public static final String STATS_PROPERTY = "turboism.edit-drag.stats";

    private static final int DEFORMER_SYNC_BIT = 2;
    private static final int DEFORMER_SKIP_EXPAND_BIT = 1;
    private static final int FLUSH_IMMEDIATE_DELAY_MS = 0;
    private static final long DRAG_TIMEOUT_NANOS = 30_000_000_000L;
    private static final int DRAG_STATE_IDLE = 0;
    private static final int DRAG_STATE_ACTIVE = 1;
    private static final int DRAG_STATE_EXPIRED = 2;
    private static final WeakReference<Object> EMPTY_OBJECT_REF = new WeakReference<>(null);
    private static final WeakReference<Component> EMPTY_COMPONENT_REF = new WeakReference<>(null);
    private static final WeakReference<Window> EMPTY_WINDOW_REF = new WeakReference<>(null);
    private static final long TRACKED_AWT_MASK = AWTEvent.WINDOW_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK;
    private static final int[] DRAG_BOUNDARY_EVENT_IDS = {
        MouseEvent.MOUSE_RELEASED,
        MouseEvent.MOUSE_PRESSED,
        MouseEvent.MOUSE_EXITED,
        MouseEvent.MOUSE_WHEEL,
        KeyEvent.KEY_PRESSED,
        KeyEvent.KEY_RELEASED,
        FocusEvent.FOCUS_LOST,
        WindowEvent.WINDOW_DEACTIVATED,
        WindowEvent.WINDOW_LOST_FOCUS,
        WindowEvent.WINDOW_ICONIFIED
    };

    private static final String ALREADY_INSTALLED_MESSAGE = "edit drag responsiveness bridge already installed";
    private static final String SLOTS_OCCUPIED_MESSAGE = "edit drag responsiveness slots occupied: ";

    private static final AtomicReference<EditDragResponsivenessBridge> ACTIVE_BRIDGE = new AtomicReference<>();
    private static volatile boolean configuredDefault;
    private static volatile boolean preferenceEnabled = resolveEnabledByPreference();

    private final HostBindings host;
    private final DeformerSelectorAccelerator selectorAccelerator;
    private final Supplier<EventQueue> eventQueueSupplier;
    private final LongSupplier clockNanos;
    private final BooleanSupplier dispatchThreadCheck;
    private final AtomicBoolean active = new AtomicBoolean();
    private final Object stateLock = new Object();

    private final BiPredicate<Object, Object> pressCallback = this::onMousePressed;
    private final BiPredicate<Object, Object> dragCallback = this::shouldCoalesceDrag;
    private final BiPredicate<Object, Object> releaseBeginCallback = this::onMouseReleasedBegin;
    private final BiPredicate<Object, Object> releaseEndCallback = this::onMouseReleasedEnd;
    private final Predicate<Object> deferInspectorCallback = this::shouldDeferInspector;
    private final Predicate<Object> deferInspectorApplyCallback = this::shouldDeferInspectorApply;
    private final Predicate<Object> deferDeformerSelectorCallback = this::shouldDeferDeformerSelector;
    private final BiPredicate<Object, Object> deferDeformerPaletteCallback = this::shouldDeferDeformerPalette;
    private final BiPredicate<Object, Object> cursorElideCallback = this::shouldElideCursor;
    private final Predicate<Object> preRenderDragCallback = this::pumpLatestDragBeforeRender;
    private final Predicate<Object> repaintElideCallback = this::shouldElideCanvasRepaint;
    private final Supplier<Map<String, Long>> statisticsCallback = this::snapshot;
    private final AWTEventListener awtListener = this::onAwtEvent;

    private volatile boolean armed;
    private volatile boolean closed;
    private volatile boolean listenerInstalled;
    private boolean mutationVersionAcquired;
    private Properties installedProperties;
    private final AtomicLong deformerPaletteEpoch = new AtomicLong();

    private volatile boolean canvasDragging;
    private WeakReference<Object> activeCanvasListener = EMPTY_OBJECT_REF;
    private MouseEvent lastPressEvent;
    private MouseEvent lastAppliedDragEvent;
    private Object lastPumpedDragListener;
    private boolean hasLastPumpedDrag;
    private long lastPumpedDragWhen;
    private int lastPumpedDragX;
    private int lastPumpedDragY;
    private Object suppressedRepaintWidget;
    private volatile int preRenderPumpDepth;
    private long lastDragActivityNanos;
    private int insideReleaseDepth;

    private volatile boolean hasPendingDeferred;
    private WeakReference<Object> pendingInspectorCtrl = EMPTY_OBJECT_REF;
    private WeakReference<Object> pendingInspectorPanel = EMPTY_OBJECT_REF;
    private WeakReference<Object> pendingDeformerSelector = EMPTY_OBJECT_REF;
    private WeakReference<Object> pendingDeformerCtrl = EMPTY_OBJECT_REF;
    private boolean hasPendingDeformerFlags;
    private boolean pendingDeformerSyncChildren;
    private boolean pendingDeformerSkipExpand;

    private WeakReference<Component> lastCursorComponent = EMPTY_COMPONENT_REF;
    private WeakReference<Window> lastCursorWindow = EMPTY_WINDOW_REF;

    private long dragCalls;
    private long dragCoalesced;
    private long dragPassed;
    private long preRenderDragCalls;
    private long preRenderDragPumped;
    private long preRenderDragDeduplicated;
    private long repaintElided;
    private long inspectorDeferred;
    private long inspectorApplyDeferred;
    private long deformerSelectorDeferred;
    private long deformerSelectorSkipped;
    private long deformerSelectorRebuilt;
    private long deformerPaletteDeferred;
    private long flushesExecuted;
    private long cursorCalls;
    private long cursorElided;
    private long cursorPassed;
    private long observerFailures;

    /**
     * Resolves required host handles on the admitted host class loader.
     *
     * @param loader admitted host class loader
     * @throws ReflectiveOperationException when any reviewed host member is missing or inaccessible
     */
    public EditDragResponsivenessBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(
                ReflectiveHostBindings.resolve(Objects.requireNonNull(loader, "loader")),
                EditDragResponsivenessBridge::systemEventQueue,
                System::nanoTime,
                EventQueue::isDispatchThread,
                DeformerSelectorAccelerator.tryCreate(loader));
    }

    EditDragResponsivenessBridge(
            final HostBindings host, final Supplier<EventQueue> eventQueueSupplier, final LongSupplier clockNanos) {
        this(host, eventQueueSupplier, clockNanos, () -> true, null);
    }

    EditDragResponsivenessBridge(
            final HostBindings host,
            final Supplier<EventQueue> eventQueueSupplier,
            final LongSupplier clockNanos,
            final BooleanSupplier dispatchThreadCheck) {
        this(host, eventQueueSupplier, clockNanos, dispatchThreadCheck, null);
    }

    EditDragResponsivenessBridge(
            final HostBindings host,
            final Supplier<EventQueue> eventQueueSupplier,
            final LongSupplier clockNanos,
            final BooleanSupplier dispatchThreadCheck,
            final DeformerSelectorAccelerator selectorAccelerator) {
        this.host = Objects.requireNonNull(host, "host");
        this.selectorAccelerator = selectorAccelerator;
        this.eventQueueSupplier = Objects.requireNonNull(eventQueueSupplier, "eventQueueSupplier");
        this.clockNanos = Objects.requireNonNull(clockNanos, "clockNanos");
        this.dispatchThreadCheck = Objects.requireNonNull(dispatchThreadCheck, "dispatchThreadCheck");
    }

    static {
        OptimizationRuntimeSignals.registerCanvasDraggingSupplier(EditDragResponsivenessBridge::isAnyCanvasDragging);
    }

    /** Returns whether any active bridge currently tracks an open canvas drag session. */
    public static boolean isAnyCanvasDragging() {
        final EditDragResponsivenessBridge current = ACTIVE_BRIDGE.get();
        return current != null && current.isCanvasDragging();
    }

    /** Updates the persisted launcher preference default supplied by bootstrap admission. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        refreshPreference();
    }

    /**
     * Re-evaluates persisted preference and JVM overrides into the cached hot-path flag.
     *
     * @return {@code true} when edit-drag responsiveness optimizations are enabled
     */
    public static boolean refreshPreference() {
        final boolean enabled = resolveEnabledByPreference();
        preferenceEnabled = enabled;
        return enabled;
    }

    static void resetForTests() {
        configuredDefault = false;
        refreshPreference();
    }

    /** Returns whether persisted preference and JVM overrides enable drag responsiveness hooks. */
    public static boolean enabledByPreference() {
        return preferenceEnabled;
    }

    private static boolean resolveEnabledByPreference() {
        try {
            final String explicit = System.getProperty(ENABLE_PROPERTY);
            if (explicit != null) {
                return Boolean.parseBoolean(explicit);
            }
            if (Boolean.parseBoolean(System.getProperty(VALIDATION_PROPERTY, "false"))) {
                return true;
            }
            return configuredDefault;
        } catch (final SecurityException denied) {
            return false;
        }
    }

    /** Installs all property slots and immediately arms the bridge. */
    public synchronized void install() {
        install(true);
    }

    /**
     * Publishes all callback slots into {@link System#getProperties()} and configures initial arming.
     *
     * @param initialArmed whether callbacks optimize immediately on install
     */
    public synchronized void install(final boolean initialArmed) {
        if (active.get()) {
            throw new IllegalStateException(ALREADY_INSTALLED_MESSAGE);
        }
        refreshPreference();
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : propertyKeys()) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException(SLOTS_OCCUPIED_MESSAGE + key);
                }
            }
            boolean installed = false;
            try {
                ExternalMutationVersion.acquire(properties);
                mutationVersionAcquired = true;
                HostSlotRegistry.put(properties, PRESS_PROPERTY, pressCallback);
                HostSlotRegistry.put(properties, DRAG_PROPERTY, dragCallback);
                HostSlotRegistry.put(properties, RELEASE_BEGIN_PROPERTY, releaseBeginCallback);
                HostSlotRegistry.put(properties, RELEASE_END_PROPERTY, releaseEndCallback);
                HostSlotRegistry.put(properties, DEFER_INSPECTOR_PROPERTY, deferInspectorCallback);
                HostSlotRegistry.put(properties, DEFER_INSPECTOR_APPLY_PROPERTY, deferInspectorApplyCallback);
                HostSlotRegistry.put(properties, DEFER_DEFORMER_SELECTOR_PROPERTY, deferDeformerSelectorCallback);
                HostSlotRegistry.put(properties, DEFER_DEFORMER_PALETTE_PROPERTY, deferDeformerPaletteCallback);
                HostSlotRegistry.put(properties, CURSOR_PROPERTY, cursorElideCallback);
                HostSlotRegistry.put(properties, PRE_RENDER_DRAG_PROPERTY, preRenderDragCallback);
                HostSlotRegistry.put(properties, REPAINT_ELIDE_PROPERTY, repaintElideCallback);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statisticsCallback);
                installedProperties = properties;
                closed = false;
                armed = initialArmed;
                active.set(true);
                ACTIVE_BRIDGE.set(this);
                installed = true;
            } finally {
                if (!installed) {
                    ACTIVE_BRIDGE.compareAndSet(this, null);
                    removeSlots(properties);
                    if (mutationVersionAcquired) {
                        mutationVersionAcquired = false;
                        ExternalMutationVersion.release(properties);
                    }
                }
            }
        }
        ensureAwtListenerInstalled();
    }

    private static String[] propertyKeys() {
        return new String[] {
            PRESS_PROPERTY,
            DRAG_PROPERTY,
            RELEASE_BEGIN_PROPERTY,
            RELEASE_END_PROPERTY,
            DEFER_INSPECTOR_PROPERTY,
            DEFER_INSPECTOR_APPLY_PROPERTY,
            DEFER_DEFORMER_SELECTOR_PROPERTY,
            DEFER_DEFORMER_PALETTE_PROPERTY,
            CURSOR_PROPERTY,
            PRE_RENDER_DRAG_PROPERTY,
            REPAINT_ELIDE_PROPERTY,
            STATS_PROPERTY
        };
    }

    private void ensureAwtListenerInstalled() {
        if (listenerInstalled || GraphicsEnvironment.isHeadless()) {
            return;
        }
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(awtListener, TRACKED_AWT_MASK);
            listenerInstalled = true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
    }

    private void removeAwtListener() {
        if (!listenerInstalled) {
            return;
        }
        listenerInstalled = false;
        try {
            Toolkit.getDefaultToolkit().removeAWTEventListener(awtListener);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
    }

    private void onAwtEvent(final AWTEvent event) {
        if (closed || !active.get() || event == null) {
            return;
        }
        try {
            if (event instanceof WindowEvent windowEvent) {
                final int id = windowEvent.getID();
                if (id == WindowEvent.WINDOW_DEACTIVATED
                        || id == WindowEvent.WINDOW_LOST_FOCUS
                        || id == WindowEvent.WINDOW_ICONIFIED
                        || id == WindowEvent.WINDOW_CLOSED) {
                    endDragOnEdt();
                }
                return;
            }
            if (event instanceof MouseEvent mouseEvent && mouseEvent.getID() == MouseEvent.MOUSE_RELEASED) {
                final boolean shouldScheduleCheck;
                synchronized (stateLock) {
                    shouldScheduleCheck = canvasDragging && insideReleaseDepth == 0;
                }
                if (shouldScheduleCheck) {
                    SwingUtilities.invokeLater(this::endDragIfStillIdleAfterRelease);
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
    }

    private void endDragIfStillIdleAfterRelease() {
        final boolean needEnd;
        synchronized (stateLock) {
            needEnd = canvasDragging && insideReleaseDepth == 0;
        }
        if (needEnd) {
            endDragOnEdt();
        }
    }

    private void endDragOnEdt() {
        final boolean ended;
        synchronized (stateLock) {
            ended = canvasDragging;
            clearDragSessionLocked();
        }
        if (ended) {
            flushDeferredUpdatesOnEdt();
        }
    }

    /** Returns whether a canvas drag session is currently active and within the safety timeout. */
    public boolean isCanvasDragging() {
        if (!canvasDragging) {
            return false;
        }
        final int dragState;
        synchronized (stateLock) {
            dragState = checkCanvasDraggingLocked(clockNanos.getAsLong());
        }
        if (dragState == DRAG_STATE_EXPIRED) {
            flushDeferredUpdatesAsyncOrEdt();
        }
        return dragState == DRAG_STATE_ACTIVE;
    }

    private int checkCanvasDraggingLocked(final long nowNanos) {
        if (!canvasDragging) {
            return DRAG_STATE_IDLE;
        }
        if (nowNanos - lastDragActivityNanos <= DRAG_TIMEOUT_NANOS) {
            return DRAG_STATE_ACTIVE;
        }
        clearDragSessionLocked();
        return DRAG_STATE_EXPIRED;
    }

    private static <T> WeakReference<T> retainWeak(final WeakReference<T> current, final T target) {
        return current.get() == target ? current : new WeakReference<>(target);
    }

    WeakReference<Object> activeCanvasListenerRef() {
        synchronized (stateLock) {
            return activeCanvasListener;
        }
    }

    WeakReference<Object> pendingInspectorCtrlRef() {
        synchronized (stateLock) {
            return pendingInspectorCtrl;
        }
    }

    WeakReference<Object> pendingDeformerCtrlRef() {
        synchronized (stateLock) {
            return pendingDeformerCtrl;
        }
    }

    private void clearDragSessionLocked() {
        canvasDragging = false;
        activeCanvasListener = EMPTY_OBJECT_REF;
        lastPressEvent = null;
        lastAppliedDragEvent = null;
        lastPumpedDragListener = null;
        clearLastPumpedDragLocked();
        suppressedRepaintWidget = null;
    }

    private void clearLastPumpedDragLocked() {
        hasLastPumpedDrag = false;
        lastPumpedDragWhen = 0L;
        lastPumpedDragX = 0;
        lastPumpedDragY = 0;
    }

    boolean onMousePressed(final Object listener, final Object eventObj) {
        if (closed || !active.get() || listener == null) {
            return false;
        }
        try {
            if (host.isCanvasListener(listener)) {
                synchronized (stateLock) {
                    canvasDragging = true;
                    activeCanvasListener = retainWeak(activeCanvasListener, listener);
                    lastDragActivityNanos = clockNanos.getAsLong();
                    lastPressEvent = eventObj instanceof MouseEvent press ? press : null;
                    lastAppliedDragEvent = null;
                    lastPumpedDragListener = null;
                    clearLastPumpedDragLocked();
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
        return false;
    }

    boolean shouldCoalesceDrag(final Object listener, final Object eventObj) {
        dragCalls++;
        if (closed || !active.get() || listener == null) {
            dragPassed++;
            return false;
        }
        try {
            final MouseEvent incoming = eventObj instanceof MouseEvent me ? me : null;
            boolean matchedActiveCanvasListener = false;
            synchronized (stateLock) {
                if (incoming != null) {
                    if (preRenderPumpDepth > 0
                            && listener == lastPumpedDragListener
                            && hasLastPumpedDrag
                            && isCoveredByDragCoordinates(
                                    incoming, lastPumpedDragWhen, lastPumpedDragX, lastPumpedDragY)) {
                        dragPassed++;
                        return false;
                    }
                    if (preRenderPumpDepth == 0 && listener == lastPumpedDragListener && hasLastPumpedDrag) {
                        if (isCoveredByDragCoordinates(
                                incoming, lastPumpedDragWhen, lastPumpedDragX, lastPumpedDragY)) {
                            // Deduplicate identical or older drag deliveries already dispatched before render.
                            preRenderDragDeduplicated++;
                            dragCoalesced++;
                            return true;
                        }
                        lastPumpedDragListener = null;
                        clearLastPumpedDragLocked();
                    } else if (preRenderPumpDepth == 0) {
                        lastPumpedDragListener = null;
                        clearLastPumpedDragLocked();
                    }
                }
                if (activeCanvasListener.get() == listener) {
                    canvasDragging = true;
                    lastDragActivityNanos = clockNanos.getAsLong();
                    matchedActiveCanvasListener = true;
                }
            }
            if (!matchedActiveCanvasListener && host.isCanvasListener(listener)) {
                synchronized (stateLock) {
                    canvasDragging = true;
                    activeCanvasListener = retainWeak(activeCanvasListener, listener);
                    lastDragActivityNanos = clockNanos.getAsLong();
                }
            }
            if (!armed || !enabledByPreference() || incoming == null) {
                dragPassed++;
                return false;
            }
            if (incoming.getID() != MouseEvent.MOUSE_DRAGGED || !host.hasOpenDragSession(listener)) {
                dragPassed++;
                return false;
            }
            final EventQueue queue = eventQueueSupplier.get();
            if (queue == null) {
                synchronized (stateLock) {
                    lastAppliedDragEvent = incoming;
                }
                dragPassed++;
                return false;
            }
            // Coalesce an unblocked head drag directly, or scan past Paint/Invocation events when no boundary is
            // queued.
            final AWTEvent head = queue.peekEvent();
            if (head != null) {
                if (isMatchingDrag(incoming, head)) {
                    dragCoalesced++;
                    return true;
                }
                if (!isBoundaryEventId(head.getID())) {
                    final AWTEvent next = queue.peekEvent(MouseEvent.MOUSE_DRAGGED);
                    if (isMatchingDrag(incoming, next) && !hasPendingBoundaryEvent(queue)) {
                        dragCoalesced++;
                        return true;
                    }
                }
            }
            synchronized (stateLock) {
                lastAppliedDragEvent = incoming;
            }
            dragPassed++;
            return false;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            dragPassed++;
            return false;
        }
    }

    boolean pumpLatestDragBeforeRender(final Object canvasWrapper) {
        preRenderDragCalls++;
        if (!canvasDragging
                || preRenderPumpDepth > 0
                || closed
                || !active.get()
                || !armed
                || !enabledByPreference()
                || !dispatchThreadCheck.getAsBoolean()) {
            return false;
        }
        try {
            final boolean expired;
            final Object listener;
            final MouseEvent priorDrag;
            final MouseEvent priorPress;
            final boolean hasPriorPumped;
            final long priorPumpedWhen;
            final int priorPumpedX;
            final int priorPumpedY;
            synchronized (stateLock) {
                final int dragState = checkCanvasDraggingLocked(clockNanos.getAsLong());
                if (dragState != DRAG_STATE_ACTIVE) {
                    expired = dragState == DRAG_STATE_EXPIRED;
                    listener = null;
                    priorDrag = null;
                    priorPress = null;
                    hasPriorPumped = false;
                    priorPumpedWhen = 0L;
                    priorPumpedX = 0;
                    priorPumpedY = 0;
                } else if (preRenderPumpDepth > 0 || insideReleaseDepth > 0) {
                    return false;
                } else {
                    expired = false;
                    listener = activeCanvasListener.get();
                    priorDrag = lastAppliedDragEvent;
                    priorPress = lastPressEvent;
                    hasPriorPumped = hasLastPumpedDrag;
                    priorPumpedWhen = lastPumpedDragWhen;
                    priorPumpedX = lastPumpedDragX;
                    priorPumpedY = lastPumpedDragY;
                }
            }
            if (expired) {
                flushDeferredUpdatesAsyncOrEdt();
                return false;
            }
            if (listener == null || !host.hasOpenDragSession(listener)) {
                return false;
            }
            if (canvasWrapper != null) {
                final Object widget = host.widgetOfListener(listener);
                if (widget != null && widget != canvasWrapper) {
                    return false;
                }
            }
            final EventQueue queue = eventQueueSupplier.get();
            if (queue == null) {
                return false;
            }
            final AWTEvent head = queue.peekEvent();
            if (head == null || isBoundaryEventId(head.getID())) {
                return false;
            }
            final MouseEvent pendingDrag;
            int drainedCount = 0;
            if (head instanceof MouseEvent headMouse && isPumpableDrag(priorDrag, priorPress, headMouse)) {
                if (hasPendingBoundaryEvent(queue)) {
                    return false;
                }
                // Drain consecutive pumpable head drags directly without reordering past non-drag events.
                MouseEvent latestHeadDrag = null;
                AWTEvent nextHead;
                while ((nextHead = queue.peekEvent()) instanceof MouseEvent candidate
                        && isPumpableDrag(latestHeadDrag != null ? latestHeadDrag : priorDrag, priorPress, candidate)) {
                    final AWTEvent pulled = queue.getNextEvent();
                    if (pulled instanceof MouseEvent pulledDrag) {
                        latestHeadDrag = pulledDrag;
                        drainedCount++;
                    } else {
                        break;
                    }
                }
                if (latestHeadDrag == null) {
                    return false;
                }
                pendingDrag = latestHeadDrag;
                if (isAlreadyCovered(
                        pendingDrag, hasPriorPumped, priorPumpedWhen, priorPumpedX, priorPumpedY, priorDrag)) {
                    synchronized (stateLock) {
                        preRenderDragDeduplicated += drainedCount;
                        dragCoalesced += drainedCount;
                    }
                    return false;
                }
            } else {
                final AWTEvent peeked = queue.peekEvent(MouseEvent.MOUSE_DRAGGED);
                if (!(peeked instanceof MouseEvent peekedDrag)
                        || !isPumpableDrag(priorDrag, priorPress, peekedDrag)
                        || isAlreadyCovered(
                                peekedDrag, hasPriorPumped, priorPumpedWhen, priorPumpedX, priorPumpedY, priorDrag)
                        || hasPendingBoundaryEvent(queue)) {
                    return false;
                }
                pendingDrag = peekedDrag;
            }
            synchronized (stateLock) {
                if (!canvasDragging || preRenderPumpDepth > 0 || insideReleaseDepth > 0) {
                    return false;
                }
                if (drainedCount > 1) {
                    dragCoalesced += drainedCount - 1L;
                }
                lastPumpedDragListener = listener;
                hasLastPumpedDrag = true;
                lastPumpedDragWhen = pendingDrag.getWhen();
                lastPumpedDragX = pendingDrag.getX();
                lastPumpedDragY = pendingDrag.getY();
                lastAppliedDragEvent = pendingDrag;
                lastDragActivityNanos = clockNanos.getAsLong();
                preRenderPumpDepth++;
                suppressedRepaintWidget = canvasWrapper;
            }
            try {
                host.dispatchMouseDragged(listener, pendingDrag);
                preRenderDragPumped++;
                return true;
            } finally {
                synchronized (stateLock) {
                    suppressedRepaintWidget = null;
                    if (preRenderPumpDepth > 0) {
                        preRenderPumpDepth--;
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            return false;
        }
    }

    boolean shouldElideCanvasRepaint(final Object widget) {
        if (preRenderPumpDepth <= 0 || widget == null || closed || !active.get() || !armed || !enabledByPreference()) {
            return false;
        }
        final Object suppressedCanvas;
        synchronized (stateLock) {
            if (preRenderPumpDepth <= 0 || insideReleaseDepth != 0 || suppressedRepaintWidget == null) {
                return false;
            }
            if (widget == suppressedRepaintWidget) {
                repaintElided++;
                return true;
            }
            suppressedCanvas = suppressedRepaintWidget;
        }
        try {
            // CEUpdateManager.repaintCanvas targets canvasCtrl.j() rather than GLJPanelWrapper directly.
            final Component canvasComp = host.componentOfWidget(suppressedCanvas);
            final Component widgetComp = host.componentOfWidget(widget);
            if (canvasComp != null && widgetComp != null && SwingUtilities.isDescendingFrom(canvasComp, widgetComp)) {
                synchronized (stateLock) {
                    if (preRenderPumpDepth > 0
                            && insideReleaseDepth == 0
                            && suppressedRepaintWidget == suppressedCanvas) {
                        repaintElided++;
                        return true;
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
        return false;
    }

    private static boolean isAlreadyCovered(
            final MouseEvent pendingDrag,
            final boolean hasPriorPumped,
            final long priorPumpedWhen,
            final int priorPumpedX,
            final int priorPumpedY,
            final MouseEvent priorDrag) {
        return (hasPriorPumped && isCoveredByDragCoordinates(pendingDrag, priorPumpedWhen, priorPumpedX, priorPumpedY))
                || (priorDrag != null
                        && isCoveredByDragCoordinates(
                                pendingDrag, priorDrag.getWhen(), priorDrag.getX(), priorDrag.getY()));
    }

    private static boolean isCoveredByDragCoordinates(
            final MouseEvent candidate, final long refWhen, final int refX, final int refY) {
        final long when = candidate.getWhen();
        if (when < refWhen) {
            return true;
        }
        return when == refWhen && candidate.getX() == refX && candidate.getY() == refY;
    }

    private static boolean isPumpableDrag(
            final MouseEvent priorDrag, final MouseEvent priorPress, final MouseEvent candidate) {
        if (priorDrag != null) {
            return isMatchingDrag(priorDrag, candidate);
        }
        if (priorPress == null || candidate.getID() != MouseEvent.MOUSE_DRAGGED) {
            return false;
        }
        return candidate.getSource() != null
                && candidate.getSource() == priorPress.getSource()
                && candidate.getModifiersEx() == priorPress.getModifiersEx()
                && candidate.getWhen() >= priorPress.getWhen();
    }

    private static boolean isBoundaryEventId(final int id) {
        return switch (id) {
            case MouseEvent.MOUSE_RELEASED,
                    MouseEvent.MOUSE_PRESSED,
                    MouseEvent.MOUSE_EXITED,
                    MouseEvent.MOUSE_WHEEL,
                    KeyEvent.KEY_PRESSED,
                    KeyEvent.KEY_RELEASED,
                    FocusEvent.FOCUS_LOST,
                    WindowEvent.WINDOW_DEACTIVATED,
                    WindowEvent.WINDOW_LOST_FOCUS,
                    WindowEvent.WINDOW_ICONIFIED -> true;
            default -> false;
        };
    }

    private static boolean hasPendingBoundaryEvent(final EventQueue queue) {
        for (final int boundaryId : DRAG_BOUNDARY_EVENT_IDS) {
            if (queue.peekEvent(boundaryId) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMatchingDrag(final MouseEvent current, final AWTEvent next) {
        if (!(next instanceof MouseEvent nextMouse)) {
            return false;
        }
        return nextMouse.getID() == MouseEvent.MOUSE_DRAGGED
                && nextMouse.getSource() != null
                && nextMouse.getSource() == current.getSource()
                && nextMouse.getModifiersEx() == current.getModifiersEx()
                && nextMouse.getButton() == current.getButton()
                && nextMouse.getClickCount() == current.getClickCount();
    }

    boolean onMouseReleasedBegin(final Object listener, final Object eventObj) {
        if (closed || !active.get() || listener == null) {
            return false;
        }
        try {
            synchronized (stateLock) {
                insideReleaseDepth++;
                if (matchesActiveCanvasDrag(listener)) {
                    clearDragSessionLocked();
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
        return false;
    }

    boolean onMouseReleasedEnd(final Object listener, final Object eventObj) {
        boolean shouldFlush = false;
        try {
            synchronized (stateLock) {
                if (insideReleaseDepth > 0) {
                    insideReleaseDepth--;
                }
                if (listener != null && matchesActiveCanvasDrag(listener)) {
                    clearDragSessionLocked();
                }
                shouldFlush = !canvasDragging && hasPendingUpdatesLocked();
            }
            if (shouldFlush) {
                flushDeferredUpdatesOnEdt();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
        return false;
    }

    private boolean matchesActiveCanvasDrag(final Object listener) throws Throwable {
        if (activeCanvasListener.get() == listener) {
            return true;
        }
        return host.isCanvasListener(listener);
    }

    boolean shouldDeferInspector(final Object inspectorCtrl) {
        if (closed
                || !active.get()
                || inspectorCtrl == null
                || !armed
                || !enabledByPreference()
                || (!canvasDragging && !hasPendingDeferred)) {
            return false;
        }
        try {
            final boolean expired;
            final boolean deferred;
            synchronized (stateLock) {
                final int dragState = checkCanvasDraggingLocked(clockNanos.getAsLong());
                if (dragState != DRAG_STATE_ACTIVE) {
                    expired = dragState == DRAG_STATE_EXPIRED;
                    if (pendingInspectorCtrl.get() == inspectorCtrl) {
                        pendingInspectorCtrl = EMPTY_OBJECT_REF;
                        hasPendingDeferred = hasPendingUpdatesLocked();
                    }
                    deferred = false;
                } else {
                    expired = false;
                    pendingInspectorCtrl = retainWeak(pendingInspectorCtrl, inspectorCtrl);
                    hasPendingDeferred = true;
                    inspectorDeferred++;
                    deferred = true;
                }
            }
            if (expired) {
                flushDeferredUpdatesAsyncOrEdt();
            }
            return deferred;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            return false;
        }
    }

    boolean shouldDeferInspectorApply(final Object inspectorPanel) {
        if (closed
                || !active.get()
                || inspectorPanel == null
                || !armed
                || !enabledByPreference()
                || (!canvasDragging && !hasPendingDeferred)) {
            return false;
        }
        try {
            final boolean expired;
            final boolean deferred;
            synchronized (stateLock) {
                final int dragState = checkCanvasDraggingLocked(clockNanos.getAsLong());
                if (dragState != DRAG_STATE_ACTIVE) {
                    expired = dragState == DRAG_STATE_EXPIRED;
                    if (pendingInspectorPanel.get() == inspectorPanel) {
                        pendingInspectorPanel = EMPTY_OBJECT_REF;
                        hasPendingDeferred = hasPendingUpdatesLocked();
                    }
                    deferred = false;
                } else {
                    expired = false;
                    pendingInspectorPanel = retainWeak(pendingInspectorPanel, inspectorPanel);
                    hasPendingDeferred = true;
                    inspectorApplyDeferred++;
                    deferred = true;
                }
            }
            if (expired) {
                flushDeferredUpdatesAsyncOrEdt();
            }
            return deferred;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            return false;
        }
    }

    boolean shouldDeferDeformerSelector(final Object selectorFactory) {
        if (closed || !active.get() || selectorFactory == null || !armed || !enabledByPreference()) {
            return false;
        }
        try {
            final boolean expired;
            synchronized (stateLock) {
                final int dragState = checkCanvasDraggingLocked(clockNanos.getAsLong());
                if (dragState == DRAG_STATE_ACTIVE) {
                    pendingDeformerSelector = retainWeak(pendingDeformerSelector, selectorFactory);
                    hasPendingDeferred = true;
                    deformerSelectorDeferred++;
                    return true;
                }
                expired = dragState == DRAG_STATE_EXPIRED;
                if (pendingDeformerSelector.get() == selectorFactory) {
                    pendingDeformerSelector = EMPTY_OBJECT_REF;
                    hasPendingDeferred = hasPendingUpdatesLocked();
                }
            }
            if (expired) {
                flushDeferredUpdatesAsyncOrEdt();
            }
            if (selectorAccelerator == null) {
                return false;
            }
            final DeformerSelectorAccelerator.UpdateOutcome outcome =
                    selectorAccelerator.tryUpdateWidget(selectorFactory, deformerPaletteEpoch.get());
            if (outcome == DeformerSelectorAccelerator.UpdateOutcome.SKIPPED) {
                synchronized (stateLock) {
                    deformerSelectorSkipped++;
                }
                return true;
            }
            if (outcome == DeformerSelectorAccelerator.UpdateOutcome.REBUILT) {
                synchronized (stateLock) {
                    deformerSelectorRebuilt++;
                }
                return true;
            }
            return false;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            return false;
        }
    }

    boolean shouldDeferDeformerPalette(final Object deformerCtrl, final Object encodedFlags) {
        if (closed
                || !active.get()
                || deformerCtrl == null
                || !(encodedFlags instanceof Integer flags)
                || !armed
                || !enabledByPreference()) {
            return false;
        }
        deformerPaletteEpoch.incrementAndGet();
        if (!canvasDragging && !hasPendingDeferred) {
            return false;
        }
        final int bits = flags;
        final boolean syncChildren = (bits & DEFORMER_SYNC_BIT) != 0;
        final boolean skipExpand = (bits & DEFORMER_SKIP_EXPAND_BIT) != 0;
        try {
            final boolean expired;
            final boolean deferred;
            synchronized (stateLock) {
                final int dragState = checkCanvasDraggingLocked(clockNanos.getAsLong());
                if (dragState != DRAG_STATE_ACTIVE) {
                    expired = dragState == DRAG_STATE_EXPIRED;
                    if (pendingDeformerCtrl.get() == deformerCtrl) {
                        pendingDeformerCtrl = EMPTY_OBJECT_REF;
                        hasPendingDeformerFlags = false;
                        pendingDeformerSyncChildren = false;
                        pendingDeformerSkipExpand = false;
                        hasPendingDeferred = hasPendingUpdatesLocked();
                    }
                    deferred = false;
                } else {
                    expired = false;
                    final Object existing = pendingDeformerCtrl.get();
                    if (existing != deformerCtrl) {
                        pendingDeformerCtrl = new WeakReference<>(deformerCtrl);
                    }
                    if (!hasPendingDeformerFlags || existing != deformerCtrl) {
                        pendingDeformerSyncChildren = syncChildren;
                        pendingDeformerSkipExpand = skipExpand;
                        hasPendingDeformerFlags = true;
                    } else {
                        pendingDeformerSyncChildren |= syncChildren;
                        pendingDeformerSkipExpand &= skipExpand;
                    }
                    hasPendingDeferred = true;
                    deformerPaletteDeferred++;
                    deferred = true;
                }
            }
            if (expired) {
                flushDeferredUpdatesAsyncOrEdt();
            }
            return deferred;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            return false;
        }
    }

    boolean shouldElideCursor(final Object widget, final Object packCursor) {
        cursorCalls++;
        if (closed || !active.get() || !armed || widget == null || !enabledByPreference()) {
            cursorPassed++;
            return false;
        }
        try {
            final Component component = host.componentOfWidget(widget);
            if (component == null) {
                cursorPassed++;
                return false;
            }
            final Cursor target = packCursor == null ? null : host.cursorOfPack(packCursor);
            final boolean elided = cursorUnchanged(component, target);
            if (elided) {
                cursorElided++;
            } else {
                cursorPassed++;
            }
            return elided;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            cursorPassed++;
            return false;
        }
    }

    private boolean cursorUnchanged(final Component component, final Cursor target) {
        if (target == null) {
            if (!component.isCursorSet()) {
                return true;
            }
            lastCursorComponent = EMPTY_COMPONENT_REF;
            return false;
        }
        if (!component.isCursorSet()) {
            lastCursorComponent = EMPTY_COMPONENT_REF;
            return false;
        }
        final Cursor current = component.getCursor();
        if (!isSameCursor(current, target)) {
            lastCursorComponent = EMPTY_COMPONENT_REF;
            return false;
        }
        if (component.isShowing()) {
            final Window window =
                    component instanceof Window owned ? owned : SwingUtilities.getWindowAncestor(component);
            if (window != null) {
                final Window activeWindow =
                        KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
                if (activeWindow != null && activeWindow != window) {
                    lastCursorWindow = EMPTY_WINDOW_REF;
                    lastCursorComponent = EMPTY_COMPONENT_REF;
                    return false;
                }
                final boolean sameWindow = lastCursorWindow.get() == window;
                final boolean sameComponent = lastCursorComponent.get() == component;
                if (!sameWindow || !sameComponent) {
                    if (!sameWindow) {
                        lastCursorWindow = new WeakReference<>(window);
                    }
                    if (!sameComponent) {
                        lastCursorComponent = new WeakReference<>(component);
                    }
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isSameCursor(final Cursor current, final Cursor target) {
        if (current == target) {
            return true;
        }
        if (current == null) {
            return false;
        }
        return target.getType() != Cursor.CUSTOM_CURSOR
                && current.getType() == target.getType()
                && Objects.equals(current.getName(), target.getName());
    }

    private boolean hasPendingUpdatesLocked() {
        return pendingInspectorCtrl.get() != null
                || pendingInspectorPanel.get() != null
                || pendingDeformerSelector.get() != null
                || pendingDeformerCtrl.get() != null;
    }

    private void flushDeferredUpdatesAsyncOrEdt() {
        if (SwingUtilities.isEventDispatchThread()) {
            flushDeferredUpdatesOnEdt();
        } else {
            SwingUtilities.invokeLater(this::flushDeferredUpdatesOnEdt);
        }
    }

    private void flushDeferredUpdatesOnEdt() {
        final Object inspectorCtrl;
        final Object inspectorPanel;
        final Object selectorFactory;
        final Object deformerCtrl;
        final boolean syncChildren;
        final boolean skipExpand;
        synchronized (stateLock) {
            if (closed) {
                return;
            }
            inspectorCtrl = pendingInspectorCtrl.get();
            inspectorPanel = pendingInspectorPanel.get();
            selectorFactory = pendingDeformerSelector.get();
            deformerCtrl = pendingDeformerCtrl.get();
            syncChildren = pendingDeformerSyncChildren;
            skipExpand = pendingDeformerSkipExpand;
            pendingInspectorCtrl = EMPTY_OBJECT_REF;
            pendingInspectorPanel = EMPTY_OBJECT_REF;
            pendingDeformerSelector = EMPTY_OBJECT_REF;
            pendingDeformerCtrl = EMPTY_OBJECT_REF;
            hasPendingDeformerFlags = false;
            pendingDeformerSyncChildren = false;
            pendingDeformerSkipExpand = false;
            hasPendingDeferred = false;
        }
        if (inspectorCtrl == null && inspectorPanel == null && selectorFactory == null && deformerCtrl == null) {
            return;
        }
        flushesExecuted++;
        try {
            boolean flushedInspector = false;
            if (inspectorCtrl != null) {
                host.updateInspectorCtrl(inspectorCtrl, FLUSH_IMMEDIATE_DELAY_MS);
                flushedInspector = true;
            } else if (inspectorPanel != null) {
                host.updateInspectorPanel(inspectorPanel, FLUSH_IMMEDIATE_DELAY_MS);
                flushedInspector = true;
            }
            if (selectorFactory != null && !flushedInspector) {
                host.updateDeformerSelector(selectorFactory);
            }
            if (deformerCtrl != null) {
                deformerPaletteEpoch.incrementAndGet();
                host.updateDeformerCtrl(deformerCtrl, syncChildren, skipExpand);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
        }
    }

    /** Returns an immutable snapshot of bridge activity counters for diagnostics and tests. */
    public Map<String, Long> snapshot() {
        final Map<String, Long> result = new LinkedHashMap<>();
        result.put("dragCalls", dragCalls);
        result.put("dragCoalesced", dragCoalesced);
        result.put("dragPassed", dragPassed);
        result.put("preRenderDragCalls", preRenderDragCalls);
        result.put("preRenderDragPumped", preRenderDragPumped);
        result.put("preRenderDragDeduplicated", preRenderDragDeduplicated);
        result.put("repaintElided", repaintElided);
        result.put("inspectorDeferred", inspectorDeferred);
        result.put("inspectorApplyDeferred", inspectorApplyDeferred);
        result.put("deformerSelectorDeferred", deformerSelectorDeferred);
        result.put("deformerSelectorSkipped", deformerSelectorSkipped);
        result.put("deformerSelectorRebuilt", deformerSelectorRebuilt);
        result.put("deformerPaletteDeferred", deformerPaletteDeferred);
        result.put("flushesExecuted", flushesExecuted);
        result.put("cursorCalls", cursorCalls);
        result.put("cursorElided", cursorElided);
        result.put("cursorPassed", cursorPassed);
        result.put("observerFailures", observerFailures);
        result.put("armed", armed ? 1L : 0L);
        return Map.copyOf(result);
    }

    /** Unregisters listeners, clears property slots, and resets pending drag state. */
    @Override
    public synchronized void close() {
        closed = true;
        active.set(false);
        ACTIVE_BRIDGE.compareAndSet(this, null);
        armed = false;
        removeAwtListener();
        synchronized (stateLock) {
            clearDragSessionLocked();
            preRenderPumpDepth = 0;
            insideReleaseDepth = 0;
            pendingInspectorCtrl = EMPTY_OBJECT_REF;
            pendingInspectorPanel = EMPTY_OBJECT_REF;
            pendingDeformerSelector = EMPTY_OBJECT_REF;
            pendingDeformerCtrl = EMPTY_OBJECT_REF;
            hasPendingDeformerFlags = false;
            pendingDeformerSyncChildren = false;
            pendingDeformerSkipExpand = false;
            hasPendingDeferred = false;
        }
        lastCursorComponent = EMPTY_COMPONENT_REF;
        lastCursorWindow = EMPTY_WINDOW_REF;
        if (selectorAccelerator != null) {
            selectorAccelerator.close();
        }
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                removeSlots(properties);
                if (mutationVersionAcquired) {
                    mutationVersionAcquired = false;
                    ExternalMutationVersion.release(properties);
                }
            }
        }
    }

    private void removeSlots(final Properties properties) {
        HostSlotRegistry.remove(properties, PRESS_PROPERTY, pressCallback);
        HostSlotRegistry.remove(properties, DRAG_PROPERTY, dragCallback);
        HostSlotRegistry.remove(properties, RELEASE_BEGIN_PROPERTY, releaseBeginCallback);
        HostSlotRegistry.remove(properties, RELEASE_END_PROPERTY, releaseEndCallback);
        HostSlotRegistry.remove(properties, DEFER_INSPECTOR_PROPERTY, deferInspectorCallback);
        HostSlotRegistry.remove(properties, DEFER_INSPECTOR_APPLY_PROPERTY, deferInspectorApplyCallback);
        HostSlotRegistry.remove(properties, DEFER_DEFORMER_SELECTOR_PROPERTY, deferDeformerSelectorCallback);
        HostSlotRegistry.remove(properties, DEFER_DEFORMER_PALETTE_PROPERTY, deferDeformerPaletteCallback);
        HostSlotRegistry.remove(properties, CURSOR_PROPERTY, cursorElideCallback);
        HostSlotRegistry.remove(properties, PRE_RENDER_DRAG_PROPERTY, preRenderDragCallback);
        HostSlotRegistry.remove(properties, REPAINT_ELIDE_PROPERTY, repaintElideCallback);
        HostSlotRegistry.remove(properties, STATS_PROPERTY, statisticsCallback);
    }

    private static EventQueue systemEventQueue() {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        return Toolkit.getDefaultToolkit().getSystemEventQueue();
    }

    /** Host access abstraction enabling unit tests without loading Cubism classes. */
    interface HostBindings {
        boolean isCanvasListener(Object listener) throws Throwable;

        Object widgetOfListener(Object listener) throws Throwable;

        boolean hasOpenDragSession(Object listener) throws Throwable;

        void dispatchMouseDragged(Object listener, MouseEvent event) throws Throwable;

        Component componentOfWidget(Object widget) throws Throwable;

        Cursor cursorOfPack(Object packCursor) throws Throwable;

        void updateInspectorCtrl(Object ctrl, int delay) throws Throwable;

        void updateInspectorPanel(Object panel, int delay) throws Throwable;

        void updateDeformerSelector(Object selector) throws Throwable;

        void updateDeformerCtrl(Object ctrl, boolean syncChildren, boolean skipExpand) throws Throwable;
    }

    private static final class ReflectiveHostBindings implements HostBindings {

        private final Class<?> canvasWidgetClass;
        private final Class<?> widgetClass;
        private final HostHandles.HostField listenerDelegateField;
        private final HostHandles.HostField listenerSessionField;
        private final MethodHandle delegateWidgetHandle;
        private final MethodHandle mouseDraggedHandle;
        private final MethodHandle widgetComponentHandle;
        private final MethodHandle cursorPackHandle;
        private final MethodHandle inspectorCtrlUpdateHandle;
        private final MethodHandle inspectorPanelUpdateHandle;
        private final MethodHandle selectorUpdateHandle;
        private final MethodHandle deformerCtrlUpdateHandle;

        private ReflectiveHostBindings(
                final Class<?> canvasWidgetClass,
                final Class<?> widgetClass,
                final HostHandles.HostField listenerDelegateField,
                final HostHandles.HostField listenerSessionField,
                final MethodHandle delegateWidgetHandle,
                final MethodHandle mouseDraggedHandle,
                final MethodHandle widgetComponentHandle,
                final MethodHandle cursorPackHandle,
                final MethodHandle inspectorCtrlUpdateHandle,
                final MethodHandle inspectorPanelUpdateHandle,
                final MethodHandle selectorUpdateHandle,
                final MethodHandle deformerCtrlUpdateHandle) {
            this.canvasWidgetClass = canvasWidgetClass;
            this.widgetClass = widgetClass;
            this.listenerDelegateField = listenerDelegateField;
            this.listenerSessionField = listenerSessionField;
            this.delegateWidgetHandle = delegateWidgetHandle;
            this.mouseDraggedHandle = mouseDraggedHandle;
            this.widgetComponentHandle = widgetComponentHandle;
            this.cursorPackHandle = cursorPackHandle;
            this.inspectorCtrlUpdateHandle = inspectorCtrlUpdateHandle;
            this.inspectorPanelUpdateHandle = inspectorPanelUpdateHandle;
            this.selectorUpdateHandle = selectorUpdateHandle;
            this.deformerCtrlUpdateHandle = deformerCtrlUpdateHandle;
        }

        static ReflectiveHostBindings resolve(final ClassLoader loader) throws ReflectiveOperationException {
            final Class<?> canvasClass = HostHandles.load(loader, EditDragResponsivenessTarget.CANVAS_WIDGET_OWNER);
            final Class<?> listenerClass = HostHandles.load(loader, EditDragResponsivenessTarget.MOUSE_LISTENER_OWNER);
            final Class<?> delegateClass = HostHandles.load(loader, EditDragResponsivenessTarget.MOUSE_DELEGATE_OWNER);
            final Class<?> widgetClass = HostHandles.load(loader, EditDragResponsivenessTarget.WIDGET_OWNER);
            final Class<?> cursorClass = HostHandles.load(loader, EditDragResponsivenessTarget.CURSOR_OWNER);
            final Class<?> inspectorCtrlClass =
                    HostHandles.load(loader, EditDragResponsivenessTarget.INSPECTOR_VIEW_CTRL_OWNER);
            final Class<?> inspectorPanelClass =
                    HostHandles.load(loader, EditDragResponsivenessTarget.INSPECTOR_INTERNAL_OWNER);
            final Class<?> selectorClass =
                    HostHandles.load(loader, EditDragResponsivenessTarget.DEFORMER_SELECTOR_OWNER);
            final Class<?> deformerCtrlClass =
                    HostHandles.load(loader, EditDragResponsivenessTarget.DEFORMER_VIEW_CTRL_OWNER);

            final HostHandles.HostField listenerDelegateField =
                    HostHandles.field(listenerClass, EditDragResponsivenessTarget.LISTENER_DELEGATE_FIELD);
            final HostHandles.HostField listenerSessionField =
                    HostHandles.field(listenerClass, EditDragResponsivenessTarget.LISTENER_SESSION_FIELD);
            final MethodHandle delegateWidgetHandle = HostHandles.virtual(
                    delegateClass,
                    EditDragResponsivenessTarget.DELEGATE_WIDGET_METHOD,
                    EditDragResponsivenessTarget.DELEGATE_WIDGET_DESCRIPTOR,
                    MethodType.methodType(Object.class, Object.class));
            final MethodHandle mouseDraggedHandle = HostHandles.virtual(
                    listenerClass,
                    EditDragResponsivenessTarget.MOUSE_DRAGGED_METHOD,
                    EditDragResponsivenessTarget.MOUSE_EVENT_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, MouseEvent.class));
            final MethodHandle widgetComponentHandle = HostHandles.virtual(
                    widgetClass,
                    EditDragResponsivenessTarget.GET_COMPONENT_METHOD,
                    EditDragResponsivenessTarget.GET_COMPONENT_DESCRIPTOR,
                    MethodType.methodType(JComponent.class, Object.class));
            final MethodHandle cursorPackHandle = HostHandles.virtual(
                    cursorClass,
                    EditDragResponsivenessTarget.GET_CURSOR_METHOD,
                    EditDragResponsivenessTarget.GET_CURSOR_DESCRIPTOR,
                    MethodType.methodType(Cursor.class, Object.class));
            final MethodHandle inspectorCtrlUpdateHandle = HostHandles.virtual(
                    inspectorCtrlClass,
                    EditDragResponsivenessTarget.UPDATE_METHOD,
                    EditDragResponsivenessTarget.UPDATE_DELAY_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, int.class));
            final MethodHandle inspectorPanelUpdateHandle = HostHandles.virtual(
                    inspectorPanelClass,
                    EditDragResponsivenessTarget.INSPECTOR_INTERNAL_METHOD,
                    EditDragResponsivenessTarget.UPDATE_DELAY_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, int.class));
            final MethodHandle selectorUpdateHandle = HostHandles.virtual(
                    selectorClass,
                    EditDragResponsivenessTarget.UPDATE_WIDGET_METHOD,
                    EditDragResponsivenessTarget.VOID_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class));
            final MethodHandle deformerCtrlUpdateHandle = HostHandles.virtual(
                    deformerCtrlClass,
                    EditDragResponsivenessTarget.UPDATE_METHOD,
                    EditDragResponsivenessTarget.UPDATE_DEFORMER_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, boolean.class, boolean.class));

            return new ReflectiveHostBindings(
                    canvasClass,
                    widgetClass,
                    listenerDelegateField,
                    listenerSessionField,
                    delegateWidgetHandle,
                    mouseDraggedHandle,
                    widgetComponentHandle,
                    cursorPackHandle,
                    inspectorCtrlUpdateHandle,
                    inspectorPanelUpdateHandle,
                    selectorUpdateHandle,
                    deformerCtrlUpdateHandle);
        }

        @Override
        public boolean isCanvasListener(final Object listener) throws Throwable {
            return canvasWidgetClass.isInstance(widgetOfListener(listener));
        }

        @Override
        public Object widgetOfListener(final Object listener) throws Throwable {
            final Object delegate = listenerDelegateField.get(listener);
            if (delegate == null) {
                return null;
            }
            return delegateWidgetHandle.invoke(delegate);
        }

        @Override
        public boolean hasOpenDragSession(final Object listener) throws Throwable {
            return listenerSessionField.get(listener) != null;
        }

        @Override
        public void dispatchMouseDragged(final Object listener, final MouseEvent event) throws Throwable {
            mouseDraggedHandle.invoke(listener, event);
        }

        @Override
        public Component componentOfWidget(final Object widget) throws Throwable {
            if (widget == null) {
                return null;
            }
            if (widget instanceof Component component) {
                return component;
            }
            return widgetClass.isInstance(widget) ? (JComponent) widgetComponentHandle.invoke(widget) : null;
        }

        @Override
        public Cursor cursorOfPack(final Object packCursor) throws Throwable {
            return (Cursor) cursorPackHandle.invoke(packCursor);
        }

        @Override
        public void updateInspectorCtrl(final Object ctrl, final int delay) throws Throwable {
            inspectorCtrlUpdateHandle.invoke(ctrl, delay);
        }

        @Override
        public void updateInspectorPanel(final Object panel, final int delay) throws Throwable {
            inspectorPanelUpdateHandle.invoke(panel, delay);
        }

        @Override
        public void updateDeformerSelector(final Object selector) throws Throwable {
            selectorUpdateHandle.invoke(selector);
        }

        @Override
        public void updateDeformerCtrl(final Object ctrl, final boolean syncChildren, final boolean skipExpand)
                throws Throwable {
            deformerCtrlUpdateHandle.invoke(ctrl, syncChildren, skipExpand);
        }
    }
}

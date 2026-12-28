package dev.turboism.adapter.cubism.optimization.cursor;

import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Tracks AWT pointer and cursor dirtiness through loader-neutral system property callbacks.
 *
 * <p>Bootstrap-loaded {@code java.awt.Container} and {@code java.awt.Component} bytecode consults
 * standard JDK functional interfaces registered in {@link System#getProperties()}. Any missing slot
 * or unexpected runtime exception falls back to the unmodified JDK behavior.</p>
 */
public final class CursorValidationElisionBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.cursorValidationElision";

    /** Property key for the {@code Predicate<Object>} consulted by {@code Container.validate()}. */
    public static final String VALIDATE_PROPERTY = "turboism.cursor-elision.validate";

    /** Property key for the {@code Predicate<Object>} consulted by {@code Container.getMousePosition(boolean)}. */
    public static final String OUTSIDE_PROPERTY = "turboism.cursor-elision.outside";

    /** Property key for the {@code Runnable} invoked when cursor or visibility state mutates. */
    public static final String DIRTY_PROPERTY = "turboism.cursor-elision.dirty";

    /** Property key exposing diagnostic counters. */
    public static final String STATS_PROPERTY = "turboism.cursor-elision.stats";

    private static final long POINTER_CACHE_TTL_NANOS = 32_000_000L;

    private static final long TRACKED_EVENT_MASK = AWTEvent.MOUSE_EVENT_MASK
            | AWTEvent.MOUSE_MOTION_EVENT_MASK
            | AWTEvent.MOUSE_WHEEL_EVENT_MASK
            | AWTEvent.WINDOW_EVENT_MASK
            | AWTEvent.WINDOW_STATE_EVENT_MASK;

    private final BooleanSupplier dragActiveSupplier;
    private final boolean assumeListenerForTest;
    private final AtomicBoolean active = new AtomicBoolean();
    private final Predicate<Object> validateConsult = this::shouldUpdateCursorOnValidate;
    private final Predicate<Object> outsideConsult = this::isPointerOutsideContainer;
    private final Runnable dirtyCallback = this::markDirty;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private final AWTEventListener eventListener = this::onAwtEvent;

    private volatile boolean cursorDirty = true;
    private volatile boolean explicitCursorDirty = true;
    private volatile boolean pointerDirty = true;
    private volatile boolean hasPointerSample;
    private volatile int cachedScreenX;
    private volatile int cachedScreenY;
    private volatile long pointerSampleNanos;
    private volatile boolean listenerInstalled;
    private Properties installedProperties;

    private long validateCalls;
    private long validateElided;
    private long validatePassed;
    private long mousePosCalls;
    private long mousePosElided;
    private long mousePosPassed;
    private long dirtyMarks;
    private long observerFailures;

    /** Creates the production cursor validation bridge backed by active-drag tracking. */
    public CursorValidationElisionBridge() {
        this(OptimizationRuntimeSignals::isAnyCanvasDragging, false);
    }

    CursorValidationElisionBridge(final BooleanSupplier dragActiveSupplier, final boolean assumeListenerForTest) {
        this.dragActiveSupplier = Objects.requireNonNull(dragActiveSupplier, "dragActiveSupplier");
        this.assumeListenerForTest = assumeListenerForTest;
    }

    /** Registers callback slots and attaches the AWT event listener when non-headless. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException("cursor validation elision already installed");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(VALIDATE_PROPERTY)
                    || properties.containsKey(OUTSIDE_PROPERTY)
                    || properties.containsKey(DIRTY_PROPERTY)
                    || properties.containsKey(STATS_PROPERTY)) {
                throw new IllegalStateException("cursor validation elision slots occupied");
            }
            HostSlotRegistry.put(properties, VALIDATE_PROPERTY, validateConsult);
            HostSlotRegistry.put(properties, OUTSIDE_PROPERTY, outsideConsult);
            HostSlotRegistry.put(properties, DIRTY_PROPERTY, dirtyCallback);
            HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
            installedProperties = properties;
            cursorDirty = true;
            explicitCursorDirty = true;
            pointerDirty = true;
            active.set(true);
        }
        ensureEventListenerInstalled();
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) {
            return;
        }
        if (listenerInstalled) {
            listenerInstalled = false;
            try {
                Toolkit.getDefaultToolkit().removeAWTEventListener(eventListener);
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, VALIDATE_PROPERTY, validateConsult);
                HostSlotRegistry.remove(properties, OUTSIDE_PROPERTY, outsideConsult);
                HostSlotRegistry.remove(properties, DIRTY_PROPERTY, dirtyCallback);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
            }
        }
    }

    /**
     * Returns an immutable snapshot of bridge invocation and elision counters.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        return Map.of(
                "validateCalls", validateCalls,
                "validateElided", validateElided,
                "validatePassed", validatePassed,
                "mousePosCalls", mousePosCalls,
                "mousePosElided", mousePosElided,
                "mousePosPassed", mousePosPassed,
                "dirtyMarks", dirtyMarks,
                "observerFailures", observerFailures);
    }

    void onAwtEventForTest(final AWTEvent event) {
        onAwtEvent(event);
    }

    private void onAwtEvent(final AWTEvent event) {
        if (event == null) {
            return;
        }
        if (event instanceof MouseEvent mouseEvent) {
            final int id = mouseEvent.getID();
            final boolean isDrag = id == MouseEvent.MOUSE_DRAGGED;
            if (!isDrag) {
                cursorDirty = true;
                if (id == MouseEvent.MOUSE_PRESSED
                        || id == MouseEvent.MOUSE_RELEASED
                        || id == MouseEvent.MOUSE_ENTERED
                        || id == MouseEvent.MOUSE_EXITED) {
                    explicitCursorDirty = true;
                }
            }
            if (id == MouseEvent.MOUSE_EXITED && mouseEvent.getComponent() instanceof Window) {
                pointerDirty = true;
                return;
            }
            try {
                final Point screen = mouseEvent.getLocationOnScreen();
                cachedScreenX = screen.x;
                cachedScreenY = screen.y;
                pointerSampleNanos = System.nanoTime();
                hasPointerSample = true;
                pointerDirty = false;
                return;
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
            pointerDirty = true;
            return;
        }
        if (event instanceof WindowEvent) {
            cursorDirty = true;
            explicitCursorDirty = true;
            pointerDirty = true;
            return;
        }
        cursorDirty = true;
        explicitCursorDirty = true;
        pointerDirty = true;
    }

    private void ensureEventListenerInstalled() {
        if (assumeListenerForTest) {
            listenerInstalled = true;
            return;
        }
        if (listenerInstalled || !active.get() || GraphicsEnvironment.isHeadless()) {
            return;
        }
        synchronized (this) {
            if (listenerInstalled || !active.get()) {
                return;
            }
            try {
                Toolkit.getDefaultToolkit().addAWTEventListener(eventListener, TRACKED_EVENT_MASK);
                listenerInstalled = true;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                observerFailures++;
            }
        }
    }

    private void markDirty() {
        dirtyMarks++;
        // Native setCursor/show/hide already update cursor directly; defer validate flush until drag ends.
        cursorDirty = true;
        pointerDirty = true;
    }

    private boolean isDragActiveSafely() {
        try {
            return dragActiveSupplier.getAsBoolean();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            return false;
        }
    }

    private boolean shouldUpdateCursorOnValidate(final Object unusedContainer) {
        validateCalls++;
        if (!active.get()) {
            validatePassed++;
            return true;
        }
        try {
            ensureEventListenerInstalled();
            if (!listenerInstalled) {
                validatePassed++;
                return true;
            }
            if (explicitCursorDirty) {
                explicitCursorDirty = false;
                cursorDirty = false;
                validatePassed++;
                return true;
            }
            if (isDragActiveSafely()) {
                validateElided++;
                return false;
            }
            if (cursorDirty) {
                cursorDirty = false;
                validatePassed++;
                return true;
            }
            validateElided++;
            return false;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            validatePassed++;
            return true;
        }
    }

    private boolean isPointerOutsideContainer(final Object candidate) {
        mousePosCalls++;
        if (!active.get() || !(candidate instanceof Component component)) {
            mousePosPassed++;
            return false;
        }
        try {
            ensureEventListenerInstalled();
            final int width = component.getWidth();
            final int height = component.getHeight();
            if (width <= 0 || height <= 0 || !component.isVisible()) {
                mousePosElided++;
                return true;
            }
            int screenX = 0;
            int screenY = 0;
            Component cursor = component;
            Window rootWindow = null;
            while (cursor != null) {
                if (!cursor.isVisible()) {
                    mousePosElided++;
                    return true;
                }
                screenX += cursor.getX();
                screenY += cursor.getY();
                if (cursor instanceof Window window) {
                    if (!window.isShowing()) {
                        mousePosElided++;
                        return true;
                    }
                    rootWindow = window;
                    break;
                }
                cursor = cursor.getParent();
            }
            if (rootWindow == null) {
                mousePosElided++;
                return true;
            }
            if (!refreshPointerSampleIfStale()) {
                mousePosPassed++;
                return false;
            }
            final int px = cachedScreenX;
            final int py = cachedScreenY;
            if (px < screenX || py < screenY || px >= screenX + width || py >= screenY + height) {
                mousePosElided++;
                return true;
            }
            mousePosPassed++;
            return false;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures++;
            mousePosPassed++;
            return false;
        }
    }

    private boolean refreshPointerSampleIfStale() {
        final long now = System.nanoTime();
        if (!pointerDirty && hasPointerSample && now - pointerSampleNanos <= POINTER_CACHE_TTL_NANOS) {
            return true;
        }
        final PointerInfo info = MouseInfo.getPointerInfo();
        if (info == null) {
            hasPointerSample = false;
            return false;
        }
        final Point location = info.getLocation();
        if (location == null) {
            hasPointerSample = false;
            return false;
        }
        cachedScreenX = location.x;
        cachedScreenY = location.y;
        pointerSampleNanos = now;
        hasPointerSample = true;
        pointerDirty = false;
        return true;
    }
}

package dev.turboism.adapter.cubism.warpalt;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.plugin.Registration;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Shared plugin-policy registry consulted by the exact warp drag-tick hook. */
public final class RuntimeWarpAltMirrorParticipation implements WarpAltMirrorParticipation {

    private static final int FALLBACK_QUEUE_CAPACITY = 64;
    private static final String FALLBACK_THREAD_NAME = "turboism-warp-alt-fallback";

    /** Package-private registration seam so tests can verify AWT listener mount/unmount without mutating the toolkit. */
    interface AwtListenerRegistrar {
        void add(AWTEventListener listener, long eventMask);

        void remove(AWTEventListener listener);
    }

    private static final AwtListenerRegistrar TOOLKIT_REGISTRAR = new AwtListenerRegistrar() {
        @Override
        public void add(final AWTEventListener listener, final long eventMask) {
            Toolkit.getDefaultToolkit().addAWTEventListener(listener, eventMask);
        }

        @Override
        public void remove(final AWTEventListener listener) {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
        }
    };

    private final AtomicInteger participants = new AtomicInteger();
    private final BooleanSupplier nativeActiveSupplier;
    private final AwtListenerRegistrar awtRegistrar;
    private final Executor injectedExecutor;
    private final Object fallbackLock = new Object();
    private final List<Consumer<FallbackGestureEvent>> fallbackListeners = new CopyOnWriteArrayList<>();
    private final AWTEventListener fallbackAwtListener = this::onFallbackAwtEvent;
    private final AtomicBoolean fallbackGestureArmed = new AtomicBoolean(false);
    private volatile boolean fallbackListenerMounted;
    private ExecutorService ownedFallbackExecutor;

    /** Creates a runtime warp alt-mirror participation service backed by the native bridge and Toolkit fallback. */
    public RuntimeWarpAltMirrorParticipation() {
        this(NativeWarpAltMirrorBridge::active, TOOLKIT_REGISTRAR, null);
    }

    RuntimeWarpAltMirrorParticipation(
            final BooleanSupplier nativeActiveSupplier,
            final AwtListenerRegistrar awtRegistrar,
            final Executor injectedExecutor) {
        this.nativeActiveSupplier = Objects.requireNonNull(nativeActiveSupplier, "nativeActiveSupplier");
        this.awtRegistrar = Objects.requireNonNull(awtRegistrar, "awtRegistrar");
        this.injectedExecutor = injectedExecutor;
    }

    @Override
    public Registration participate() {
        participants.incrementAndGet();
        return new Registration() {
            private boolean closed;

            @Override
            public synchronized void close() {
                if (closed) return;
                closed = true;
                if (participants.updateAndGet(count -> Math.max(0, count - 1)) == 0) {
                    NativeWarpAltMirrorBridge.setArmedAxis(0);
                }
            }
        };
    }

    @Override
    public boolean nativeMirrorActive() {
        final boolean active = nativeActiveSupplier.getAsBoolean();
        reconcileFallbackListenerForNativeState(active);
        return active;
    }

    @Override
    public Registration subscribeFallbackGestures(final Consumer<FallbackGestureEvent> listener) {
        Objects.requireNonNull(listener, "listener");
        synchronized (fallbackLock) {
            fallbackListeners.add(listener);
            reconcileFallbackListenerLocked(nativeActiveSupplier.getAsBoolean());
        }
        return new Registration() {
            private final AtomicBoolean closed = new AtomicBoolean(false);

            @Override
            public void close() {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                synchronized (fallbackLock) {
                    fallbackListeners.remove(listener);
                    reconcileFallbackListenerLocked(nativeActiveSupplier.getAsBoolean());
                }
            }
        };
    }

    @Override
    public void setArmedAxis(final int axis) {
        NativeWarpAltMirrorBridge.setArmedAxis(axis);
        reconcileFallbackListenerForNativeState(nativeActiveSupplier.getAsBoolean());
    }

    /** Reconciles the shared fallback AWT listener whenever native mirror availability changes mid-session. */
    void onNativeStateChanged() {
        reconcileFallbackListenerForNativeState(nativeActiveSupplier.getAsBoolean());
    }

    private void reconcileFallbackListenerForNativeState(final boolean nativeActive) {
        if (fallbackListeners.isEmpty() && !fallbackListenerMounted) {
            return;
        }
        final boolean desiredMounted = !fallbackListeners.isEmpty() && !nativeActive;
        if (desiredMounted == fallbackListenerMounted) {
            return;
        }
        synchronized (fallbackLock) {
            reconcileFallbackListenerLocked(nativeActiveSupplier.getAsBoolean());
        }
    }

    private void reconcileFallbackListenerLocked(final boolean nativeActive) {
        final boolean shouldMount = !fallbackListeners.isEmpty() && !nativeActive;
        if (shouldMount && !fallbackListenerMounted) {
            if (injectedExecutor == null && ownedFallbackExecutor == null) {
                ownedFallbackExecutor = RuntimeThreads.serialLane(
                        FALLBACK_QUEUE_CAPACITY,
                        RuntimeThreads.daemonThreadsWithFixedName(FALLBACK_THREAD_NAME));
            }
            awtRegistrar.add(fallbackAwtListener, AWTEvent.MOUSE_EVENT_MASK);
            fallbackListenerMounted = true;
        } else if (!shouldMount && fallbackListenerMounted) {
            unmountFallbackListenerLocked();
        }
    }

    @Override
    public int weightMirrorAppliedCount() {
        return NativeWarpAltMirrorBridge.weightMirrorAppliedCount();
    }

    @Override
    public int weightMirrorLastSourceIndex() {
        return NativeWarpAltMirrorBridge.weightMirrorLastSourceIndex();
    }

    @Override
    public int weightMirrorLastCounterpartIndex() {
        return NativeWarpAltMirrorBridge.weightMirrorLastCounterpartIndex();
    }

    boolean hasParticipants() {
        return participants.get() > 0;
    }

    boolean isFallbackListenerMounted() {
        synchronized (fallbackLock) {
            return fallbackListenerMounted;
        }
    }

    void resetSession() {
        participants.set(0);
        synchronized (fallbackLock) {
            fallbackListeners.clear();
            unmountFallbackListenerLocked();
        }
    }

    private void unmountFallbackListenerLocked() {
        fallbackGestureArmed.set(false);
        if (fallbackListenerMounted) {
            fallbackListenerMounted = false;
            awtRegistrar.remove(fallbackAwtListener);
        }
        if (ownedFallbackExecutor != null) {
            ownedFallbackExecutor.shutdownNow();
            ownedFallbackExecutor = null;
        }
    }

    private void onFallbackAwtEvent(final AWTEvent event) {
        if (!(event instanceof final MouseEvent mouseEvent)) {
            return;
        }
        if (mouseEvent.getButton() != MouseEvent.BUTTON1) {
            return;
        }
        if (mouseEvent.getID() == MouseEvent.MOUSE_PRESSED) {
            final boolean alt = (mouseEvent.getModifiersEx() & MouseEvent.ALT_DOWN_MASK) != 0;
            if (!alt || nativeMirrorActive()) {
                return;
            }
            final int axis = (mouseEvent.getModifiersEx() & MouseEvent.SHIFT_DOWN_MASK) != 0 ? 2 : 1;
            fallbackGestureArmed.set(true);
            dispatchFallbackEvent(new FallbackGestureEvent(FallbackGesturePhase.PRESSED, axis));
        } else if (mouseEvent.getID() == MouseEvent.MOUSE_RELEASED) {
            if (!fallbackGestureArmed.compareAndSet(true, false)) {
                return;
            }
            dispatchFallbackEvent(new FallbackGestureEvent(FallbackGesturePhase.RELEASED, 0));
        }
    }

    private void dispatchFallbackEvent(final FallbackGestureEvent gestureEvent) {
        final Executor target;
        synchronized (fallbackLock) {
            if (!fallbackListenerMounted || fallbackListeners.isEmpty()) {
                return;
            }
            target = injectedExecutor != null ? injectedExecutor : ownedFallbackExecutor;
        }
        if (target == null) {
            return;
        }
        try {
            target.execute(() -> deliverFallbackEvent(gestureEvent));
        } catch (RejectedExecutionException ignored) {
            // Bounded lane is saturated or shutting down; never block the EDT.
        }
    }

    private void deliverFallbackEvent(final FallbackGestureEvent gestureEvent) {
        for (final Consumer<FallbackGestureEvent> subscriber : fallbackListeners) {
            try {
                subscriber.accept(gestureEvent);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }
}

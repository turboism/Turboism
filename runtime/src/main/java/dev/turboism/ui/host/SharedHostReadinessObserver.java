package dev.turboism.ui.host;

import dev.turboism.mapping.verification.ReviewedResourceTable;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single session-scoped observer watching host readiness surfaces via one shared
 * {@link AWTEventListener}.
 *
 * <p>The observer is strictly event-driven: it mounts at most one global AWT listener only while
 * readiness subscribers exist and the host has not yet reached its target ready state
 * ({@link EditorUiFamily#PANEL} and {@link EditorUiFamily#MENU} ready). As soon as the host
 * becomes ready, all subscribers detach, or the lifecycle closes, the global listener is
 * immediately removed. It re-mounts only when the host transitions to
 * {@link EditorUiHostSnapshot.State#REPLACING} or {@link EditorUiHostSnapshot.State#ABSENT} while
 * subscribers remain active.</p>
 */
final class SharedHostReadinessObserver {

    static final long READINESS_EVENT_MASK = AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK;

    private static final String UI_HOST_READINESS_TABLE = "ui-host-readiness";
    private static final String OPENGL_VIEWPORT_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "openGlViewportClass");
    private static final String GL_WRAPPER_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "glWrapperClass");
    private static final String MENU_BAR_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "menuBarClass");
    private static final String MAIN_FRAME_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "mainFrameClass");

    /** Seam for installing and removing the single global AWT listener (testable in headless JVMs). */
    interface AwtListenerRegistrar {
        /**
         * Registers a global AWT event listener if supported by the current environment.
         *
         * @param listener the listener to register
         * @param eventMask the AWT event mask
         * @return {@code true} if the listener was mounted
         */
        boolean add(AWTEventListener listener, long eventMask);

        /**
         * Removes a previously registered global AWT event listener.
         *
         * @param listener the listener to remove
         */
        void remove(AWTEventListener listener);
    }

    private static final AwtListenerRegistrar TOOLKIT_REGISTRAR = new AwtListenerRegistrar() {
        @Override
        public boolean add(final AWTEventListener listener, final long eventMask) {
            if (GraphicsEnvironment.isHeadless()) {
                return false;
            }
            Toolkit.getDefaultToolkit().addAWTEventListener(listener, eventMask);
            return true;
        }

        @Override
        public void remove(final AWTEventListener listener) {
            if (!GraphicsEnvironment.isHeadless()) {
                Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
            }
        }
    };

    private final AwtListenerRegistrar registrar;
    private final Runnable onReadinessSurfaceObserved;
    private final AtomicBoolean deferredQueued = new AtomicBoolean();
    private final AWTEventListener awtListener = this::onAwtEvent;
    private boolean mounted;
    private boolean closed;
    private int subscriberCount;
    private boolean targetReady;

    SharedHostReadinessObserver(final Runnable onReadinessSurfaceObserved) {
        this(TOOLKIT_REGISTRAR, onReadinessSurfaceObserved);
    }

    SharedHostReadinessObserver(
            final AwtListenerRegistrar registrar, final Runnable onReadinessSurfaceObserved) {
        this.registrar = Objects.requireNonNull(registrar, "registrar");
        this.onReadinessSurfaceObserved =
                Objects.requireNonNull(onReadinessSurfaceObserved, "onReadinessSurfaceObserved");
    }

    synchronized void onSubscriberAdded(final EditorUiHostSnapshot currentSnapshot) {
        if (closed) {
            return;
        }
        subscriberCount++;
        targetReady = isTargetReady(currentSnapshot);
        reconcileMountLocked(shouldWatch(currentSnapshot));
    }

    synchronized void onSubscriberRemoved(final EditorUiHostSnapshot currentSnapshot) {
        if (subscriberCount > 0) {
            subscriberCount--;
        }
        if (closed || subscriberCount == 0) {
            unmountLocked();
            return;
        }
        targetReady = isTargetReady(currentSnapshot);
        reconcileMountLocked(shouldWatch(currentSnapshot));
    }

    synchronized void onSnapshotChanged(final EditorUiHostSnapshot snapshot) {
        if (closed) {
            return;
        }
        final boolean ready = isTargetReady(snapshot);
        targetReady = ready;
        if (ready || snapshot.state() == EditorUiHostSnapshot.State.CLOSED) {
            unmountLocked();
            return;
        }
        if (snapshot.state() == EditorUiHostSnapshot.State.REPLACING
                || snapshot.state() == EditorUiHostSnapshot.State.ABSENT) {
            reconcileMountLocked(subscriberCount > 0);
        }
    }

    synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        subscriberCount = 0;
        unmountLocked();
    }

    synchronized boolean isMounted() {
        return mounted;
    }

    static boolean isTargetReady(final EditorUiHostSnapshot snapshot) {
        return snapshot != null
                && snapshot.isReady(EditorUiFamily.PANEL)
                && snapshot.isReady(EditorUiFamily.MENU);
    }

    private boolean shouldWatch(final EditorUiHostSnapshot snapshot) {
        return !closed && subscriberCount > 0 && !isTargetReady(snapshot)
                && snapshot.state() != EditorUiHostSnapshot.State.CLOSED;
    }

    private void reconcileMountLocked(final boolean shouldBeMounted) {
        if (shouldBeMounted && !mounted) {
            mounted = registrar.add(awtListener, READINESS_EVENT_MASK);
        } else if (!shouldBeMounted && mounted) {
            unmountLocked();
        }
    }

    private void unmountLocked() {
        deferredQueued.set(false);
        if (!mounted) {
            return;
        }
        mounted = false;
        registrar.remove(awtListener);
    }

    private void onAwtEvent(final AWTEvent event) {
        final boolean active;
        synchronized (this) {
            active = mounted && !closed && !targetReady && subscriberCount > 0;
        }
        if (!active || !isHostReadinessSurfaceEvent(event)) {
            return;
        }
        if (deferredQueued.compareAndSet(false, true)) {
            EdtDispatch.postDeferred("shared-host-readiness-observer", () -> {
                deferredQueued.set(false);
                final boolean stillActive;
                synchronized (this) {
                    stillActive = mounted && !closed && !targetReady && subscriberCount > 0;
                }
                if (stillActive) {
                    onReadinessSurfaceObserved.run();
                }
            });
        }
    }

    static boolean isHostReadinessSurfaceEvent(final AWTEvent event) {
        if (event instanceof ContainerEvent containerEvent
                && containerEvent.getID() == ContainerEvent.COMPONENT_ADDED) {
            return isReadinessComponent(containerEvent.getChild());
        }
        if (event instanceof WindowEvent windowEvent && windowEvent.getID() == WindowEvent.WINDOW_OPENED) {
            return isReadinessComponent(windowEvent.getWindow());
        }
        return false;
    }

    static boolean isReadinessComponent(final Component component) {
        if (component == null) {
            return false;
        }
        for (Class<?> type = component.getClass(); type != null; type = type.getSuperclass()) {
            final String name = type.getName();
            if (OPENGL_VIEWPORT_CLASS.equals(name)
                    || GL_WRAPPER_CLASS.equals(name)
                    || MENU_BAR_CLASS.equals(name)
                    || MAIN_FRAME_CLASS.equals(name)) {
                return true;
            }
        }
        return false;
    }
}

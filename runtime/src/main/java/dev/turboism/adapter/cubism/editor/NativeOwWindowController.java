package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.WindowEvent;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Event-driven discovery and lifecycle controller for the Cubism Original Workflow viewer window
 * ({@code OWViewer} / {@code OWViewerDropFrame} / {@code OWPreviewWidget}).
 *
 * <p>Uses AWT {@link WindowEvent} and {@link HierarchyEvent} listeners combined with
 * {@link CompletableFuture} notifications — zero polling, zero timers, and zero sleep loops.</p>
 */
final class NativeOwWindowController {

    private static final CopyOnWriteArrayList<Runnable> LIFECYCLE_WAITERS = new CopyOnWriteArrayList<>();

    private NativeOwWindowController() {}

    /**
     * Live handle to an open Original Workflow viewer session.
     *
     * @param uiModel the host OW UI model instance
     * @param viewer the host {@code OWViewer} instance
     * @param project the host {@code OWData_Project} instance (may be {@code null} if unloaded)
     * @param previewWidget the host {@code OWPreviewWidget} instance (may be {@code null})
     * @param previewController the host v2 preview controller (may be {@code null} on v1 or 5.2.00-5.2.02)
     * @param swingWindow the underlying Swing {@link Window} (may be {@code null})
     */
    record LiveOwSession(
            Object uiModel,
            Object viewer,
            Object project,
            Object previewWidget,
            Object previewController,
            Window swingWindow) {

        boolean isActiveWindow() {
            return swingWindow != null && swingWindow.isShowing() && swingWindow.isActive();
        }

        boolean isOpenWindow() {
            return swingWindow == null || swingWindow.isShowing();
        }
    }

    /** Notifies registered event-driven waiters that an OW viewer window state changed. */
    static void notifyLifecycleWaiters() {
        for (final Runnable waiter : LIFECYCLE_WAITERS) {
            try {
                waiter.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    /**
     * Returns active waiter count for leak-free lifecycle unit tests.
     *
     * @return current number of registered lifecycle waiters
     */
    static int lifecycleWaiterCountForTest() {
        return LIFECYCLE_WAITERS.size();
    }

    /**
     * Waits event-driven (without polling or timers) for an OW viewer session to appear.
     *
     * @param sessionFinder finds the live session if present
     * @param timeoutMillis maximum wait duration in milliseconds
     * @return the discovered session, or {@code null} if the timeout elapsed
     */
    static LiveOwSession awaitSessionEventDriven(
            final Supplier<LiveOwSession> sessionFinder, final long timeoutMillis) {
        Objects.requireNonNull(sessionFinder, "sessionFinder");
        final LiveOwSession immediate = sessionFinder.get();
        if (immediate != null) {
            return immediate;
        }
        if (SwingUtilities.isEventDispatchThread() || timeoutMillis <= 0L) {
            return null;
        }
        final CompletableFuture<LiveOwSession> discovered = new CompletableFuture<>();
        final Runnable check = () -> {
            if (discovered.isDone()) {
                return;
            }
            final LiveOwSession found = sessionFinder.get();
            if (found != null) {
                discovered.complete(found);
            }
        };
        final AWTEventListener awtListener = event -> {
            if (isWindowLifecycleEvent(event)) {
                check.run();
            }
        };
        final Toolkit toolkit = Toolkit.getDefaultToolkit();
        LIFECYCLE_WAITERS.add(check);
        toolkit.addAWTEventListener(awtListener, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.HIERARCHY_EVENT_MASK);
        try {
            check.run();
            if (discovered.isDone()) {
                return discovered.getNow(null);
            }
            return discovered.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (TimeoutException | ExecutionException timedOut) {
            return sessionFinder.get();
        } finally {
            LIFECYCLE_WAITERS.remove(check);
            toolkit.removeAWTEventListener(awtListener);
            discovered.cancel(false);
        }
    }

    static boolean isWindowLifecycleEvent(final AWTEvent event) {
        if (event instanceof WindowEvent windowEvent) {
            final int id = windowEvent.getID();
            return id == WindowEvent.WINDOW_OPENED
                    || id == WindowEvent.WINDOW_ACTIVATED
                    || id == WindowEvent.WINDOW_DEACTIVATED
                    || id == WindowEvent.WINDOW_CLOSED;
        }
        if (event instanceof HierarchyEvent hierarchyEvent) {
            return hierarchyEvent.getID() == HierarchyEvent.HIERARCHY_CHANGED
                    && (hierarchyEvent.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0;
        }
        return false;
    }

    /**
     * Resolves the currently active or open Original Workflow viewer session on the host thread.
     *
     * @param profile reviewed per-version OW host profile
     * @param hostLoader class loader containing Cubism host classes
     * @return the live OW session, or {@code null} when no OWViewer window is open
     */
    static LiveOwSession findLiveSession(final OwExpressionPoseHostProfile profile, final ClassLoader hostLoader) {
        Objects.requireNonNull(profile, "profile");
        if (hostLoader == null) {
            return null;
        }
        final Object dropFrame = readDropFrameSingleton(profile, hostLoader);
        if (dropFrame == null) {
            return null;
        }
        final Object rawUiModels = invokeZeroArgOrNull(dropFrame, profile.dropFrameUiModelListGetter());
        if (!(rawUiModels instanceof List<?> uiModels) || uiModels.isEmpty()) {
            return null;
        }
        LiveOwSession fallbackOpen = null;
        for (final Object uiModel : uiModels) {
            if (uiModel == null) {
                continue;
            }
            final LiveOwSession candidate = buildSession(profile, uiModel);
            if (candidate == null || !candidate.isOpenWindow()) {
                continue;
            }
            if (candidate.isActiveWindow()) {
                return candidate;
            }
            if (fallbackOpen == null) {
                fallbackOpen = candidate;
            }
        }
        return fallbackOpen;
    }

    static LiveOwSession buildSession(final OwExpressionPoseHostProfile profile, final Object uiModel) {
        final Object viewer = invokeZeroArgOrNull(uiModel, profile.uiModelViewerGetter());
        if (viewer == null) {
            return null;
        }
        final Object project = invokeZeroArgOrNull(uiModel, profile.uiModelProjectGetter());
        final Object mainFrame = invokeZeroArgOrNull(viewer, profile.viewerMainFrameGetter());
        final Object previewWidget =
                mainFrame == null ? null : invokeZeroArgOrNull(mainFrame, profile.mainFramePreviewGetter());
        final Object cFrame =
                mainFrame == null ? null : invokeZeroArgOrNull(mainFrame, profile.mainFrameCFrameGetter());
        final Object rawWindow = cFrame == null ? null : invokeZeroArgOrNull(cFrame, profile.cFrameSwingGetter());
        final Window swingWindow = rawWindow instanceof Window w ? w : null;
        final Object previewController = profile.uiModelPreviewControllerGetter() == null
                ? null
                : invokeZeroArgOrNull(uiModel, profile.uiModelPreviewControllerGetter());
        return new LiveOwSession(uiModel, viewer, project, previewWidget, previewController, swingWindow);
    }

    private static Object readDropFrameSingleton(
            final OwExpressionPoseHostProfile profile, final ClassLoader hostLoader) {
        try {
            final Class<?> dropFrameType = Class.forName(profile.dropFrameClass(), false, hostLoader);
            final Method getter = dropFrameType.getMethod(profile.dropFrameSingletonGetter());
            return getter.invoke(null);
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    static Object invokeZeroArgOrNull(final Object target, final String methodName) {
        if (target == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        try {
            final Method method = target.getClass().getMethod(methodName);
            return method.invoke(target);
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    static <T> T onHostThread(final String operation, final Supplier<T> action) {
        return EditorHostThread.dispatch(operation, action);
    }
}

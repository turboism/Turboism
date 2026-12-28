package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.WindowEvent;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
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

    /**
     * Waits event-driven (without polling or timers) for an OW lifecycle condition to become true.
     *
     * @param condition predicate evaluated on initial check and on AWT window/hierarchy events
     * @param timeoutMillis maximum wait duration in milliseconds
     * @return {@code true} if the condition became true before timeout
     */
    static boolean awaitConditionEventDriven(final BooleanSupplier condition, final long timeoutMillis) {
        Objects.requireNonNull(condition, "condition");
        if (condition.getAsBoolean()) {
            return true;
        }
        if (SwingUtilities.isEventDispatchThread() || timeoutMillis <= 0L) {
            return condition.getAsBoolean();
        }
        final CompletableFuture<Boolean> completed = new CompletableFuture<>();
        final Runnable check = () -> {
            if (completed.isDone()) {
                return;
            }
            if (condition.getAsBoolean()) {
                completed.complete(Boolean.TRUE);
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
            if (completed.isDone()) {
                return Boolean.TRUE.equals(completed.getNow(Boolean.FALSE));
            }
            return Boolean.TRUE.equals(completed.get(timeoutMillis, TimeUnit.MILLISECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return condition.getAsBoolean();
        } catch (TimeoutException | ExecutionException timedOut) {
            return condition.getAsBoolean();
        } finally {
            LIFECYCLE_WAITERS.remove(check);
            toolkit.removeAWTEventListener(awtListener);
            completed.cancel(false);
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
        if (rawUiModels instanceof List<?> uiModels && !uiModels.isEmpty()) {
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
            if (fallbackOpen != null) {
                return fallbackOpen;
            }
        }
        final Window dropFrameWindow = resolveDropFrameWindow(profile, dropFrame);
        if (dropFrameWindow != null && dropFrameWindow.isShowing()) {
            return new LiveOwSession(null, null, null, null, null, dropFrameWindow);
        }
        return null;
    }

    static void openViewerWindow(
            final OwExpressionPoseHostProfile profile,
            final ClassLoader hostLoader,
            final LiveOwSession existingSession) {
        Objects.requireNonNull(profile, "profile");
        if (existingSession != null && existingSession.viewer() != null) {
            invokeZeroArgOrNull(existingSession.viewer(), profile.viewerShowMethod());
            if (existingSession.swingWindow() != null) {
                existingSession.swingWindow().setVisible(true);
                existingSession.swingWindow().toFront();
            }
            notifyLifecycleWaiters();
            return;
        }
        if (hostLoader == null) {
            throw new IllegalStateException("Cubism host ClassLoader is unavailable.");
        }
        final Object dropFrame = getOrCreateDropFrame(profile, hostLoader);
        if (dropFrame == null) {
            throw new IllegalStateException("Cubism OWViewerDropFrame could not be opened.");
        }
        final Object rawUiModels = invokeZeroArgOrNull(dropFrame, profile.dropFrameUiModelListGetter());
        if (rawUiModels instanceof List<?> uiModels && !uiModels.isEmpty()) {
            for (final Object uiModel : uiModels) {
                if (uiModel == null) {
                    continue;
                }
                final Object viewer = invokeZeroArgOrNull(uiModel, profile.uiModelViewerGetter());
                if (viewer != null) {
                    invokeZeroArgOrNull(viewer, profile.viewerShowMethod());
                    notifyLifecycleWaiters();
                    return;
                }
            }
        }
        final Window dropFrameWindow = resolveDropFrameWindow(profile, dropFrame);
        if (dropFrameWindow != null) {
            dropFrameWindow.setVisible(true);
            dropFrameWindow.toFront();
        }
        notifyLifecycleWaiters();
    }

    static void closeViewerWindow(
            final OwExpressionPoseHostProfile profile,
            final ClassLoader hostLoader,
            final LiveOwSession existingSession) {
        Objects.requireNonNull(profile, "profile");
        if (existingSession != null) {
            if (existingSession.viewer() != null) {
                invokeZeroArgOrNull(existingSession.viewer(), profile.viewerDisposeMethod());
            }
            if (existingSession.swingWindow() != null) {
                existingSession.swingWindow().dispose();
            }
        }
        if (hostLoader != null) {
            final Object dropFrame = readDropFrameSingleton(profile, hostLoader);
            if (dropFrame != null) {
                if (!invokeDropFrameExit(profile, dropFrame)) {
                    final Window dropFrameWindow = resolveDropFrameWindow(profile, dropFrame);
                    if (dropFrameWindow != null) {
                        dropFrameWindow.dispose();
                    }
                }
            }
        }
        notifyLifecycleWaiters();
    }

    static Object openProjectFile(
            final OwExpressionPoseHostProfile profile, final ClassLoader hostLoader, final File model3JsonFile) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(model3JsonFile, "model3JsonFile");
        if (hostLoader == null) {
            throw new IllegalStateException("Cubism host ClassLoader is unavailable.");
        }
        final Object dropFrame = getOrCreateDropFrame(profile, hostLoader);
        if (dropFrame == null) {
            throw new IllegalStateException("Cubism OWViewerDropFrame could not be opened.");
        }
        try {
            final Method openMethod = HostHandleBinder.publicMethod(
                    dropFrame.getClass(), profile.dropFrameOpenModel3JsonMethod(), File.class);
            final Object result = HostHandleBinder.invokeMethod(openMethod, dropFrame, model3JsonFile);
            notifyLifecycleWaiters();
            return result;
        } catch (InvocationTargetException invocationFailure) {
            final Throwable cause = invocationFailure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Failed to open OW project: " + model3JsonFile.getPath(), cause);
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException(
                    "OWViewerDropFrame#" + profile.dropFrameOpenModel3JsonMethod() + "(File) is unavailable.",
                    unavailable);
        }
    }

    static Window resolveDropFrameWindow(final OwExpressionPoseHostProfile profile, final Object dropFrame) {
        final Object mainFrame = invokeZeroArgOrNull(dropFrame, profile.dropFrameMainFrameGetter());
        final Object rawWindow = mainFrame == null ? null : invokeZeroArgOrNull(mainFrame, profile.cFrameSwingGetter());
        return rawWindow instanceof Window w ? w : null;
    }

    private static Object getOrCreateDropFrame(
            final OwExpressionPoseHostProfile profile, final ClassLoader hostLoader) {
        final Object existing = readDropFrameSingleton(profile, hostLoader);
        if (existing != null) {
            return existing;
        }
        try {
            final Class<?> dropFrameType = HostClassCache.load(hostLoader, profile.dropFrameClass(), false);
            final Field companionField = HostHandleBinder.publicField(dropFrameType, profile.dropFrameCompanionField());
            final Object companion = companionField.get(null);
            if (companion == null) {
                return null;
            }
            final Method instanceGetter =
                    HostHandleBinder.publicMethod(companion.getClass(), profile.dropFrameInstanceGetter());
            return HostHandleBinder.invokeMethod(instanceGetter, companion);
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    private static boolean invokeDropFrameExit(final OwExpressionPoseHostProfile profile, final Object dropFrame) {
        try {
            final Method exitMethod = HostHandleBinder.declaredMethodMember(
                    dropFrame.getClass(), profile.dropFrameExitMethod(), dropFrame.getClass());
            exitMethod.setAccessible(true);
            HostHandleBinder.invokeMethod(exitMethod, null, dropFrame);
            return true;
        } catch (ReflectiveOperationException unavailable) {
            return false;
        }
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
            final Class<?> dropFrameType = HostClassCache.load(hostLoader, profile.dropFrameClass(), false);
            final Method getter = HostHandleBinder.publicMethod(dropFrameType, profile.dropFrameSingletonGetter());
            return HostHandleBinder.invokeMethod(getter, null);
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    static Object invokeZeroArgOrNull(final Object target, final String methodName) {
        if (target == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        final Optional<OwViewerMemberCache.HostMember> member =
                OwViewerMemberCache.zeroArgMember(target.getClass(), methodName);
        if (member.isEmpty()) {
            return null;
        }
        try {
            return member.get().invoke(target);
        } catch (InvocationTargetException unavailable) {
            return null;
        }
    }

    static <T> T onHostThread(final String operation, final Supplier<T> action) {
        return EditorHostThread.dispatch(operation, action);
    }
}

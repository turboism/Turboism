package dev.turboism.test.ui;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.awt.event.WindowStateListener;
import java.beans.PropertyChangeListener;
import java.lang.reflect.InvocationTargetException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JDialog;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;

/**
 * Strictly event-driven Swing/AWT synchronization helpers for UI tests.
 *
 * <p>Every wait method registers the corresponding AWT/Swing listener on the Event Dispatch Thread
 * (EDT) and blocks on a {@link CountDownLatch} until the state transition occurs or the timeout
 * expires, without timers or {@code Thread.sleep} polling loops.
 */
public final class SwingSync {

    /** Default maximum duration for event-driven Swing waits. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

    private static final String ICONIFICATION_WAIT = "awaitIconification";
    private static final String ICONIFICATION_FAILURE = "Missing frame iconification transition to ";
    private static final int SINGLE_TRANSITION = 1;
    private static final int WM_BARRIER_WIDTH = 100;
    private static final int WM_BARRIER_HEIGHT = 50;

    private SwingSync() {}

    /**
     * Flushes all currently queued EDT events and synchronizes the native AWT toolkit when running
     * with a display.
     */
    public static void flushEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            runOnEdt(() -> {});
        }
        if (!GraphicsEnvironment.isHeadless()) {
            Toolkit.getDefaultToolkit().sync();
        }
    }

    /**
     * Executes {@code action} synchronously on the EDT.
     *
     * @param action action to run on the EDT
     */
    public static void runOnEdt(final Runnable action) {
        Objects.requireNonNull(action, "action");
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
            return;
        }
        try {
            SwingUtilities.invokeAndWait(action);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while executing action on EDT", interrupted);
        } catch (InvocationTargetException invocation) {
            throw unwrapEdtFailure(invocation);
        }
    }

    /**
     * Executes {@code action} synchronously on the EDT and returns its result.
     *
     * @param action callable to run on the EDT
     * @param <T> return value type
     * @return value returned by {@code action}
     */
    public static <T> T callOnEdt(final Callable<T> action) {
        Objects.requireNonNull(action, "action");
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnEdt(() -> {
            try {
                result.set(action.call());
            } catch (Throwable throwable) {
                failure.set(throwable);
            }
        });
        final Throwable thrown = failure.get();
        if (thrown != null) {
            if (thrown instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (thrown instanceof Error error) {
                throw error;
            }
            throw new AssertionError("EDT callable failed", thrown);
        }
        return result.get();
    }

    /**
     * Waits until {@code component.isShowing()} becomes {@code true} using a {@link
     * HierarchyListener}.
     *
     * @param component Swing/AWT component expected to become showing
     * @param timeout maximum duration to wait
     */
    public static void awaitShowing(final Component component, final Duration timeout) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitShowing");

        final CountDownLatch latch = new CountDownLatch(1);
        final HierarchyListener listener = event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && component.isShowing()) {
                latch.countDown();
            }
        };
        runOnEdt(() -> {
            component.addHierarchyListener(listener);
            if (component.isShowing()) {
                latch.countDown();
            }
        });
        try {
            syncIfDisplayable();
            awaitLatch(latch, timeout, "Component did not become showing: " + describe(component));
        } finally {
            runOnEdt(() -> component.removeHierarchyListener(listener));
        }
    }

    /**
     * Waits until {@code window} is opened and showing using a {@link WindowListener}.
     *
     * @param window top-level window expected to open
     * @param timeout maximum duration to wait
     */
    public static void awaitWindowOpened(final Window window, final Duration timeout) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitWindowOpened");

        final CountDownLatch latch = new CountDownLatch(1);
        final WindowListener listener = new WindowAdapter() {
            @Override
            public void windowOpened(final WindowEvent event) {
                latch.countDown();
            }
        };
        runOnEdt(() -> {
            window.addWindowListener(listener);
            if (window.isShowing()) {
                latch.countDown();
            }
        });
        try {
            syncIfDisplayable();
            awaitLatch(latch, timeout, "Window did not open: " + describe(window));
        } finally {
            runOnEdt(() -> window.removeWindowListener(listener));
        }
    }

    /**
     * Waits until {@code window} becomes active using a {@link WindowListener}.
     *
     * @param window top-level window expected to become active
     * @param timeout maximum duration to wait
     */
    public static void awaitWindowActivated(final Window window, final Duration timeout) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitWindowActivated");

        final CountDownLatch latch = new CountDownLatch(1);
        final WindowListener listener = new WindowAdapter() {
            @Override
            public void windowActivated(final WindowEvent event) {
                latch.countDown();
            }
        };
        runOnEdt(() -> {
            window.addWindowListener(listener);
            if (window.isActive()) {
                latch.countDown();
            }
        });
        try {
            syncIfDisplayable();
            awaitLatch(latch, timeout, "Window did not become active: " + describe(window));
        } finally {
            runOnEdt(() -> window.removeWindowListener(listener));
        }
    }

    /**
     * Waits until {@code window} is closed (no longer displayable) using a {@link WindowListener}.
     *
     * @param window top-level window expected to close
     * @param timeout maximum duration to wait
     */
    public static void awaitWindowClosed(final Window window, final Duration timeout) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitWindowClosed");

        final CountDownLatch latch = new CountDownLatch(1);
        final WindowListener listener = new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                latch.countDown();
            }
        };
        runOnEdt(() -> {
            window.addWindowListener(listener);
            if (!window.isDisplayable()) {
                latch.countDown();
            }
        });
        try {
            syncIfDisplayable();
            awaitLatch(latch, timeout, "Window did not close: " + describe(window));
        } finally {
            runOnEdt(() -> window.removeWindowListener(listener));
        }
    }

    /**
     * Waits until {@code component} becomes the global keyboard focus owner using a {@link
     * PropertyChangeListener} on {@link KeyboardFocusManager}.
     *
     * @param component component expected to own keyboard focus
     * @param timeout maximum duration to wait
     */
    public static void awaitFocusOwner(final Component component, final Duration timeout) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitFocusOwner");

        final CountDownLatch latch = new CountDownLatch(1);
        final KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        final PropertyChangeListener listener = event -> {
            if (Objects.equals(event.getNewValue(), component)) {
                latch.countDown();
            }
        };
        runOnEdt(() -> {
            focusManager.addPropertyChangeListener("focusOwner", listener);
            if (Objects.equals(focusManager.getFocusOwner(), component)) {
                latch.countDown();
            }
        });
        try {
            syncIfDisplayable();
            awaitLatch(latch, timeout, "Component did not gain focus: " + describe(component));
        } finally {
            runOnEdt(() -> focusManager.removePropertyChangeListener("focusOwner", listener));
        }
    }

    /**
     * Waits until {@code component} emits a {@link ComponentEvent#COMPONENT_RESIZED} event after
     * invoking {@code trigger} on the EDT.
     *
     * @param component component expected to resize
     * @param trigger EDT action that triggers the resize
     * @param timeout maximum duration to wait
     */
    public static void awaitComponentResized(
            final Component component, final Runnable trigger, final Duration timeout) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitComponentResized");

        final CountDownLatch latch = new CountDownLatch(1);
        final ComponentListener listener = new ComponentAdapter() {
            @Override
            public void componentResized(final ComponentEvent event) {
                latch.countDown();
            }
        };
        runOnEdt(() -> {
            component.addComponentListener(listener);
            trigger.run();
        });
        try {
            syncIfDisplayable();
            awaitLatch(latch, timeout, "Component did not resize: " + describe(component));
        } finally {
            runOnEdt(() -> component.removeComponentListener(listener));
        }
    }

    /**
     * Waits for the window manager to confirm a minimize or restore request.
     *
     * @param frame target window
     * @param expectedState Frame.ICONIFIED or Frame.NORMAL
     * @param trigger action that requests the transition on the event thread
     */
    public static void awaitIconification(final Frame frame, final int expectedState, final Runnable trigger) {
        assertNotOnEdt(ICONIFICATION_WAIT);
        final CountDownLatch latch = new CountDownLatch(SINGLE_TRANSITION);
        final WindowStateListener listener = event -> {
            if ((event.getOldState() & Frame.ICONIFIED) != expectedState
                    && (event.getNewState() & Frame.ICONIFIED) == expectedState) {
                latch.countDown();
            }
        };
        try {
            runOnEdt(() -> {
                frame.addWindowStateListener(listener);
                trigger.run();
            });
            awaitLatch(latch, DEFAULT_TIMEOUT, ICONIFICATION_FAILURE + expectedState);
        } finally {
            runOnEdt(() -> frame.removeWindowStateListener(listener));
        }
    }

    /**
     * Forces a FIFO round-trip through the window manager (for example Openbox) using {@link
     * #DEFAULT_TIMEOUT} so any prior asynchronous X11 {@code ConfigureRequest} / {@code
     * ConfigureNotify} transitions on other windows have settled before the next mutation or
     * geometry assertion runs.
     */
    public static void awaitWindowManagerRoundTrip() {
        awaitWindowManagerRoundTrip(DEFAULT_TIMEOUT);
    }

    /**
     * Forces a FIFO round-trip through the window manager (for example Openbox) by activating and
     * disposing a transient ownerless dialog so any prior asynchronous X11 {@code ConfigureRequest}
     * / {@code ConfigureNotify} transitions on other windows have settled.
     *
     * @param timeout maximum duration to wait for the barrier dialog to activate and close
     */
    public static void awaitWindowManagerRoundTrip(final Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitWindowManagerRoundTrip");
        if (GraphicsEnvironment.isHeadless()) {
            flushEdt();
            return;
        }
        final JDialog barrier = callOnEdt(() -> {
            final JDialog dialog = new JDialog((Frame) null, "wm-sync-barrier", false);
            dialog.setBounds(0, 0, WM_BARRIER_WIDTH, WM_BARRIER_HEIGHT);
            dialog.setVisible(true);
            return dialog;
        });
        try {
            awaitWindowActivated(barrier, timeout);
            flushEdt();
        } finally {
            runOnEdt(barrier::dispose);
            awaitWindowClosed(barrier, timeout);
            flushEdt();
        }
    }

    /**
     * Waits until {@code window} is opened, showing, activated (when focusable), and synchronized
     * through the window manager.
     *
     * @param window top-level window expected to be ready
     * @param timeout maximum duration to wait for each synchronization stage
     */
    public static void awaitWindowReady(final Window window, final Duration timeout) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitWindowReady");
        awaitWindowOpened(window, timeout);
        awaitShowing(window, timeout);
        if (!GraphicsEnvironment.isHeadless() && callOnEdt(window::getFocusableWindowState)) {
            awaitWindowActivated(window, timeout);
        }
        flushEdt();
        awaitWindowManagerRoundTrip(timeout);
    }

    /**
     * Waits for an initial paint event on {@code paintTarget} (or {@code window} when {@code
     * paintTarget} is {@code null}) using {@link AWTEvent#PAINT_EVENT_MASK}, then performs a window
     * manager round-trip barrier and EDT flush so asynchronous X11 {@code Expose} / {@code
     * ConfigureNotify} events have settled before idle-repaint or pixel assertions run.
     *
     * @param window top-level window hosting the painted component
     * @param paintTarget target component whose paint event is awaited, or {@code null} to match
     *     {@code window}
     * @param timeout maximum duration to wait for initial paint and WM settling
     */
    public static void awaitInitialPaintSettled(
            final Window window, final Component paintTarget, final Duration timeout) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(timeout, "timeout");
        assertNotOnEdt("awaitInitialPaintSettled");

        final Component target = paintTarget != null ? paintTarget : window;
        awaitShowing(target, timeout);
        if (GraphicsEnvironment.isHeadless()) {
            flushEdt();
            return;
        }
        if (target instanceof javax.swing.JComponent) {
            runOnEdt(() -> {
                target.repaint();
                javax.swing.RepaintManager.currentManager((javax.swing.JComponent) target)
                        .paintDirtyRegions();
            });
            syncIfDisplayable();
        } else {
            final CountDownLatch painted = new CountDownLatch(SINGLE_TRANSITION);
            final AWTEventListener listener = event -> {
                final Object source = event.getSource();
                if (source == target || source == window) {
                    painted.countDown();
                }
            };
            final Toolkit toolkit = Toolkit.getDefaultToolkit();
            toolkit.addAWTEventListener(listener, AWTEvent.PAINT_EVENT_MASK);
            try {
                runOnEdt(() -> {
                    target.repaint();
                    window.repaint();
                });
                syncIfDisplayable();
                awaitLatch(painted, timeout, "Initial paint did not arrive for " + describe(target));
            } finally {
                toolkit.removeAWTEventListener(listener);
            }
        }
        awaitWindowManagerRoundTrip(timeout);
        flushEdt();
    }

    /**
     * Returns the screen location of {@code window}'s client content area, accounting for native
     * window-manager decorations ({@link Window#getInsets()}).
     *
     * @param window showing top-level window
     * @return screen-space top-left point of the window's content area
     */
    public static Point contentLocationOnScreen(final Window window) {
        Objects.requireNonNull(window, "window");
        return callOnEdt(() -> {
            if (window instanceof RootPaneContainer rootPaneContainer) {
                final Container contentPane = rootPaneContainer.getContentPane();
                if (contentPane != null && contentPane.isShowing()) {
                    return contentPane.getLocationOnScreen();
                }
            }
            final Point location = window.getLocationOnScreen();
            final Insets insets = window.getInsets();
            return new Point(location.x + insets.left, location.y + insets.top);
        });
    }

    /**
     * Returns whether {@code actual} matches {@code expected} either exactly or after an X11
     * window-manager reparenting inset shift ({@code dx = ±insets.left, dy = ±insets.top}, such as
     * Openbox's 1px border and 20px title bar).
     *
     * @param expected expected top-left location
     * @param actual observed top-left location
     * @param insets window decoration insets reported by {@link Window#getInsets()}
     * @return {@code true} if {@code actual} is equivalent to {@code expected} under {@code insets}
     */
    public static boolean isEquivalentWindowLocation(final Point expected, final Point actual, final Insets insets) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(actual, "actual");
        if (expected.equals(actual)) {
            return true;
        }
        if (insets == null || (insets.left == 0 && insets.top == 0)) {
            return false;
        }
        final int dx = actual.x - expected.x;
        final int dy = actual.y - expected.y;
        return (dx == -insets.left && dy == -insets.top) || (dx == insets.left && dy == insets.top);
    }

    /**
     * Asserts that {@code window.getLocation()} matches {@code expected}, allowing an exact
     * window-manager decoration-inset reparenting shift ({@link Window#getInsets()}) on decorated
     * X11 windows such as Openbox.
     *
     * @param expected expected window location
     * @param window window whose current location is verified
     * @param message diagnostic failure context
     */
    public static void assertWindowLocationEquals(final Point expected, final Window window, final String message) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(window, "window");
        final Point actual = callOnEdt(window::getLocation);
        final Insets insets = callOnEdt(window::getInsets);
        if (!isEquivalentWindowLocation(expected, actual, insets)) {
            final int dx = actual.x - expected.x;
            final int dy = actual.y - expected.y;
            throw new AssertionError((message != null ? message + ": " : "")
                    + "expected "
                    + expected
                    + " (or inset-adjusted with "
                    + insets
                    + ") but was "
                    + actual
                    + " (dx="
                    + dx
                    + ", dy="
                    + dy
                    + ")");
        }
    }

    private static void awaitLatch(final CountDownLatch latch, final Duration timeout, final String failureMessage) {
        try {
            if (!latch.await(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new AssertionError(failureMessage + " (timed out after " + timeout.toMillis() + " ms)");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting: " + failureMessage, interrupted);
        }
    }

    private static void syncIfDisplayable() {
        if (!GraphicsEnvironment.isHeadless()) {
            Toolkit.getDefaultToolkit().sync();
        }
    }

    private static void assertNotOnEdt(final String methodName) {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException(methodName + " must not be called on the EDT");
        }
    }

    private static String describe(final Component component) {
        final String name = component.getName();
        return component.getClass().getSimpleName() + (name != null ? "[" + name + "]" : "");
    }

    private static RuntimeException unwrapEdtFailure(final InvocationTargetException invocation) {
        final Throwable cause = invocation.getCause();
        if (cause instanceof RuntimeException runtime) {
            return runtime;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        throw new AssertionError("EDT invocation failed", cause != null ? cause : invocation);
    }
}

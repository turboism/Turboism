package dev.turboism.shell.keybindings;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.plugin.Registration;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Event-driven, idempotent keyboard recording session for core shell windows.
 *
 * <p>Coordinates suspending global keybinding interception ({@link
 * KeybindingService#suspendInterception()}) with registering a scoped {@link KeyEventDispatcher} on
 * {@link KeyboardFocusManager}. Every dispatched key event verifies that the target host window is
 * currently showing and active; if not, the session terminates itself immediately and lets the
 * event pass through to the active window.</p>
 */
public final class KeyRecordingSession implements AutoCloseable {

    private final KeyboardFocusManager focusManager;
    private final BooleanSupplier targetActive;
    private final KeyEventDispatcher delegate;
    private final Runnable onClose;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final KeyEventDispatcher guardedDispatcher;
    private Registration suspension;

    private KeyRecordingSession(
            final KeyboardFocusManager focusManager,
            final BooleanSupplier targetActive,
            final KeybindingService keybindings,
            final KeyEventDispatcher delegate,
            final Runnable onClose) {
        this.focusManager = Objects.requireNonNull(focusManager, "focusManager");
        this.targetActive = Objects.requireNonNull(targetActive, "targetActive");
        Objects.requireNonNull(keybindings, "keybindings");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.onClose = onClose;
        this.guardedDispatcher = this::dispatch;
        final Registration acquired = Objects.requireNonNull(keybindings.suspendInterception(), "suspension");
        try {
            this.focusManager.addKeyEventDispatcher(this.guardedDispatcher);
        } catch (RuntimeException failure) {
            acquired.close();
            throw failure;
        }
        this.suspension = acquired;
    }

    /**
     * Starts a keyboard recording session bound to {@code targetWindow}.
     *
     * @param targetWindow host window that must remain showing and active for events to be captured
     * @param keybindings keybinding service whose global interception is suspended during recording
     * @param delegate dispatcher invoked only while the session is open and {@code targetWindow} is active
     * @param onClose optional callback invoked once when the session closes (including auto-termination)
     * @return the started recording session
     */
    public static KeyRecordingSession start(
            final Window targetWindow,
            final KeybindingService keybindings,
            final KeyEventDispatcher delegate,
            final Runnable onClose) {
        Objects.requireNonNull(targetWindow, "targetWindow");
        return new KeyRecordingSession(
                KeyboardFocusManager.getCurrentKeyboardFocusManager(),
                () -> isWindowActive(targetWindow),
                keybindings,
                delegate,
                onClose);
    }

    /**
     * Returns whether {@code window} is non-null, currently showing on screen, and active.
     *
     * @param window candidate target window
     * @return {@code true} if {@code window} is showing and active
     */
    public static boolean isWindowActive(final Window window) {
        return window != null && window.isShowing() && window.isActive();
    }

    /**
     * Starts a keyboard recording session using an explicit focus manager and active-window predicate.
     *
     * @param focusManager keyboard focus manager on which to register the guarded dispatcher
     * @param targetActive predicate checked before forwarding each dispatched key event
     * @param keybindings keybinding service whose global interception is suspended during recording
     * @param delegate dispatcher invoked only while the session is open and {@code targetActive} is true
     * @param onClose optional callback invoked once when the session closes
     * @return the started recording session
     */
    public static KeyRecordingSession start(
            final KeyboardFocusManager focusManager,
            final BooleanSupplier targetActive,
            final KeybindingService keybindings,
            final KeyEventDispatcher delegate,
            final Runnable onClose) {
        return new KeyRecordingSession(focusManager, targetActive, keybindings, delegate, onClose);
    }

    /**
     * Returns whether this recording session has been closed.
     *
     * @return {@code true} after {@link #close()} or automatic termination has run
     */
    public boolean isClosed() {
        return closed.get();
    }

    /**
     * Returns the guarded {@link KeyEventDispatcher} registered with {@link KeyboardFocusManager}.
     *
     * @return the guarded key event dispatcher
     */
    public KeyEventDispatcher dispatcher() {
        return guardedDispatcher;
    }

    private boolean dispatch(final KeyEvent event) {
        if (closed.get()) {
            return false;
        }
        if (!targetActive.getAsBoolean()) {
            close();
            return false;
        }
        return delegate.dispatchKeyEvent(event);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            focusManager.removeKeyEventDispatcher(guardedDispatcher);
        } finally {
            try {
                final Registration activeSuspension = suspension;
                suspension = null;
                if (activeSuspension != null) {
                    activeSuspension.close();
                }
            } finally {
                if (onClose != null) {
                    onClose.run();
                }
            }
        }
    }
}

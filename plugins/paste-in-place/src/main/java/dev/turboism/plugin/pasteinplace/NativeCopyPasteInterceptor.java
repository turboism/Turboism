package dev.turboism.plugin.pasteinplace;

import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Event-driven interceptor for native Cubism Copy/Paste of same-project multi-selections.
 *
 * <p>Records source positions on native Copy, arms a pre-paste snapshot on native Paste, and
 * repositions every copy when {@link HistoryLifecycleEvent.After} announces that native Paste
 * committed. Single-object copies, text-field edits, and cross-project pastes pass through
 * untouched.
 */
final class NativeCopyPasteInterceptor implements Registration {

    private static final String CMD_COPY = "CMD_COPY";
    private static final String CMD_CUT = "CMD_CUT";
    private static final String CMD_PASTE = "CMD_PASTE";
    private static final int DISALLOWED_SHORTCUT_MODIFIERS = InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;
    private static final int POST_PASTE_SETTLE_DELAY_MS = 100;

    private record PendingPaste(InPlacePasteService.CopySnapshot snapshot, PaletteTree beforePaste) {}

    private final InPlacePasteService service;
    private final EventBus eventBus;
    private final PluginLogger logger;
    private final KeyEventDispatcher keyDispatcher = this::onKeyEvent;
    private final AWTEventListener mouseListener = this::onAwtEvent;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicReference<PendingPaste> pendingPaste = new AtomicReference<>();

    private volatile InPlacePasteService.CopySnapshot lastCopySnapshot;
    private volatile Registration historySubscription;

    NativeCopyPasteInterceptor(final InPlacePasteService service, final EventBus eventBus, final PluginLogger logger) {
        this.service = Objects.requireNonNull(service, "service");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Subscribes to history completion events and attaches AWT copy/paste trigger listeners. */
    void attach() {
        historySubscription = eventBus.subscribe(HistoryLifecycleEvent.After.class, this::onHistoryAfter);
        final Runnable install = () -> {
            if (closed.get()) {
                return;
            }
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher);
            Toolkit.getDefaultToolkit().addAWTEventListener(mouseListener, AWTEvent.MOUSE_EVENT_MASK);
            logger.info("Paste in Place event-driven Copy/Paste interceptor attached");
        };
        if (SwingUtilities.isEventDispatchThread()) {
            install.run();
        } else {
            SwingUtilities.invokeLater(install);
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        lastCopySnapshot = null;
        pendingPaste.set(null);
        final Registration subscription = historySubscription;
        historySubscription = null;
        if (subscription != null) {
            subscription.close();
        }
        final Runnable detach = () -> {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher);
            Toolkit.getDefaultToolkit().removeAWTEventListener(mouseListener);
        };
        if (SwingUtilities.isEventDispatchThread()) {
            detach.run();
        } else {
            SwingUtilities.invokeLater(detach);
        }
    }

    private void onHistoryAfter(final HistoryLifecycleEvent.After event) {
        if (closed.get() || service.isInternalOperation() || !event.succeeded()) {
            return;
        }
        if (event.kind() != HistoryLifecycleEvent.Kind.RECORD
                && event.kind() != HistoryLifecycleEvent.Kind.TRANSACTION) {
            return;
        }
        final PendingPaste armed = pendingPaste.getAndSet(null);
        if (armed == null) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (closed.get()) {
                return;
            }
            // Wait for Cubism's outer Paste edit envelope to close before opening the reposition transaction.
            final javax.swing.Timer settleTimer = new javax.swing.Timer(POST_PASTE_SETTLE_DELAY_MS, ignored -> {
                if (!closed.get()) {
                    service.tryFinishNativePaste(armed.snapshot(), armed.beforePaste());
                }
            });
            settleTimer.setRepeats(false);
            settleTimer.start();
        });
    }

    private boolean onKeyEvent(final KeyEvent event) {
        if (closed.get() || service.isInternalOperation() || event.getID() != KeyEvent.KEY_PRESSED) {
            return false;
        }
        if (!isPlainShortcutModifier(event.getModifiersEx()) || isTextInputFocused()) {
            return false;
        }
        switch (event.getKeyCode()) {
            case KeyEvent.VK_C -> onBeforeNativeCopy();
            case KeyEvent.VK_X -> onBeforeNativeCut();
            case KeyEvent.VK_V -> onBeforeNativePaste();
            default -> {}
        }
        return false;
    }

    private void onAwtEvent(final AWTEvent event) {
        if (closed.get() || service.isInternalOperation()) {
            return;
        }
        if (!(event instanceof MouseEvent mouseEvent) || mouseEvent.getID() != MouseEvent.MOUSE_RELEASED) {
            return;
        }
        if (!(mouseEvent.getSource() instanceof AbstractButton button) || !button.isEnabled()) {
            return;
        }
        final String actionCommand = button.getActionCommand();
        if (CMD_COPY.equals(actionCommand)) {
            onBeforeNativeCopy();
        } else if (CMD_CUT.equals(actionCommand)) {
            onBeforeNativeCut();
        } else if (CMD_PASTE.equals(actionCommand)) {
            onBeforeNativePaste();
        }
    }

    private void onBeforeNativeCopy() {
        pendingPaste.set(null);
        lastCopySnapshot = service.captureNativeCopy().orElse(null);
    }

    private void onBeforeNativeCut() {
        pendingPaste.set(null);
        lastCopySnapshot = null;
    }

    private void onBeforeNativePaste() {
        final InPlacePasteService.CopySnapshot snapshot = lastCopySnapshot;
        if (snapshot == null) {
            return;
        }
        final Optional<PaletteTree> beforePaste = service.captureBeforeNativePaste(snapshot);
        if (beforePaste.isEmpty()) {
            pendingPaste.set(null);
            return;
        }
        pendingPaste.set(new PendingPaste(snapshot, beforePaste.get()));
        logger.info("Paste in Place armed native paste: sources="
                + snapshot.selectedIds().size());
    }

    private static boolean isPlainShortcutModifier(final int modifiersEx) {
        final int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        return (modifiersEx & shortcutMask) == shortcutMask && (modifiersEx & DISALLOWED_SHORTCUT_MODIFIERS) == 0;
    }

    private static boolean isTextInputFocused() {
        final Component focusOwner =
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return focusOwner instanceof JTextComponent;
    }
}

package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Runtime-owned publisher and synchronous veto owner for {@link EditorClipboardLifecycleEvent}.
 *
 * <p>Observes verified native clipboard operations ({@code Copy}, {@code Cut}, {@code Paste}) from
 * both programmatic {@link EditorCommand} dispatch and native Cubism UI triggers (shortcuts and
 * toolbar/menu buttons) while filtering out text-field edits. Every one of those entries first
 * consults {@link EditorClipboardLifecycleEvent.BeforeVeto} on the calling thread, so a subscriber
 * that cancels the operation blocks the command, consumes the shortcut key event, and prevents the
 * button action from firing at all. Unsupported Cubism versions or disconnected sessions fail
 * closed: they emit nothing and never veto.</p>
 */
public final class EditorClipboardLifecycleCoordinator implements AutoCloseable {

    private static final String CMD_COPY = "CMD_COPY";
    private static final String CMD_CUT = "CMD_CUT";
    private static final String CMD_PASTE = "CMD_PASTE";
    private static final int DISALLOWED_SHORTCUT_MODIFIERS = InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;

    private final KeyEventDispatcher keyDispatcher = event -> handleKeyEvent(
            event, KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
    private final AWTEventListener mouseListener = this::handleAwtEvent;
    private final AtomicBoolean listenersInstalled = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /**
     * One press-time decision per toolbar/menu button, so a gesture consults the veto exactly once
     * and the matching release cannot re-admit an already blocked action.
     */
    private final Map<AbstractButton, Boolean> pressDecisions = new IdentityHashMap<>();

    private volatile RuntimeEventBroker eventBroker;
    private volatile Set<EditorClipboardLifecycleEvent.Operation> supportedOperations = Set.of();

    /** Creates a disconnected clipboard lifecycle coordinator that fails closed until connected. */
    public EditorClipboardLifecycleCoordinator() {}

    /**
     * Attaches the session broker used for runtime-owned clipboard observations.
     *
     * @param broker the session event broker, never {@code null}
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value) {
                throw new IllegalStateException("Clipboard lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Activates clipboard observation for the exact set of verified commands supported by the
     * connected Cubism Editor. Unsupported commands fail closed.
     *
     * @param availableCommands the verified commands supported by the connected host, never {@code null}
     */
    public void connect(final Set<EditorCommand> availableCommands) {
        Objects.requireNonNull(availableCommands, "availableCommands");
        if (closed.get()) {
            return;
        }
        final EnumSet<EditorClipboardLifecycleEvent.Operation> supported =
                EnumSet.noneOf(EditorClipboardLifecycleEvent.Operation.class);
        if (availableCommands.contains(EditorCommand.COPY)) {
            supported.add(EditorClipboardLifecycleEvent.Operation.COPY);
        }
        if (availableCommands.contains(EditorCommand.CUT)) {
            supported.add(EditorClipboardLifecycleEvent.Operation.CUT);
        }
        if (availableCommands.contains(EditorCommand.PASTE)) {
            supported.add(EditorClipboardLifecycleEvent.Operation.PASTE);
        }
        supportedOperations = supported.isEmpty() ? Set.of() : Set.copyOf(supported);
        if (supported.isEmpty()) {
            detachUiListeners();
        } else {
            installUiListeners();
        }
    }

    /** Deactivates clipboard observation while keeping the coordinator reusable for the next host connection. */
    public void deactivate() {
        supportedOperations = Set.of();
        clearPressDecisions();
        detachUiListeners();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        supportedOperations = Set.of();
        clearPressDecisions();
        detachUiListeners();
    }

    private void clearPressDecisions() {
        synchronized (pressDecisions) {
            pressDecisions.clear();
        }
    }

    /**
     * Wraps a programmatic {@link EditorCommand} execution with the synchronous veto and the ordered
     * {@code Before}, {@code On}, and {@code After} clipboard lifecycle events when the command is a
     * supported clipboard action.
     *
     * @param command the editor command being executed, never {@code null}
     * @param executor supplier performing the native command execution, never {@code null}
     * @return the command result returned by {@code executor}, or a {@link
     *     EditorCommandResult.Status#REJECTED} result when a subscriber vetoed the invocation
     */
    public EditorCommandResult observeCommand(
            final EditorCommand command, final Supplier<EditorCommandResult> executor) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(executor, "executor");
        final EditorClipboardLifecycleEvent.Operation operation = toOperation(command);
        if (operation == null || closed.get() || !supportedOperations.contains(operation)) {
            return executor.get();
        }
        if (veto(operation).isPresent()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.name());
        }
        publishSync(new EditorClipboardLifecycleEvent.Before(operation));
        final EditorCommandResult result;
        try {
            result = executor.get();
        } catch (RuntimeException | Error failure) {
            publish(new EditorClipboardLifecycleEvent.After(operation, false));
            throw failure;
        }
        // On reports that the host clipboard operation actually ran; a null or non-executed
        // result settles as Before -> After(succeeded=false) without an On phase.
        final boolean executed = result != null && result.executed();
        if (executed) {
            publish(new EditorClipboardLifecycleEvent.On(operation));
        }
        publish(new EditorClipboardLifecycleEvent.After(operation, executed));
        return result;
    }

    boolean handleKeyEvent(final KeyEvent event, final Component focusOwner) {
        if (closed.get() || event == null || event.getID() != KeyEvent.KEY_PRESSED) {
            return false;
        }
        if (!isPlainShortcutModifier(event.getModifiersEx()) || focusOwner instanceof JTextComponent) {
            return false;
        }
        final EditorClipboardLifecycleEvent.Operation operation =
                switch (event.getKeyCode()) {
                    case KeyEvent.VK_C -> EditorClipboardLifecycleEvent.Operation.COPY;
                    case KeyEvent.VK_X -> EditorClipboardLifecycleEvent.Operation.CUT;
                    case KeyEvent.VK_V -> EditorClipboardLifecycleEvent.Operation.PASTE;
                    default -> null;
                };
        if (operation == null || !supportedOperations.contains(operation)) {
            return false;
        }
        if (veto(operation).isPresent()) {
            // Consuming the key event stops the host binding from ever reaching the native command.
            event.consume();
            return true;
        }
        observeNativeUiTrigger(operation);
        return false;
    }

    void handleAwtEvent(final AWTEvent event) {
        if (closed.get() || !(event instanceof MouseEvent mouseEvent)) {
            return;
        }
        if (mouseEvent.getID() != MouseEvent.MOUSE_PRESSED && mouseEvent.getID() != MouseEvent.MOUSE_RELEASED) {
            return;
        }
        if (!(mouseEvent.getSource() instanceof AbstractButton button) || !button.isEnabled()) {
            return;
        }
        final EditorClipboardLifecycleEvent.Operation operation = buttonOperation(button);
        if (operation == null || !supportedOperations.contains(operation)) {
            return;
        }
        if (mouseEvent.getID() == MouseEvent.MOUSE_PRESSED) {
            // Arming happens on press, so a vetoed press never lets the release fire the action.
            final boolean vetoed = veto(operation).isPresent();
            synchronized (pressDecisions) {
                pressDecisions.put(button, vetoed);
            }
            if (vetoed) {
                mouseEvent.consume();
            }
            return;
        }
        final Boolean decided;
        synchronized (pressDecisions) {
            decided = pressDecisions.remove(button);
        }
        if (decided == null) {
            if (veto(operation).isPresent()) {
                mouseEvent.consume();
                return;
            }
            observeNativeUiTrigger(operation);
            return;
        }
        if (decided) {
            mouseEvent.consume();
            return;
        }
        observeNativeUiTrigger(operation);
    }

    private static EditorClipboardLifecycleEvent.Operation buttonOperation(final AbstractButton button) {
        final String actionCommand = button.getActionCommand();
        if (CMD_COPY.equals(actionCommand)) {
            return EditorClipboardLifecycleEvent.Operation.COPY;
        }
        if (CMD_CUT.equals(actionCommand)) {
            return EditorClipboardLifecycleEvent.Operation.CUT;
        }
        if (CMD_PASTE.equals(actionCommand)) {
            return EditorClipboardLifecycleEvent.Operation.PASTE;
        }
        return null;
    }

    /**
     * Publishes one synchronous {@link EditorClipboardLifecycleEvent.BeforeVeto} consult.
     *
     * <p>The consult runs on the calling thread, before the command, shortcut or button action
     * executes. A missing broker, a host without the operation, or a failing subscriber allows the
     * host operation: a veto that cannot be delivered never blocks the editor.</p>
     *
     * @param operation the clipboard operation that is about to run
     * @return the retained cancellation reason, or empty when the operation may proceed
     */
    private Optional<String> veto(final EditorClipboardLifecycleEvent.Operation operation) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(EditorClipboardLifecycleEvent.BeforeVeto.class, () -> {
                final EditorClipboardLifecycleEvent.BeforeVeto.Callback callback =
                        EditorClipboardLifecycleEvent.BeforeVeto.openCallback(operation);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public EditorClipboardLifecycleEvent.BeforeVeto event() {
                        return callback.event();
                    }

                    @Override
                    public void close() {
                        callback.close();
                    }
                };
            });
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    private void observeNativeUiTrigger(final EditorClipboardLifecycleEvent.Operation operation) {
        if (closed.get() || !supportedOperations.contains(operation)) {
            return;
        }
        publishSync(new EditorClipboardLifecycleEvent.Before(operation));
        // Native Swing actions run synchronously inside the current EDT event dispatch; posting the
        // On/After pair via invokeLater ensures subscribers observe the settled state once Cubism's
        // outer edit envelope unwinds, without any fixed-delay timer.
        SwingUtilities.invokeLater(() -> {
            if (closed.get() || !supportedOperations.contains(operation)) {
                return;
            }
            publish(new EditorClipboardLifecycleEvent.On(operation));
            publish(new EditorClipboardLifecycleEvent.After(operation, true));
        });
    }

    private void installUiListeners() {
        runOnEdt(() -> {
            if (closed.get() || supportedOperations.isEmpty()) {
                return;
            }
            if (listenersInstalled.compareAndSet(false, true)) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher);
                Toolkit.getDefaultToolkit().addAWTEventListener(mouseListener, AWTEvent.MOUSE_EVENT_MASK);
            }
        });
    }

    private void detachUiListeners() {
        runOnEdt(() -> {
            if (listenersInstalled.compareAndSet(true, false)) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher);
                Toolkit.getDefaultToolkit().removeAWTEventListener(mouseListener);
            }
        });
    }

    private static void runOnEdt(final Runnable work) {
        if (SwingUtilities.isEventDispatchThread()) {
            work.run();
        } else {
            SwingUtilities.invokeLater(work);
        }
    }

    private void publish(final EditorClipboardLifecycleEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishSync(final EditorClipboardLifecycleEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeSync(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static EditorClipboardLifecycleEvent.Operation toOperation(final EditorCommand command) {
        return switch (command) {
            case COPY -> EditorClipboardLifecycleEvent.Operation.COPY;
            case CUT -> EditorClipboardLifecycleEvent.Operation.CUT;
            case PASTE -> EditorClipboardLifecycleEvent.Operation.PASTE;
            default -> null;
        };
    }

    private static boolean isPlainShortcutModifier(final int modifiersEx) {
        final int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        return (modifiersEx & shortcutMask) == shortcutMask && (modifiersEx & DISALLOWED_SHORTCUT_MODIFIERS) == 0;
    }
}

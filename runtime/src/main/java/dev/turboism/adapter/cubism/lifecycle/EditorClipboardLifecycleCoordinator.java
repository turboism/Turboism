package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.EmptyStackException;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Runtime-owned publisher and synchronous veto coordinator for {@link EditorClipboardLifecycleEvent}.
 *
 * <p>Intercepts and observes verified native clipboard operations ({@code Copy}, {@code Cut},
 * {@code Paste}) from programmatic {@link EditorCommand} dispatch, keyboard shortcuts, and
 * toolbar/menu buttons while filtering out text-field edits. Unsupported Cubism versions or
 * disconnected sessions fail closed and emit nothing.</p>
 */
public final class EditorClipboardLifecycleCoordinator implements AutoCloseable {

    private static final String CMD_COPY = "CMD_COPY";
    private static final String CMD_CUT = "CMD_CUT";
    private static final String CMD_PASTE = "CMD_PASTE";
    private static final int DISALLOWED_SHORTCUT_MODIFIERS = InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;

    private final KeyEventDispatcher keyDispatcher = event -> handleKeyEvent(
            event, KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
    private final AtomicBoolean listenersInstalled = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile ClipboardVetoEventQueue installedEventQueue;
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
        detachUiListeners();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        supportedOperations = Set.of();
        detachUiListeners();
    }

    /**
     * Wraps a programmatic {@link EditorCommand} execution with ordered {@code Before}, {@code On},
     * and {@code After} clipboard lifecycle events when the command is a supported clipboard action.
     *
     * @param command the editor command being executed, never {@code null}
     * @param executor supplier performing the native command execution, never {@code null}
     * @return the command result returned by {@code executor}
     */
    public EditorCommandResult observeCommand(
            final EditorCommand command, final Supplier<EditorCommandResult> executor) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(executor, "executor");
        final EditorClipboardLifecycleEvent.Operation operation = toOperation(command);
        if (operation == null || closed.get() || !supportedOperations.contains(operation)) {
            return executor.get();
        }
        if (beforeVeto(operation).isPresent()) {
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
        if (operation != null && tryObserveNativeUiTrigger(operation)) {
            event.consume();
            return true;
        }
        return false;
    }

    boolean handleAwtEvent(final AWTEvent event) {
        if (closed.get() || event == null) {
            return false;
        }
        if (event instanceof MouseEvent mouseEvent && mouseEvent.getID() == MouseEvent.MOUSE_RELEASED) {
            if (!(mouseEvent.getSource() instanceof AbstractButton button) || !button.isEnabled()) {
                return false;
            }
            final EditorClipboardLifecycleEvent.Operation operation =
                    operationForActionCommand(button.getActionCommand());
            if (operation == null) {
                return false;
            }
            if (tryObserveNativeUiTrigger(operation)) {
                mouseEvent.consume();
                button.getModel().setArmed(false);
                button.getModel().setPressed(false);
                return true;
            }
            return false;
        }
        if (event instanceof ActionEvent actionEvent) {
            final String command = actionEvent.getSource() instanceof AbstractButton button
                    ? (button.isEnabled() ? button.getActionCommand() : null)
                    : actionEvent.getActionCommand();
            final EditorClipboardLifecycleEvent.Operation operation = operationForActionCommand(command);
            if (operation != null && tryObserveNativeUiTrigger(operation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Evaluates {@link EditorClipboardLifecycleEvent.BeforeVeto} synchronously and, when allowed,
     * publishes {@code Before} synchronously and schedules {@code On}/{@code After}.
     *
     * @return {@code true} if the operation was vetoed and the UI trigger must be suppressed
     */
    private boolean tryObserveNativeUiTrigger(final EditorClipboardLifecycleEvent.Operation operation) {
        if (closed.get() || !supportedOperations.contains(operation)) {
            return false;
        }
        if (beforeVeto(operation).isPresent()) {
            return true;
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
        return false;
    }

    private Optional<String> beforeVeto(final EditorClipboardLifecycleEvent.Operation operation) {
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

    private void installUiListeners() {
        runOnEdt(() -> {
            if (closed.get() || supportedOperations.isEmpty()) {
                return;
            }
            if (listenersInstalled.compareAndSet(false, true)) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher);
                final ClipboardVetoEventQueue queue = new ClipboardVetoEventQueue();
                installedEventQueue = queue;
                Toolkit.getDefaultToolkit().getSystemEventQueue().push(queue);
            }
        });
    }

    private void detachUiListeners() {
        runOnEdt(() -> {
            if (listenersInstalled.compareAndSet(true, false)) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher);
                final ClipboardVetoEventQueue queue = installedEventQueue;
                installedEventQueue = null;
                if (queue != null) {
                    queue.deactivateAndPopIfTop();
                }
            }
        });
    }

    private final class ClipboardVetoEventQueue extends EventQueue {
        private volatile boolean active = true;

        @Override
        protected void dispatchEvent(final AWTEvent event) {
            if (active && handleAwtEvent(event)) {
                return;
            }
            super.dispatchEvent(event);
        }

        void deactivateAndPopIfTop() {
            active = false;
            try {
                if (Toolkit.getDefaultToolkit().getSystemEventQueue() == this) {
                    pop();
                }
            } catch (EmptyStackException ignored) {
                // Already popped or replaced by another EventQueue.
            }
        }
    }

    private static EditorClipboardLifecycleEvent.Operation operationForActionCommand(final String actionCommand) {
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

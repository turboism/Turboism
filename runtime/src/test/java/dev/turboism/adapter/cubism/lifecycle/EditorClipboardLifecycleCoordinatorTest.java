package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class EditorClipboardLifecycleCoordinatorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);

    private static RuntimeEventBroker createBroker(final List<EditorClipboardLifecycleEvent> events) {
        final var scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8, new CopyOnWriteArrayList<>());
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner("dev.test.clipboard"), PermissionChecker.allowAll());
        bus.subscribe(EditorClipboardLifecycleEvent.Before.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.On.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.After.class, events::add);
        return broker;
    }

    private static EditorCommandResult executed(final EditorCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.name());
    }

    @Test
    void disconnectedOrUnsupportedCommandsFailClosedWithoutEmittingEvents() throws Exception {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);

            // Disconnected: programmatic and UI triggers emit nothing.
            coordinator.observeCommand(EditorCommand.COPY, () -> executed(EditorCommand.COPY));
            coordinator.handleKeyEvent(shortcutKey(KeyEvent.VK_C), new JPanel());
            coordinator.handleAwtEvent(buttonRelease("CMD_PASTE"));
            flushEdt();
            assertTrue(events.isEmpty(), "disconnected coordinator must fail closed");

            // Connected without COPY/CUT/PASTE: still emits nothing.
            coordinator.connect(Set.of(EditorCommand.UNDO));
            coordinator.observeCommand(EditorCommand.PASTE, () -> executed(EditorCommand.PASTE));
            coordinator.handleKeyEvent(shortcutKey(KeyEvent.VK_V), new JPanel());
            flushEdt();
            assertTrue(events.isEmpty(), "unsupported clipboard commands must fail closed");
        }
    }

    @Test
    void programmaticCommandEmitsOrderedBeforeOnAfterLifecycle() {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            coordinator.observeCommand(EditorCommand.PASTE, () -> executed(EditorCommand.PASTE));

            awaitCount(events, 3);
            assertEquals(
                    List.of(
                            new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE),
                            new EditorClipboardLifecycleEvent.On(EditorClipboardLifecycleEvent.Operation.PASTE),
                            new EditorClipboardLifecycleEvent.After(
                                    EditorClipboardLifecycleEvent.Operation.PASTE, true)),
                    List.copyOf(events));
        }
    }

    @Test
    void textFieldFocusSuppressesKeyboardClipboardEventsWhileNormalFocusAndButtonsEmit() throws Exception {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            // Text field focus must be filtered out.
            coordinator.handleKeyEvent(shortcutKey(KeyEvent.VK_C), new JTextField());
            coordinator.handleKeyEvent(shortcutKey(KeyEvent.VK_V), new JTextField());
            flushEdt();
            assertTrue(events.isEmpty(), "text-field focus must not emit clipboard lifecycle events");

            // Non-text focus emits Before -> On -> After for COPY.
            coordinator.handleKeyEvent(shortcutKey(KeyEvent.VK_C), new JPanel());
            flushEdt();
            awaitCount(events, 3);
            assertEquals(
                    List.of(
                            new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY),
                            new EditorClipboardLifecycleEvent.On(EditorClipboardLifecycleEvent.Operation.COPY),
                            new EditorClipboardLifecycleEvent.After(
                                    EditorClipboardLifecycleEvent.Operation.COPY, true)),
                    List.copyOf(events));

            events.clear();
            // Toolbar/menu button release emits Before -> On -> After for PASTE.
            coordinator.handleAwtEvent(buttonRelease("CMD_PASTE"));
            flushEdt();
            awaitCount(events, 3);
            assertEquals(
                    List.of(
                            new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE),
                            new EditorClipboardLifecycleEvent.On(EditorClipboardLifecycleEvent.Operation.PASTE),
                            new EditorClipboardLifecycleEvent.After(
                                    EditorClipboardLifecycleEvent.Operation.PASTE, true)),
                    List.copyOf(events));
        }
    }

    @Test
    void nonExecutedCommandSkipsOnAndPublishesAPairedFailureAfter() {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            final EditorCommandResult failed =
                    new EditorCommandResult(EditorCommandResult.Status.FAILED, EditorCommand.PASTE.name());
            assertEquals(failed, coordinator.observeCommand(EditorCommand.PASTE, () -> failed));

            awaitCount(events, 2);
            assertEquals(
                    List.of(
                            new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE),
                            new EditorClipboardLifecycleEvent.After(
                                    EditorClipboardLifecycleEvent.Operation.PASTE, false)),
                    List.copyOf(events));
        }
    }

    @Test
    void missingCommandResultSkipsOnAndPublishesAPairedFailureAfter() {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            assertNull(coordinator.observeCommand(EditorCommand.COPY, () -> null));

            awaitCount(events, 2);
            assertEquals(
                    List.of(
                            new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY),
                            new EditorClipboardLifecycleEvent.After(
                                    EditorClipboardLifecycleEvent.Operation.COPY, false)),
                    List.copyOf(events));
        }
    }

    @Test
    void throwingCommandSettlesWithAPairedFailureAfterAndRethrows() {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            final IllegalStateException failure = new IllegalStateException("clipboard dispatch failed");
            final IllegalStateException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalStateException.class,
                    () -> coordinator.observeCommand(EditorCommand.CUT, () -> {
                        throw failure;
                    }));
            assertEquals(failure, thrown);

            awaitCount(events, 2);
            assertEquals(
                    List.of(
                            new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.CUT),
                            new EditorClipboardLifecycleEvent.After(
                                    EditorClipboardLifecycleEvent.Operation.CUT, false)),
                    List.copyOf(events));
        }
    }

    @Test
    void vetoedCommandIsRejectedAndPublishesNoLifecyclePhase() throws Exception {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final List<EditorClipboardLifecycleEvent.BeforeVeto> vetoes = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);
        final var owner = broker.admit("dev.test.clipboard.veto");
        broker.subscribe(owner.key(), EditorClipboardLifecycleEvent.BeforeVeto.class, event -> {
            vetoes.add(event);
            event.cancel("clipboard locked");
        });
        owner.activate();
        final boolean[] executed = {false};

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            final EditorCommandResult result = coordinator.observeCommand(EditorCommand.COPY, () -> {
                executed[0] = true;
                return executed(EditorCommand.COPY);
            });
            flushEdt();

            assertFalse(executed[0], "a vetoed command must never reach the native executor");
            assertEquals(EditorCommandResult.Status.REJECTED, result.status());
            assertEquals(1, vetoes.size());
            assertEquals(
                    EditorClipboardLifecycleEvent.Operation.COPY, vetoes.get(0).operation());
            assertTrue(events.isEmpty(), "a vetoed command publishes no Before, On or After");
        }
    }

    @Test
    void vetoedShortcutIsConsumedWhileTextFieldFocusStaysFiltered() throws Exception {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final List<EditorClipboardLifecycleEvent.Operation> vetoes = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);
        final var owner = broker.admit("dev.test.clipboard.shortcut.veto");
        broker.subscribe(owner.key(), EditorClipboardLifecycleEvent.BeforeVeto.class, event -> {
            vetoes.add(event.operation());
            event.cancel("clipboard locked");
        });
        owner.activate();

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            // Text-field focus never consults the veto and never emits an event.
            final KeyEvent textFieldKey = shortcutKey(KeyEvent.VK_V);
            assertFalse(coordinator.handleKeyEvent(textFieldKey, new JTextField()));
            assertFalse(textFieldKey.isConsumed());
            assertTrue(vetoes.isEmpty());
            assertTrue(events.isEmpty());

            final KeyEvent paste = shortcutKey(KeyEvent.VK_V);
            assertTrue(coordinator.handleKeyEvent(paste, new JPanel()), "a vetoed shortcut is consumed");
            assertTrue(paste.isConsumed());
            final KeyEvent cut = shortcutKey(KeyEvent.VK_X);
            assertTrue(coordinator.handleKeyEvent(cut, new JPanel()));
            final KeyEvent copy = shortcutKey(KeyEvent.VK_C);
            assertTrue(coordinator.handleKeyEvent(copy, new JPanel()));
            flushEdt();

            assertEquals(
                    List.of(
                            EditorClipboardLifecycleEvent.Operation.PASTE,
                            EditorClipboardLifecycleEvent.Operation.CUT,
                            EditorClipboardLifecycleEvent.Operation.COPY),
                    List.copyOf(vetoes));
            assertTrue(events.isEmpty(), "a vetoed shortcut publishes no Before, On or After");
        }
    }

    @Test
    void vetoedButtonPressBlocksTheActionAndPublishesNoLifecyclePhase() throws Exception {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final List<EditorClipboardLifecycleEvent.Operation> vetoes = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = createBroker(events);
        final var owner = broker.admit("dev.test.clipboard.button.veto");
        broker.subscribe(owner.key(), EditorClipboardLifecycleEvent.BeforeVeto.class, event -> {
            vetoes.add(event.operation());
            event.cancel("clipboard locked");
        });
        owner.activate();

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            final JButton button = new JButton();
            button.setActionCommand("CMD_PASTE");
            final MouseEvent press = buttonEvent(button, MouseEvent.MOUSE_PRESSED);
            final MouseEvent release = buttonEvent(button, MouseEvent.MOUSE_RELEASED);

            coordinator.handleAwtEvent(press);
            coordinator.handleAwtEvent(release);
            flushEdt();

            assertTrue(press.isConsumed(), "a vetoed press must never arm the button action");
            assertTrue(release.isConsumed(), "the matching release must not fire the action");
            assertEquals(List.of(EditorClipboardLifecycleEvent.Operation.PASTE), List.copyOf(vetoes));
            assertTrue(events.isEmpty(), "a vetoed button publishes no Before, On or After");
        }
    }

    private static MouseEvent buttonEvent(final JButton button, final int id) {
        return new MouseEvent(button, id, System.currentTimeMillis(), 0, 1, 1, 1, false);
    }

    private static KeyEvent shortcutKey(final int keyCode) {
        final int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        return new KeyEvent(new JPanel(), KeyEvent.KEY_PRESSED, System.currentTimeMillis(), shortcutMask, keyCode, ' ');
    }

    private static MouseEvent buttonRelease(final String command) {
        final JButton button = new JButton();
        button.setActionCommand(command);
        return new MouseEvent(button, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 1, 1, 1, false);
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static void awaitCount(final List<?> list, final int expected) {
        final long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < deadline && list.size() < expected) {
            try {
                Thread.sleep(10);
            } catch (final InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }
}

package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void beforeVetoBlocksProgrammaticCommandShortcutAndButtonWithoutEmittingLifecycleEvents() throws Exception {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final var scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8, new CopyOnWriteArrayList<>());
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner("dev.test.clipboard.veto"), PermissionChecker.allowAll());
        bus.subscribe(EditorClipboardLifecycleEvent.Before.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.On.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.After.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.BeforeVeto.class, event -> event.cancel("clipboard-locked"));

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            // 1. Programmatic command veto: executor must not run, returns REJECTED, no Before/On/After.
            final var executedFlag = new java.util.concurrent.atomic.AtomicBoolean();
            final EditorCommandResult result = coordinator.observeCommand(EditorCommand.PASTE, () -> {
                executedFlag.set(true);
                return executed(EditorCommand.PASTE);
            });
            assertEquals(EditorCommandResult.Status.REJECTED, result.status());
            assertTrue(!executedFlag.get(), "vetoed clipboard command must not execute");

            // 2. Shortcut veto: KeyEvent is consumed and handleKeyEvent returns true.
            final KeyEvent copyKey = shortcutKey(KeyEvent.VK_C);
            assertTrue(coordinator.handleKeyEvent(copyKey, new JPanel()));
            assertTrue(copyKey.isConsumed(), "vetoed clipboard shortcut must consume the KeyEvent");

            // JTextComponent exclusion still applies: never vetoed or consumed.
            final KeyEvent textCopyKey = shortcutKey(KeyEvent.VK_C);
            assertTrue(!coordinator.handleKeyEvent(textCopyKey, new JTextField()));
            assertTrue(!textCopyKey.isConsumed(), "JTextComponent shortcut must remain excluded");

            // 3. Button pre-interception via AWTEvent: returns true (vetoed) and disarms button model.
            final JButton button = new JButton();
            button.setActionCommand("CMD_PASTE");
            button.getModel().setArmed(true);
            button.getModel().setPressed(true);
            final MouseEvent release =
                    new MouseEvent(button, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 1, 1, 1, false);
            assertTrue(coordinator.handleAwtEvent(release));
            assertTrue(release.isConsumed(), "vetoed button release must consume MouseEvent");
            assertTrue(!button.getModel().isArmed(), "vetoed button must be disarmed");

            flushEdt();
            assertTrue(events.isEmpty(), "vetoed operations must emit no Before/On/After events");
        }
    }

    @Test
    void throwingBeforeVetoSubscriberFailsOpen() {
        final List<EditorClipboardLifecycleEvent> events = new CopyOnWriteArrayList<>();
        final var scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8, new CopyOnWriteArrayList<>());
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus bus = new PluginEventBus(
                broker, broker.pluginOwner("dev.test.clipboard.failopen"), PermissionChecker.allowAll());
        bus.subscribe(EditorClipboardLifecycleEvent.Before.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.On.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.After.class, events::add);
        bus.subscribe(EditorClipboardLifecycleEvent.BeforeVeto.class, event -> {
            throw new IllegalStateException("subscriber boom");
        });

        try (var coordinator = new EditorClipboardLifecycleCoordinator()) {
            coordinator.attachEventBroker(broker);
            coordinator.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            final EditorCommandResult result =
                    coordinator.observeCommand(EditorCommand.COPY, () -> executed(EditorCommand.COPY));
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            awaitCount(events, 3);
            assertEquals(3, events.size());
        }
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

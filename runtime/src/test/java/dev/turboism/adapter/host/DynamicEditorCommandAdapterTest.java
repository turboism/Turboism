package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.command.EditorCommandAdapter;
import dev.turboism.adapter.cubism.command.EditorFileCommandResolver;
import dev.turboism.adapter.cubism.command.ResolvedEditorFileCommand;
import dev.turboism.adapter.cubism.command.RuntimeEditorCommandService;
import dev.turboism.adapter.cubism.lifecycle.EditorClipboardLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.test.Stubs;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DynamicEditorCommandAdapterTest {
    @Test
    void availabilityFollowsConnectAndDeactivate() {
        final DynamicEditorCommandAdapter dynamic = new DynamicEditorCommandAdapter();
        assertFalse(dynamic.isAvailable(), "the adapter reports unavailable before any session connects");

        dynamic.connect(adapter(EditorCommand.NEXT_FRAME));
        assertTrue(dynamic.isAvailable());

        dynamic.deactivate();
        assertFalse(dynamic.isAvailable(), "deactivate must restore the unavailable answer");
    }

    @Test
    void retainedViewFollowsReplacementAndFailsClosedAfterDeactivation() {
        DynamicEditorCommandAdapter dynamic = new DynamicEditorCommandAdapter();
        EditorCommandAdapter retained = dynamic;

        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                retained.execute(EditorCommand.NEXT_FRAME).status());
        dynamic.connect(adapter(EditorCommand.NEXT_FRAME));
        assertEquals(Set.of(EditorCommand.NEXT_FRAME), retained.available());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                retained.execute(EditorCommand.NEXT_FRAME).status());

        dynamic.connect(adapter(EditorCommand.PREV_FRAME));
        assertEquals(Set.of(EditorCommand.PREV_FRAME), retained.available());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                retained.execute(EditorCommand.NEXT_FRAME).status());

        dynamic.deactivate();
        assertEquals(Set.of(), retained.available());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                retained.execute(EditorCommand.PREV_FRAME).status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                retained.execute(new EditorResizeModelRequest(100)).status());
    }

    @Test
    void conditionalVetoGuardedFollowsConnectedDelegate() {
        final DynamicEditorCommandAdapter dynamic = new DynamicEditorCommandAdapter();
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(dynamic));

        dynamic.connect(adapter(EditorCommand.NEXT_FRAME));
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(dynamic));

        dynamic.connect(new VetoGuardedStubAdapter());
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(dynamic));

        dynamic.deactivate();
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(dynamic));
    }

    @Test
    void clipboardCommandsThroughDynamicAdapterRespectBeforeVetoAndEmitExactOrderedLifecycle() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
        final AtomicBoolean shouldVeto = new AtomicBoolean(true);

        final RuntimeEventBroker.Owner vetoOwner = broker.admit("test.clipboard.veto");
        broker.subscribe(vetoOwner.key(), EditorClipboardLifecycleEvent.BeforeVeto.class, event -> {
            trace.add("CLIPBOARD_BEFORE_VETO");
            if (shouldVeto.get()) {
                event.cancel("clipboard-locked");
            }
        });
        vetoOwner.activate();

        final RuntimeEventBroker.Owner observer = broker.admit("test.clipboard.observe");
        broker.subscribe(
                observer.key(), EditorClipboardLifecycleEvent.Before.class, e -> trace.add("CLIPBOARD_BEFORE"));
        broker.subscribe(observer.key(), EditorClipboardLifecycleEvent.On.class, e -> trace.add("CLIPBOARD_ON"));
        broker.subscribe(observer.key(), EditorClipboardLifecycleEvent.After.class, e -> trace.add("CLIPBOARD_AFTER"));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> {
            semanticEvents.add(e);
            trace.add("SEM_BEFORE");
        });
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> {
            semanticEvents.add(e);
            trace.add("SEM_ON");
        });
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.After.class, e -> {
            semanticEvents.add(e);
            trace.add("SEM_AFTER");
        });
        observer.activate();

        try (EditorClipboardLifecycleCoordinator clipboard = new EditorClipboardLifecycleCoordinator()) {
            clipboard.attachEventBroker(broker);
            clipboard.connect(Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE));

            final AtomicInteger delegateCalls = new AtomicInteger();
            final DynamicEditorCommandAdapter dynamic = new DynamicEditorCommandAdapter(clipboard);
            assertFalse(
                    DeferredSemanticLifecycleScope.isVetoGuarded(dynamic),
                    "Detached DynamicEditorCommandAdapter must remain non-veto-guarded");
            dynamic.connect(new EditorCommandAdapter() {
                @Override
                public Set<EditorCommand> available() {
                    return Set.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE);
                }

                @Override
                public EditorCommandResult execute(final EditorCommand command) {
                    delegateCalls.incrementAndGet();
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
                }

                @Override
                public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                    return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
                }

                @Override
                public EditorCommandResult execute(final EditorParameterizedRequest command) {
                    return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
                }
            });
            assertTrue(
                    DeferredSemanticLifecycleScope.isVetoGuarded(dynamic),
                    "Connected DynamicEditorCommandAdapter with clipboard coordinator must be veto-guarded");

            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    dynamic,
                    new CubismPermissionGate(
                            "test.plugin",
                            List.of(Stubs.permission(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "plugin", "test")),
                            ignored -> {},
                            Clock.systemUTC()),
                    EditorFileCommandResolver.unavailable(),
                    () -> true,
                    semanticCoordinator);

            for (final EditorCommand command : List.of(EditorCommand.COPY, EditorCommand.CUT, EditorCommand.PASTE)) {
                trace.clear();
                semanticEvents.clear();
                delegateCalls.set(0);
                shouldVeto.set(true);

                final EditorCommandResult vetoed = service.execute(command);
                assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status(), command.id());
                assertEquals(command.id(), vetoed.commandId(), "Vetoed clipboard command must return canonical id");
                assertEquals(0, delegateCalls.get(), command.id());
                assertTrue(semanticEvents.isEmpty(), "Vetoed clipboard command must emit zero semantic events");
                assertEquals(List.of("CLIPBOARD_BEFORE_VETO"), List.copyOf(trace), command.id());

                trace.clear();
                semanticEvents.clear();
                shouldVeto.set(false);

                final EditorCommandResult admitted = service.execute(command);
                assertEquals(EditorCommandResult.Status.EXECUTED, admitted.status(), command.id());
                assertEquals(command.id(), admitted.commandId(), command.id());
                assertEquals(1, delegateCalls.get(), command.id());
                assertEquals(
                        List.of(
                                "CLIPBOARD_BEFORE_VETO",
                                "SEM_BEFORE",
                                "CLIPBOARD_BEFORE",
                                "CLIPBOARD_ON",
                                "CLIPBOARD_AFTER",
                                "SEM_ON",
                                "SEM_AFTER"),
                        List.copyOf(trace),
                        command.id());
            }
        }
    }

    private static final class VetoGuardedStubAdapter
            implements EditorCommandAdapter, DeferredSemanticLifecycleScope.VetoGuarded {
        @Override
        public Set<EditorCommand> available() {
            return Set.of();
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
        }

        @Override
        public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest command) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
    }

    private static EditorCommandAdapter adapter(final EditorCommand available) {
        return new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of(available);
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                return new EditorCommandResult(
                        command == available
                                ? EditorCommandResult.Status.EXECUTED
                                : EditorCommandResult.Status.UNAVAILABLE,
                        command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }
        };
    }
}

package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorClipboardLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies Requirement 3: observational {@code Before} lifecycle events execute synchronously on
 * the calling thread before the target operation runs.
 */
class SyncBeforeEventDispatchContractTest {

    @Test
    void actionInvocationBeforeRunsSynchronouslyBeforeHandler() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeActionRegistry registry = new RuntimeActionRegistry(
                    scheduler, ignored -> {}, "sync.action", PermissionChecker.allowAll(), broker);
            final RuntimeEventBroker.Owner owner = broker.admit("sync.action");
            final List<String> order = new CopyOnWriteArrayList<>();
            final AtomicReference<Thread> beforeThread = new AtomicReference<>();
            final AtomicReference<Thread> handlerThread = new AtomicReference<>();
            final CountDownLatch handlerDone = new CountDownLatch(1);
            broker.subscribe(owner.key(), ActionInvocationEvent.Before.class, ignored -> {
                beforeThread.set(Thread.currentThread());
                order.add("before");
            });
            owner.activate();

            final Registration reg =
                    registry.register("test.sync", ActionRegistry.Action.of("test.sync", "Test Sync", context -> {
                        handlerThread.set(Thread.currentThread());
                        order.add("handler");
                        handlerDone.countDown();
                    }));
            registry.execute("test.sync", new ActionRegistry.ActionContext() {});
            assertTrue(handlerDone.await(1, TimeUnit.SECONDS));
            reg.close();

            assertEquals(List.of("before", "handler"), order);
            assertSame(handlerThread.get(), beforeThread.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void semanticOperationAndModelUpdateBeforeRunSynchronouslyOnCallerThread() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("sync.semantic");
            final List<String> order = new ArrayList<>();
            final AtomicReference<Thread> opThread = new AtomicReference<>();
            final AtomicReference<Thread> updateThread = new AtomicReference<>();
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.Before.class, ignored -> {
                opThread.set(Thread.currentThread());
                order.add("op-before");
            });
            broker.subscribe(owner.key(), ModelUpdateEvent.Before.class, ignored -> {
                updateThread.set(Thread.currentThread());
                order.add("update-before");
            });
            owner.activate();

            coordinator.runConfirmed(
                    CubismOperation.UPDATE_MODEL,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.empty(),
                    () -> order.add("op-body"));

            assertEquals(List.of("op-before", "update-before", "op-body"), order);
            assertSame(Thread.currentThread(), opThread.get());
            assertSame(Thread.currentThread(), updateThread.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void projectFileDocumentAndClipboardBeforeRunSynchronouslyOnCallerThread() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ProjectFileLifecycleCoordinator fileCoordinator = new ProjectFileLifecycleCoordinator();
                EditorClipboardLifecycleCoordinator clipboardCoordinator = new EditorClipboardLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            fileCoordinator.attachEventBroker(broker);
            clipboardCoordinator.attachEventBroker(broker);
            clipboardCoordinator.connect(Set.of(EditorCommand.COPY));

            final RuntimeEventBroker.Owner owner = broker.admit("sync.file-clipboard");
            final List<String> order = new ArrayList<>();
            final AtomicReference<Thread> fileThread = new AtomicReference<>();
            final AtomicReference<Thread> documentThread = new AtomicReference<>();
            final AtomicReference<Thread> clipThread = new AtomicReference<>();
            broker.subscribe(owner.key(), ProjectFileLifecycleEvent.Before.class, ignored -> {
                fileThread.set(Thread.currentThread());
                order.add("file-before");
            });
            broker.subscribe(owner.key(), ProjectDocumentLifecycleEvent.Before.class, ignored -> {
                documentThread.set(Thread.currentThread());
                order.add("doc-before");
            });
            broker.subscribe(owner.key(), EditorClipboardLifecycleEvent.Before.class, ignored -> {
                clipThread.set(Thread.currentThread());
                order.add("clip-before");
            });
            owner.activate();

            final ProjectFileOperation request = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.SAVE,
                    Optional.of("doc-1"),
                    "demo.cmo3",
                    Optional.of("demo.cmo3"));
            final var fileInv = fileCoordinator.begin(request);
            order.add("file-body");
            fileCoordinator.complete(fileInv, null, false, null);

            clipboardCoordinator.observeCommand(EditorCommand.COPY, () -> {
                order.add("clip-body");
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, EditorCommand.COPY.id());
            });

            assertEquals(List.of("doc-before", "file-before", "file-body", "clip-before", "clip-body"), order);
            assertSame(Thread.currentThread(), fileThread.get());
            assertSame(Thread.currentThread(), documentThread.get());
            assertSame(Thread.currentThread(), clipThread.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void editorStartupBeforeRunsSynchronouslyOnCallerThread() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (EditorLifecycleCoordinator editorCoordinator = new EditorLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            editorCoordinator.attachEventBroker(broker);

            final RuntimeEventBroker.Owner owner = broker.admit("sync.startup");
            final List<String> order = new ArrayList<>();
            final AtomicReference<Thread> startupThread = new AtomicReference<>();
            broker.subscribe(owner.key(), EditorStartupEvent.Before.class, ignored -> {
                startupThread.set(Thread.currentThread());
                order.add("startup-before");
            });
            owner.activate();

            editorCoordinator.publishStartup("5.3.02");
            order.add("startup-after-call");

            assertEquals(List.of("startup-before", "startup-after-call"), order);
            assertSame(Thread.currentThread(), startupThread.get());
        } finally {
            scheduler.shutdown();
        }
    }
}

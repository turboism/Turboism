package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.EntrypointSubscriberCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Pins the document-level projections the project-file coordinator publishes. */
class ProjectDocumentLifecycleEventTest {

    @Test
    void openPublishesDocumentPhasesAndTheSemanticDocumentOperation() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ProjectFileLifecycleCoordinator coordinator = new ProjectFileLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("project-document-events");
            final CountDownLatch completion = new CountDownLatch(3);
            final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Subscriber(events, completion))));
            owner.activate();

            final ProjectFileLifecycleCoordinator.Invocation invocation = coordinator.begin(operation());
            coordinator.complete(invocation, content(), true, null);

            assertTrue(completion.await(2, TimeUnit.SECONDS));
            assertEquals("document-before:OPEN", events.get(0));
            assertEquals("document-on:OPEN:ModelA:MODEL", events.get(1));
            assertEquals("document-after:OPEN:true", events.get(2));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void openWithoutBeforeContentIdPublishesCompletionContentId() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ProjectFileLifecycleCoordinator coordinator = new ProjectFileLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("project-document-open-id");
            final CountDownLatch completion = new CountDownLatch(3);
            final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Subscriber(events, completion))));
            owner.activate();

            final ProjectFileOperation openWithoutId = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.OPEN,
                    Optional.empty(),
                    "Model A",
                    Optional.of("model.cmo3"));
            final ProjectFileLifecycleCoordinator.Invocation invocation = coordinator.begin(openWithoutId);
            coordinator.complete(invocation, content(), true, null);

            assertTrue(completion.await(2, TimeUnit.SECONDS));
            assertEquals("document-before:OPEN", events.get(0));
            assertEquals("document-on:OPEN:ModelA:MODEL", events.get(1));
            assertEquals("document-after:OPEN:true", events.get(2));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void controllableDocumentOperationsPublishPairedSemanticPhasesSharingOneSequence() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ProjectFileLifecycleCoordinator coordinator = new ProjectFileLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("project-document-semantic");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final List<Long> sequences = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.Before.class, event -> {
                phases.add("before:" + event.operation().operation());
                sequences.add(event.operation().sequence());
            });
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, event -> {
                phases.add("on:" + event.operation().operation());
                sequences.add(event.operation().sequence());
            });
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.After.class, event -> {
                phases.add("after:" + event.operation().operation() + ":" + event.confirmed());
                sequences.add(event.operation().sequence());
            });
            owner.activate();

            final ProjectFileLifecycleCoordinator.Invocation save =
                    coordinator.begin(operation(ProjectFileOperationType.SAVE));
            coordinator.complete(save, content(), true, null);
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertEquals(
                    List.of("before:SAVE_DOCUMENT", "on:SAVE_DOCUMENT", "after:SAVE_DOCUMENT:true"),
                    List.copyOf(phases));
            assertEquals(1, sequences.stream().distinct().count(), () -> "phases lost their sequence: " + phases);

            phases.clear();
            sequences.clear();
            final ProjectFileLifecycleCoordinator.Invocation close =
                    coordinator.begin(operation(ProjectFileOperationType.CLOSE));
            coordinator.complete(close, content(), false, null);
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertEquals(
                    List.of("before:CLOSE_DOCUMENT", "after:CLOSE_DOCUMENT:false"),
                    List.copyOf(phases),
                    "a rejected close settles paired without an On phase");
            assertEquals(1, sequences.stream().distinct().count(), () -> "phases lost their sequence: " + phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void saveInsideASaveAsKeepsTheSemanticBeforeSuppressed() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ProjectFileLifecycleCoordinator coordinator = new ProjectFileLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("project-document-save-as");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, event -> phases.add(phaseName(event)));
            owner.activate();

            semantic.runWithOutcome(
                    CubismOperation.SAVE_DOCUMENT_AS,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.of("save.as"),
                    () -> {
                        final ProjectFileLifecycleCoordinator.Invocation save =
                                coordinator.begin(operation(ProjectFileOperationType.SAVE));
                        coordinator.complete(save, content(), true, null);
                        return "ok";
                    },
                    result -> true);
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));

            assertEquals(
                    List.of("before:SAVE_DOCUMENT_AS", "on:SAVE_DOCUMENT_AS", "after:SAVE_DOCUMENT_AS:true"),
                    List.copyOf(phases),
                    "an inner save must not repeat a document operation the save-as already owns");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void saveInsideActiveSaveDocumentSuppressesDuplicateSemanticEventWhileKeepingDocumentEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ProjectFileLifecycleCoordinator coordinator = new ProjectFileLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("project-document-save-dedup");
            final List<String> semanticPhases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final List<String> documentPhases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final CountDownLatch docCompletion = new CountDownLatch(3);
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.class, event -> semanticPhases.add(phaseName(event)));
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Subscriber(documentPhases, docCompletion))));
            owner.activate();

            semantic.runWithOutcome(
                    CubismOperation.SAVE_DOCUMENT,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.of("save"),
                    () -> {
                        final ProjectFileLifecycleCoordinator.Invocation save =
                                coordinator.begin(operation(ProjectFileOperationType.SAVE));
                        coordinator.complete(save, content(), true, null);
                        return "ok";
                    },
                    result -> true);
            assertTrue(docCompletion.await(2, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));

            assertEquals(
                    List.of("before:SAVE_DOCUMENT", "on:SAVE_DOCUMENT", "after:SAVE_DOCUMENT:true"),
                    List.copyOf(semanticPhases),
                    "an inner save must not duplicate SAVE_DOCUMENT owned by the active command");
            assertEquals(
                    List.of("document-before:SAVE", "document-on:SAVE:ModelA:MODEL", "document-after:SAVE:true"),
                    List.copyOf(documentPhases),
                    "ProjectDocumentLifecycleEvent phases must still be published");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void createAndOpenInsideActiveOpenDocumentSuppressDuplicateSemanticEventWhileKeepingDocumentEvents()
            throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ProjectFileLifecycleCoordinator coordinator = new ProjectFileLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("project-document-open-dedup");
            final List<String> semanticPhases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final List<String> documentPhases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final CountDownLatch docCompletion = new CountDownLatch(6);
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.class, event -> semanticPhases.add(phaseName(event)));
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Subscriber(documentPhases, docCompletion))));
            owner.activate();

            semantic.runWithOutcome(
                    CubismOperation.OPEN_DOCUMENT,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.of("new.model"),
                    () -> {
                        final ProjectFileLifecycleCoordinator.Invocation create =
                                coordinator.begin(operation(ProjectFileOperationType.CREATE));
                        coordinator.complete(create, content(), true, null);
                        broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
                        final ProjectFileLifecycleCoordinator.Invocation open =
                                coordinator.begin(operation(ProjectFileOperationType.OPEN));
                        coordinator.complete(open, content(), true, null);
                        return "ok";
                    },
                    result -> true);
            assertTrue(docCompletion.await(2, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));

            assertEquals(
                    List.of("before:OPEN_DOCUMENT", "on:OPEN_DOCUMENT", "after:OPEN_DOCUMENT:true"),
                    List.copyOf(semanticPhases),
                    "inner create/open must not duplicate OPEN_DOCUMENT owned by the active command");
            assertEquals(
                    List.of(
                            "document-before:CREATE",
                            "document-on:CREATE:ModelA:MODEL",
                            "document-after:CREATE:true",
                            "document-before:OPEN",
                            "document-on:OPEN:ModelA:MODEL",
                            "document-after:OPEN:true"),
                    List.copyOf(documentPhases),
                    "ProjectDocumentLifecycleEvent phases must still be published");
        } finally {
            scheduler.shutdown();
        }
    }

    private static String phaseName(final CubismOperationLifecycleEvent event) {
        final String phase = event instanceof CubismOperationLifecycleEvent.Before
                ? "before"
                : event instanceof CubismOperationLifecycleEvent.On ? "on" : "after";
        final String detail =
                phase.equals("after") ? ":" + ((CubismOperationLifecycleEvent.After) event).confirmed() : "";
        return phase + ":" + event.operation().operation() + detail;
    }

    @Test
    void switchedDocumentReportsTheSwitchOperationAndTheSemanticSwitch() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("document-switch-events");
            final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
            final CountDownLatch completion = new CountDownLatch(2);
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new SwitchSubscriber(events, completion))));
            owner.activate();
            final ProjectDocumentLifecycleEvents documentEvents = new ProjectDocumentLifecycleEvents();
            documentEvents.attachEventBroker(broker);

            documentEvents.switchedDocument(Optional.of("DocumentB"), Optional.of(DocumentKind.MODEL));

            assertTrue(completion.await(2, TimeUnit.SECONDS));
            assertEquals(List.of("document-on:SWITCH_ACTIVE:DocumentB", "semantic:SWITCH_DOCUMENT"), events);
        } finally {
            scheduler.shutdown();
        }
    }

    private static ProjectFileOperation operation() {
        return new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.OPEN,
                Optional.of("ModelA"),
                "Model A",
                Optional.of("model.cmo3"));
    }

    private static ProjectFileOperation operation(final ProjectFileOperationType type) {
        return new ProjectFileOperation(
                ProjectContentKind.MODEL, type, Optional.of("ModelA"), "Model A", Optional.of("model.cmo3"));
    }

    private static ProjectContentSnapshot content() {
        return new ProjectContentSnapshot(
                "ModelA",
                "Model A",
                ProjectContentKind.MODEL,
                Optional.of(java.nio.file.Path.of("model.cmo3")),
                List.of("DocumentA"));
    }

    /** Counts the document phases of one open operation. */
    public static final class Subscriber {
        private final List<String> events;
        private final CountDownLatch completion;

        private Subscriber(final List<String> events, final CountDownLatch completion) {
            this.events = events;
            this.completion = completion;
        }

        @SubscribeEvent
        public void before(final ProjectDocumentLifecycleEvent.Before event) {
            events.add("document-before:" + event.operation());
            completion.countDown();
        }

        @SubscribeEvent
        public void on(final ProjectDocumentLifecycleEvent.On event) {
            events.add("document-on:" + event.operation() + ":"
                    + event.documentId().orElse("none") + ":"
                    + event.kind().map(Enum::name).orElse("none"));
            completion.countDown();
        }

        @SubscribeEvent
        public void after(final ProjectDocumentLifecycleEvent.After event) {
            events.add("document-after:" + event.operation() + ":" + event.succeeded());
            completion.countDown();
        }
    }

    /** Counts one document switch and the semantic operation it proves. */
    public static final class SwitchSubscriber {
        private final List<String> events;
        private final CountDownLatch completion;

        private SwitchSubscriber(final List<String> events, final CountDownLatch completion) {
            this.events = events;
            this.completion = completion;
        }

        @SubscribeEvent
        public void on(final ProjectDocumentLifecycleEvent.On event) {
            if (event.operation() != ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE) {
                return;
            }
            events.add("document-on:" + event.operation() + ":"
                    + event.documentId().orElse("none"));
            completion.countDown();
        }

        @SubscribeEvent
        public void semantic(final CubismOperationLifecycleEvent.On event) {
            if (event.operation().operation() == CubismOperation.SWITCH_DOCUMENT) {
                events.add("semantic:" + event.operation().operation());
                completion.countDown();
            }
        }
    }
}

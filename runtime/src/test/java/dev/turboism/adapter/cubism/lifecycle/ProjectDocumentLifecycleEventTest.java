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

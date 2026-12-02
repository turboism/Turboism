package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Pins the ordered texture-atlas lifecycle states the runtime producers publish. */
class TextureAtlasLifecycleEventTest {

    @Test
    void capturedDataModelReportsOpenEditorThenDataModelChanged() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("atlas-capture-observer");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch completion = new CountDownLatch(6);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.Before.class, event -> {
                phases.add("before:" + event.operation());
                completion.countDown();
            });
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.On.class, event -> {
                phases.add("on:" + event.operation());
                completion.countDown();
            });
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.After.class, event -> {
                phases.add("after:" + event.operation() + ":" + event.succeeded());
                completion.countDown();
            });
            owner.activate();
            final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
            capture.attachEventBroker(broker);

            capture.capture(new Object());
            capture.capture(new Object());

            assertTrue(completion.await(2, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "before:OPEN_EDITOR",
                            "on:OPEN_EDITOR",
                            "after:OPEN_EDITOR:true",
                            "before:DATA_MODEL_CHANGED",
                            "on:DATA_MODEL_CHANGED",
                            "after:DATA_MODEL_CHANGED:true"),
                    phases);
            capture.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void closedCaptureNeverReportsAChange() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("atlas-closed-observer");
            final List<String> phases = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.Before.class, event -> phases.add("before"));
            owner.activate();
            final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
            capture.attachEventBroker(broker);

            capture.close();
            capture.capture(new Object());

            assertTrue(capture.current().isEmpty());
            assertEquals(List.of(), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void rejectedApplySettlesWithAFailureAndNoOnState() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("atlas-apply-observer");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.On.class, event -> {
                phases.add("on:" + event.operation());
                settled.countDown();
            });
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.After.class, event -> {
                phases.add("after:" + event.operation() + ":" + event.succeeded());
                settled.countDown();
            });
            owner.activate();
            final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
            coordinator.attachEventBroker(broker);
            coordinator.connect(new RejectingProvider());
            final TextureAtlasAuthoringState expected = rejectingState();

            final TextureAtlasLayoutApplyResult result =
                    coordinator.apply(coordinator.generation(), expected, emptyPlan());

            assertTrue(result.status().isEmpty());
            assertEquals(
                    dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode.PROVIDER_REJECTED,
                    result.failureCode().orElseThrow());
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(List.of("after:APPLY_LAYOUT:false"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    private static TextureAtlasAuthoringState rejectingState() {
        return new TextureAtlasAuthoringState(
                "document",
                "model",
                "atlas",
                0L,
                new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints(1, 1, 0, 0, 1, false, false),
                List.of(),
                emptyPlan());
    }

    private static TextureAtlasLayoutPlan emptyPlan() {
        return new TextureAtlasLayoutPlan(1, 1, 1, List.of(), List.of(), 1D, List.of());
    }

    /** Provider that always refuses the apply, so the settle phase reports a failure. */
    private static final class RejectingProvider implements TextureAtlasLayoutProvider {
        @Override
        public Optional<TextureAtlasAuthoringState> current() {
            return Optional.of(rejectingState());
        }

        @Override
        public ApplyOutcome apply(
                final TextureAtlasAuthoringState expected,
                final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan plan) {
            return ApplyOutcome.REJECTED;
        }
    }
}

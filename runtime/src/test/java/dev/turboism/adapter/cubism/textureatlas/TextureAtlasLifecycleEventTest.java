package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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
            final CountDownLatch firstCompletion = new CountDownLatch(3);
            final CountDownLatch secondCompletion = new CountDownLatch(3);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.Before.class, event -> {
                phases.add("before:" + event.operation());
                (event.operation() == TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR
                                ? firstCompletion
                                : secondCompletion)
                        .countDown();
            });
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.On.class, event -> {
                phases.add("on:" + event.operation());
                (event.operation() == TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR
                                ? firstCompletion
                                : secondCompletion)
                        .countDown();
            });
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.After.class, event -> {
                phases.add("after:" + event.operation() + ":" + event.succeeded());
                (event.operation() == TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR
                                ? firstCompletion
                                : secondCompletion)
                        .countDown();
            });
            owner.activate();
            final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
            capture.attachEventBroker(broker);

            capture.capture(new Object());
            assertTrue(firstCompletion.await(2, TimeUnit.SECONDS));
            capture.capture(new Object());

            assertTrue(secondCompletion.await(2, TimeUnit.SECONDS));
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
    void invalidationListenerFailuresDoNotBlockRemainingListenersLifecycleEventsOrClose() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("atlas-fault-isolation");
            final CountDownLatch lifecyclePublished = new CountDownLatch(1);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.After.class, event -> {
                if (event.operation() == TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR) {
                    lifecyclePublished.countDown();
                }
            });
            owner.activate();

            final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
            capture.attachEventBroker(broker);
            final List<String> calls = new CopyOnWriteArrayList<>();

            capture.addInvalidationListener(() -> {
                calls.add("first");
                throw new IllegalStateException("invalidation runtime failure");
            });
            capture.addInvalidationListener(() -> {
                calls.add("second");
                throw new NoClassDefFoundError("invalidation.MissingType");
            });
            capture.addInvalidationListener(() -> calls.add("third"));

            capture.capture(new Object());
            assertEquals(List.of("first", "second", "third"), calls);
            assertTrue(lifecyclePublished.await(2, TimeUnit.SECONDS));

            calls.clear();
            capture.close();
            assertEquals(List.of("first", "second", "third"), calls);

            // Late listener registered after close runs immediately and isolates non-fatal errors.
            final List<String> lateCalls = new CopyOnWriteArrayList<>();
            capture.addInvalidationListener(() -> {
                lateCalls.add("late");
                throw new IllegalStateException("late invalidation failure");
            });
            assertEquals(List.of("late"), lateCalls);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void invalidationListenerPropagatesVirtualMachineError() {
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        capture.addInvalidationListener(() -> {
            throw new OutOfMemoryError("synthetic atlas oom");
        });
        org.junit.jupiter.api.Assertions.assertThrows(OutOfMemoryError.class, () -> capture.capture(new Object()));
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

    @Test
    void atlasReconnectAndStateResetsEmitReinitializeTextureAtlasWithHostUiOrigin() throws Exception {
        final var scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("atlas-reinit-observer");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(6);
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, event -> {
                if (event.operation().operation() == CubismOperation.REINITIALIZE_TEXTURE_ATLAS) {
                    assertEquals(
                            CubismOperationOrigin.HOST_UI, event.operation().origin());
                    if (event instanceof CubismOperationLifecycleEvent.On) {
                        phases.add("on:" + event.operation().subjectId().orElse(""));
                        delivered.countDown();
                    } else if (event instanceof CubismOperationLifecycleEvent.After after) {
                        phases.add("after:" + after.confirmed() + ":"
                                + event.operation().subjectId().orElse(""));
                        delivered.countDown();
                    }
                }
            });
            owner.activate();

            final AtomicReference<TextureAtlasAuthoringState> state = new AtomicReference<>(atlasState("atlas-1", 5L));
            final TextureAtlasLayoutProvider mutableProvider = new TextureAtlasLayoutProvider() {
                @Override
                public Optional<TextureAtlasAuthoringState> current() {
                    return Optional.ofNullable(state.get());
                }

                @Override
                public ApplyOutcome apply(
                        final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
                    return ApplyOutcome.NO_CHANGE;
                }
            };

            final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
            coordinator.attachEventBroker(broker);
            // Initial connect establishes baseline without emitting REINITIALIZE_TEXTURE_ATLAS.
            coordinator.connect(mutableProvider);
            assertTrue(coordinator.current().isPresent());

            // 1. Atlas identity replacement within same document/model.
            state.set(atlasState("atlas-2", 0L));
            assertTrue(coordinator.current().isPresent());

            // 2. Revision reset on the same atlas.
            state.set(atlasState("atlas-2", 3L));
            assertTrue(coordinator.current().isPresent());
            state.set(atlasState("atlas-2", 0L));
            assertTrue(coordinator.current().isPresent());

            // 3. Provider deactivation and reconnection.
            coordinator.deactivate();
            coordinator.connect(mutableProvider);

            assertTrue(delivered.await(2, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "on:atlas-2",
                            "after:true:atlas-2",
                            "on:atlas-2",
                            "after:true:atlas-2",
                            "on:atlas-2",
                            "after:true:atlas-2"),
                    phases);
            coordinator.close();
        } finally {
            scheduler.shutdown();
        }
    }

    private static TextureAtlasAuthoringState atlasState(final String atlasId, final long revision) {
        return new TextureAtlasAuthoringState(
                "document",
                "model",
                atlasId,
                revision,
                new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints(1, 1, 0, 0, 1, false, false),
                List.of(),
                emptyPlan());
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

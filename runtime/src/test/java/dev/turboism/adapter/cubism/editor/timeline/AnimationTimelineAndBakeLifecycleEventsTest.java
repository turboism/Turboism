package dev.turboism.adapter.cubism.editor.timeline;
import dev.turboism.adapter.cubism.editor.transaction.AnimationTimelineVetoedException;
import dev.turboism.adapter.cubism.editor.transaction.AnimationTimelineLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.AnimationBakeVetoedException;
import dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.animation.AnimationBakeLifecycleEvent;
import dev.turboism.sdk.cubism.animation.AnimationTimelineLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class AnimationTimelineAndBakeLifecycleEventsTest {

    @Test
    void timelineLifecycleAllowEmitsAllFourPhasesInOrder() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.timeline.allow");
            owner.activate();
            final AnimationTimelineLifecycleEvents events = new AnimationTimelineLifecycleEvents();
            events.attachEventBroker(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch asyncLatch = new CountDownLatch(2);

            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.BeforeVeto.class, e -> {
                assertEquals(AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE, e.scope());
                assertEquals(AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME, e.operation());
                assertEquals(OptionalInt.of(12), e.startFrame());
                assertEquals(OptionalInt.of(12), e.endFrame());
                phases.add("BeforeVeto");
            });
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.On.class, e -> {
                phases.add("On");
                asyncLatch.countDown();
            });
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                asyncLatch.countDown();
            });

            final String result = events.execute(
                    AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                    AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE,
                    "ParamAngleX",
                    Optional.of("scene-1"),
                    Optional.of("track-1"),
                    Optional.of("ParamAngleX"),
                    OptionalInt.of(12),
                    OptionalInt.of(12),
                    () -> {
                        phases.add("Mutation");
                        return "ok";
                    });

            assertEquals("ok", result);
            assertTrue(asyncLatch.await(5, TimeUnit.SECONDS), "Timed out waiting for async timeline events");
            assertEquals(List.of("BeforeVeto", "Before", "Mutation", "On", "After:true"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void timelineLifecycleVetoPreventsMutationAndRecordsVetoInDeferredSemanticScope() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.timeline.veto");
            owner.activate();
            final AnimationTimelineLifecycleEvents events = new AnimationTimelineLifecycleEvents();
            events.attachEventBroker(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicBoolean mutated = new AtomicBoolean(false);
            final AtomicBoolean semanticPublished = new AtomicBoolean(false);
            final AtomicBoolean vetoRecorded = new AtomicBoolean(false);

            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto");
                e.cancel("timeline locked");
            });
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.After.class, e -> phases.add("After"));

            final AnimationTimelineVetoedException ex = assertThrows(
                    AnimationTimelineVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admittedOutcome -> {
                                semanticPublished.set(true);
                                admittedOutcome.getAsBoolean();
                            },
                            () -> {
                                try {
                                    return events.execute(
                                            AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                                            AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE,
                                            "ParamAngleX",
                                            Optional.of("scene-1"),
                                            Optional.of("track-1"),
                                            Optional.of("ParamAngleX"),
                                            OptionalInt.of(5),
                                            OptionalInt.of(5),
                                            () -> {
                                                mutated.set(true);
                                                return null;
                                            });
                                } finally {
                                    vetoRecorded.set(DeferredSemanticLifecycleScope.wasVetoed());
                                }
                            }));

            assertEquals("timeline locked", ex.reason());
            assertEquals(AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME, ex.operation());
            assertTrue(vetoRecorded.get(), "Vetoed timeline write must record veto on DeferredSemanticLifecycleScope");
            assertFalse(mutated.get(), "Vetoed timeline write must not execute mutation");
            assertFalse(semanticPublished.get(), "Vetoed timeline write must suppress CubismOperationLifecycleEvent");
            assertEquals(List.of("BeforeVeto"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void timelineLifecycleFailureAfterBeforePublishesAfterFalse() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.timeline.failure");
            owner.activate();
            final AnimationTimelineLifecycleEvents events = new AnimationTimelineLifecycleEvents();
            events.attachEventBroker(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);

            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner.key(), AnimationTimelineLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                afterLatch.countDown();
            });

            assertThrows(
                    IllegalStateException.class,
                    () -> events.execute(
                            AnimationTimelineLifecycleEvent.Operation.SET_SCENE_NAME,
                            AnimationTimelineLifecycleEvent.Scope.SCENE,
                            "scene-1",
                            Optional.of("scene-1"),
                            Optional.empty(),
                            Optional.empty(),
                            OptionalInt.empty(),
                            OptionalInt.empty(),
                            () -> {
                                throw new IllegalStateException("host failed");
                            }));

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "Timed out waiting for After(false)");
            assertEquals(List.of("Before", "After:false"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void bakeLifecycleAllowAndVetoCoverSyncAndCommandPaths() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.bake.lifecycle");
            owner.activate();
            final AnimationBakeLifecycleEvents events = new AnimationBakeLifecycleEvents();
            events.attachEventBroker(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger keyframesObserved = new AtomicInteger(-1);
            final CountDownLatch allowLatch = new CountDownLatch(2);

            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:" + e.kind() + ":" + e.mode());
                if (e.kind() == AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS) {
                    e.cancel("sound bake blocked");
                }
            });
            broker.subscribe(
                    owner.key(), AnimationBakeLifecycleEvent.Before.class, e -> phases.add("Before:" + e.kind()));
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.On.class, e -> {
                phases.add("On:" + e.kind());
                allowLatch.countDown();
            });
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.kind() + ":" + e.succeeded());
                keyframesObserved.set(e.totalKeyframesWritten());
                allowLatch.countDown();
            });

            final int count = events.execute(
                    AnimationBakeLifecycleEvent.Kind.LIP_SYNC_KEYFRAMES,
                    AnimationBakeLifecycleEvent.Mode.SYNC,
                    "track-1",
                    Optional.of("scene-1"),
                    Optional.of("track-1"),
                    Optional.of("sound-1"),
                    () -> 24,
                    written -> new AnimationBakeLifecycleEvents.BakeMetrics(1, written, 0));

            assertEquals(24, count);
            assertTrue(allowLatch.await(5, TimeUnit.SECONDS), "Timed out waiting for async bake events");
            assertEquals(24, keyframesObserved.get());
            assertEquals(
                    List.of(
                            "BeforeVeto:LIP_SYNC_KEYFRAMES:SYNC",
                            "Before:LIP_SYNC_KEYFRAMES",
                            "On:LIP_SYNC_KEYFRAMES",
                            "After:LIP_SYNC_KEYFRAMES:true"),
                    phases);

            phases.clear();
            final AtomicBoolean soundCommandExecuted = new AtomicBoolean(false);
            final AtomicBoolean semanticEmitted = new AtomicBoolean(false);
            final AtomicBoolean vetoRecorded = new AtomicBoolean(false);
            final AnimationBakeVetoedException vetoed = assertThrows(
                    AnimationBakeVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admittedOutcome -> {
                                semanticEmitted.set(true);
                                admittedOutcome.getAsBoolean();
                            },
                            () -> {
                                try {
                                    return events.execute(
                                            AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS,
                                            AnimationBakeLifecycleEvent.Mode.SYNC,
                                            "voice.wav",
                                            Optional.empty(),
                                            Optional.empty(),
                                            Optional.of("voice.wav"),
                                            () -> {
                                                soundCommandExecuted.set(true);
                                                return null;
                                            },
                                            ignored -> AnimationBakeLifecycleEvents.BakeMetrics.ZERO);
                                } finally {
                                    vetoRecorded.set(DeferredSemanticLifecycleScope.wasVetoed());
                                }
                            }));

            assertEquals("sound bake blocked", vetoed.reason());
            assertEquals(AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS, vetoed.kind());
            assertTrue(vetoRecorded.get(), "Vetoed bake must record veto on DeferredSemanticLifecycleScope");
            assertFalse(soundCommandExecuted.get());
            assertFalse(semanticEmitted.get());
            assertEquals(List.of("BeforeVeto:CREATE_SCENE_FROM_SOUNDS:SYNC"), phases);
        } finally {
            scheduler.shutdown();
        }
    }
}

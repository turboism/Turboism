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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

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

            broker.subscribe(
                    owner.key(), AnimationTimelineLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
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
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), phases);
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

    @Test
    void bakeLifecycleMetricsExtractorFailureAfterCommitStillEmitsOnAndAfterSucceededTrue() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.bake.extractor.failure");
            owner.activate();
            final AnimationBakeLifecycleEvents events = new AnimationBakeLifecycleEvents();
            events.attachEventBroker(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch asyncLatch = new CountDownLatch(2);

            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.On.class, e -> {
                phases.add("On:" + e.bakedParameterCount() + ":" + e.totalKeyframesWritten());
                asyncLatch.countDown();
            });
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                asyncLatch.countDown();
            });

            final IllegalStateException thrown = assertThrows(
                    IllegalStateException.class,
                    () -> events.execute(
                            AnimationBakeLifecycleEvent.Kind.LIP_SYNC_TO_PARAMETERS,
                            AnimationBakeLifecycleEvent.Mode.SYNC,
                            "track-1",
                            Optional.of("scene-1"),
                            Optional.of("track-1"),
                            Optional.empty(),
                            () -> {
                                phases.add("Committed");
                                return 12;
                            },
                            ignored -> {
                                throw new IllegalStateException("extractor boom");
                            }));

            assertEquals("extractor boom", thrown.getMessage());
            assertTrue(asyncLatch.await(5, TimeUnit.SECONDS), "Timed out waiting for On and After events");
            assertEquals(List.of("BeforeVeto", "Before", "Committed", "On:0:0", "After:true"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishersRejectNullAndBlankIdentifiers() {
        final AnimationBakeLifecycleEvents bakeEvents = new AnimationBakeLifecycleEvents();
        final AnimationTimelineLifecycleEvents timelineEvents = new AnimationTimelineLifecycleEvents();

        assertThrows(
                NullPointerException.class,
                () -> bakeEvents.execute(
                        AnimationBakeLifecycleEvent.Kind.LIP_SYNC_KEYFRAMES,
                        AnimationBakeLifecycleEvent.Mode.SYNC,
                        null,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        () -> 1,
                        ignored -> AnimationBakeLifecycleEvents.BakeMetrics.ZERO));
        assertThrows(
                IllegalArgumentException.class,
                () -> bakeEvents.execute(
                        AnimationBakeLifecycleEvent.Kind.LIP_SYNC_KEYFRAMES,
                        AnimationBakeLifecycleEvent.Mode.SYNC,
                        "   ",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        () -> 1,
                        ignored -> AnimationBakeLifecycleEvents.BakeMetrics.ZERO));

        assertThrows(
                NullPointerException.class,
                () -> timelineEvents.execute(
                        AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                        AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE,
                        null,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        () -> {}));
        assertThrows(
                IllegalArgumentException.class,
                () -> timelineEvents.execute(
                        AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                        AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE,
                        " ",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        () -> {}));
    }

    @Test
    void beforeVetoOpenCallbackEnforcesScopeAndOwnerThread() throws Exception {
        final AnimationBakeLifecycleEvent.BeforeVeto capturedBake;
        try (AnimationBakeLifecycleEvent.BeforeVeto.Callback callback =
                AnimationBakeLifecycleEvent.BeforeVeto.openCallback(
                        AnimationBakeLifecycleEvent.Kind.MOTION_SYNC_TRACK,
                        AnimationBakeLifecycleEvent.Mode.ASYNC,
                        "track-1",
                        Optional.of("scene-1"),
                        Optional.of("track-1"),
                        Optional.empty())) {
            capturedBake = callback.event();
            final AtomicBoolean offThreadRejected = new AtomicBoolean(false);
            final Thread other = new Thread(() -> {
                try {
                    capturedBake.cancel("wrong thread");
                } catch (final IllegalStateException expected) {
                    offThreadRejected.set(true);
                }
            });
            other.start();
            other.join(5_000);
            assertTrue(offThreadRejected.get(), "Off-thread cancel() must be rejected by CallbackScope");
        }
        assertThrows(IllegalStateException.class, () -> capturedBake.cancel("after close"));

        final AnimationTimelineLifecycleEvent.BeforeVeto capturedTimeline;
        try (AnimationTimelineLifecycleEvent.BeforeVeto.Callback callback =
                AnimationTimelineLifecycleEvent.BeforeVeto.openCallback(
                        AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                        AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE,
                        "ParamAngleX",
                        Optional.of("scene-1"),
                        Optional.of("track-1"),
                        Optional.of("ParamAngleX"),
                        OptionalInt.of(1),
                        OptionalInt.of(1))) {
            capturedTimeline = callback.event();
        }
        assertThrows(IllegalStateException.class, () -> capturedTimeline.cancel("after close"));
    }

    @Test
    void bakeLifecycleActionFailureAfterBeforePublishesBeforeVetoBeforeAndAfterFalse() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.bake.action.failure");
            owner.activate();
            final AnimationBakeLifecycleEvents events = new AnimationBakeLifecycleEvents();
            events.attachEventBroker(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);

            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner.key(), AnimationBakeLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded() + ":" + e.bakedParameterCount() + ":" + e.totalKeyframesWritten());
                afterLatch.countDown();
            });

            assertThrows(
                    IllegalStateException.class,
                    () -> events.execute(
                            AnimationBakeLifecycleEvent.Kind.LIP_SYNC_KEYFRAMES,
                            AnimationBakeLifecycleEvent.Mode.SYNC,
                            "track-1",
                            Optional.of("scene-1"),
                            Optional.of("track-1"),
                            Optional.of("sound-1"),
                            () -> {
                                throw new IllegalStateException("bake failed");
                            },
                            ignored -> new AnimationBakeLifecycleEvents.BakeMetrics(1, 5, 0)));

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "Timed out waiting for After(false)");
            assertEquals(List.of("BeforeVeto", "Before", "After:false:0:0"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void productionCallersOfAnimationTimelineLifecycleEventsMustUseExecuteToPreserveCompletePhaseSequence()
            throws Exception {
        final String ownerInternalName =
                AnimationTimelineLifecycleEvents.class.getName().replace('.', '/');
        final List<String> violations =
                findProductionRawPhaseInvocations(ownerInternalName, Set.of("veto", "before", "on", "after"));
        assertEquals(
                List.of(),
                violations,
                "Production callers of AnimationTimelineLifecycleEvents must use execute() so the complete "
                        + "BeforeVeto -> Before -> [On] -> After phase sequence invariant is preserved");
    }

    @Test
    void productionCallersOfAnimationBakeLifecycleEventsMustNotCallRawVetoOrBeforeDirectly() throws Exception {
        final String ownerInternalName =
                AnimationBakeLifecycleEvents.class.getName().replace('.', '/');
        final List<String> violations = findProductionRawPhaseInvocations(ownerInternalName, Set.of("veto", "before"));
        assertEquals(
                List.of(),
                violations,
                "Production callers of AnimationBakeLifecycleEvents must use execute() or "
                        + "checkBeforeVetoAndPublishBefore() so BeforeVeto -> Before atomicity is preserved");
    }

    private static List<String> findProductionRawPhaseInvocations(
            final String targetOwnerInternalName, final Set<String> forbiddenMethods) throws Exception {
        final Path classesRoot = Path.of(AnimationTimelineLifecycleEvents.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        assertTrue(Files.isDirectory(classesRoot), "Expected runtime main classes directory: " + classesRoot);

        final List<String> violations = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(classesRoot)) {
            final List<Path> classFiles = walk.filter(path -> path.toString().endsWith(".class"))
                    .toList();
            for (final Path classFile : classFiles) {
                final ClassReader reader = new ClassReader(Files.readAllBytes(classFile));
                final String currentClassName = reader.getClassName();
                if (currentClassName.equals(targetOwnerInternalName)
                        || currentClassName.startsWith(targetOwnerInternalName + "$")) {
                    continue;
                }
                reader.accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String methodName,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String name,
                                            final String desc,
                                            final boolean isInterface) {
                                        if (targetOwnerInternalName.equals(owner) && forbiddenMethods.contains(name)) {
                                            violations.add(currentClassName + "#" + methodName + " invokes " + owner
                                                    + "#" + name + desc);
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        return violations;
    }
}

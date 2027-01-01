package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.AnimationBakeLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationTimelineLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class AnimationTimelineAndBakeLifecycleEventsTest {

    @Test
    void timelineLifecycleAllowEmitsAllFourPhasesInOrder() {
        final RuntimeEventBroker broker = new RuntimeEventBroker();
        final AnimationTimelineLifecycleEvents events = new AnimationTimelineLifecycleEvents();
        events.attachEventBroker(broker);
        final Object owner = new Object();
        final List<String> phases = new ArrayList<>();

        broker.subscribe(owner, AnimationTimelineLifecycleEvent.BeforeVeto.class, e -> {
            assertEquals(AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE, e.scope());
            assertEquals(AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME, e.operation());
            assertEquals(OptionalInt.of(12), e.frameHint());
            assertEquals(OptionalInt.of(1), e.itemCount());
            phases.add("BeforeVeto");
        });
        broker.subscribe(owner, AnimationTimelineLifecycleEvent.Before.class, e -> phases.add("Before"));
        broker.subscribe(owner, AnimationTimelineLifecycleEvent.On.class, e -> phases.add("On"));
        broker.subscribe(
                owner, AnimationTimelineLifecycleEvent.After.class, e -> phases.add("After:" + e.succeeded()));

        final String result = events.run(
                AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE,
                AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                Optional.of("anim.can3"),
                Optional.of("scene-1"),
                Optional.of("track-1"),
                Optional.of("ParamAngleX"),
                OptionalInt.of(12),
                OptionalInt.of(1),
                () -> {
                    phases.add("Mutation");
                    return "ok";
                });

        assertEquals("ok", result);
        assertEquals(List.of("BeforeVeto", "Before", "On", "Mutation", "After:true"), phases);
    }

    @Test
    void timelineLifecycleVetoPreventsMutationAndSuppressesDeferredSemanticLifecycle() {
        final RuntimeEventBroker broker = new RuntimeEventBroker();
        final AnimationTimelineLifecycleEvents events = new AnimationTimelineLifecycleEvents();
        events.attachEventBroker(broker);
        final Object owner = new Object();
        final List<String> phases = new ArrayList<>();
        final AtomicBoolean mutated = new AtomicBoolean(false);
        final AtomicBoolean semanticPublished = new AtomicBoolean(false);

        broker.subscribe(owner, AnimationTimelineLifecycleEvent.BeforeVeto.class, e -> {
            phases.add("BeforeVeto");
            e.cancel("timeline locked");
        });
        broker.subscribe(owner, AnimationTimelineLifecycleEvent.Before.class, e -> phases.add("Before"));
        broker.subscribe(owner, AnimationTimelineLifecycleEvent.On.class, e -> phases.add("On"));
        broker.subscribe(owner, AnimationTimelineLifecycleEvent.After.class, e -> phases.add("After"));

        final AnimationTimelineVetoedException ex = assertThrows(
                AnimationTimelineVetoedException.class,
                () -> DeferredSemanticLifecycleScope.run(
                        CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                        "ParamAngleX",
                        () -> semanticPublished.set(true),
                        confirmed -> semanticPublished.set(true),
                        () -> events.run(
                                AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE,
                                AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME,
                                Optional.of("anim.can3"),
                                Optional.of("scene-1"),
                                Optional.of("track-1"),
                                Optional.of("ParamAngleX"),
                                OptionalInt.of(5),
                                OptionalInt.of(1),
                                () -> {
                                    mutated.set(true);
                                    return null;
                                }),
                        result -> true));

        assertEquals("timeline locked", ex.reason());
        assertEquals(AnimationTimelineLifecycleEvent.Scope.ATTRIBUTE, ex.scope());
        assertEquals(AnimationTimelineLifecycleEvent.Operation.SET_KEYFRAME, ex.operation());
        assertFalse(mutated.get(), "Vetoed timeline write must not execute mutation");
        assertFalse(semanticPublished.get(), "Vetoed timeline write must suppress CubismOperationLifecycleEvent");
        assertEquals(List.of("BeforeVeto"), phases);
    }

    @Test
    void timelineLifecycleFailureAfterBeforePublishesAfterFalse() {
        final RuntimeEventBroker broker = new RuntimeEventBroker();
        final AnimationTimelineLifecycleEvents events = new AnimationTimelineLifecycleEvents();
        events.attachEventBroker(broker);
        final Object owner = new Object();
        final List<String> phases = new ArrayList<>();

        broker.subscribe(owner, AnimationTimelineLifecycleEvent.Before.class, e -> phases.add("Before"));
        broker.subscribe(owner, AnimationTimelineLifecycleEvent.On.class, e -> phases.add("On"));
        broker.subscribe(
                owner, AnimationTimelineLifecycleEvent.After.class, e -> phases.add("After:" + e.succeeded()));

        assertThrows(
                IllegalStateException.class,
                () -> events.run(
                        AnimationTimelineLifecycleEvent.Scope.SCENE,
                        AnimationTimelineLifecycleEvent.Operation.RENAME_SCENE,
                        Optional.of("anim.can3"),
                        Optional.of("scene-1"),
                        Optional.empty(),
                        Optional.empty(),
                        OptionalInt.empty(),
                        OptionalInt.empty(),
                        () -> {
                            throw new IllegalStateException("host failed");
                        }));

        assertEquals(List.of("Before", "On", "After:false"), phases);
    }

    @Test
    void bakeLifecycleAllowAndVetoCoverSyncAndAsyncPaths() {
        final RuntimeEventBroker broker = new RuntimeEventBroker();
        final AnimationBakeLifecycleEvents events = new AnimationBakeLifecycleEvents();
        events.attachEventBroker(broker);
        final Object owner = new Object();
        final List<String> phases = new ArrayList<>();
        final AtomicInteger bakedCountObserved = new AtomicInteger(-1);

        broker.subscribe(owner, AnimationBakeLifecycleEvent.BeforeVeto.class, e -> {
            phases.add("BeforeVeto:" + e.kind() + ":" + e.mode());
            if (e.kind() == AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS) {
                e.cancel("sound bake blocked");
            }
        });
        broker.subscribe(owner, AnimationBakeLifecycleEvent.Before.class, e -> phases.add("Before:" + e.kind()));
        broker.subscribe(owner, AnimationBakeLifecycleEvent.On.class, e -> phases.add("On:" + e.kind()));
        broker.subscribe(owner, AnimationBakeLifecycleEvent.After.class, e -> {
            phases.add("After:" + e.kind() + ":" + e.succeeded());
            e.bakedCount().ifPresent(bakedCountObserved::set);
        });

        final int count = events.run(
                AnimationBakeLifecycleEvent.Kind.LIP_SYNC_KEYFRAMES,
                AnimationBakeLifecycleEvent.Mode.SYNC,
                Optional.of("scene-1"),
                Optional.of("track-1"),
                Optional.empty(),
                Optional.of("sound-1"),
                () -> 24,
                OptionalInt::of);

        assertEquals(24, count);
        assertEquals(24, bakedCountObserved.get());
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
        final AnimationBakeVetoedException vetoed = assertThrows(
                AnimationBakeVetoedException.class,
                () -> DeferredSemanticLifecycleScope.run(
                        CubismOperation.EXECUTE_COMMAND,
                        "CREATE_SCENE_FROM_SOUNDS",
                        () -> semanticEmitted.set(true),
                        confirmed -> semanticEmitted.set(true),
                        () -> events.run(
                                AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS,
                                AnimationBakeLifecycleEvent.Mode.SYNC,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.of("voice.wav"),
                                () -> {
                                    soundCommandExecuted.set(true);
                                    return null;
                                },
                                ignored -> OptionalInt.empty()),
                        ignored -> true));

        assertEquals("sound bake blocked", vetoed.reason());
        assertEquals(AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS, vetoed.kind());
        assertEquals(AnimationBakeLifecycleEvent.Mode.SYNC, vetoed.mode());
        assertFalse(soundCommandExecuted.get());
        assertFalse(semanticEmitted.get());
        assertEquals(List.of("BeforeVeto:CREATE_SCENE_FROM_SOUNDS:SYNC"), phases);
        assertTrue(events.hasBeforeVetoSubscribers());
    }
}

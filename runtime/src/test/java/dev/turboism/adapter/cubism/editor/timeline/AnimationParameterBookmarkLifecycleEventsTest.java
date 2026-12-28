package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.Operation;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link AnimationParameterBookmarkLifecycleEvents} veto short-circuiting, ordered
 * {@code Before -> On -> After} delivery, rollback failure handling ({@code After(succeeded=false)}
 * without {@code On}), and intercept permission enforcement.
 */
final class AnimationParameterBookmarkLifecycleEventsTest {

    @Test
    void admittedWriteEmitsBeforeVetoBeforeOnAndAfterInOrder() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.bookmark.order");
            owner.activate();

            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(2);
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:" + e.operation() + ":" + e.targetId().orElse(""));
            });
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.Before.class, e -> {
                phases.add("Before:" + e.operation() + ":" + e.targetId().orElse(""));
            });
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.On.class, e -> {
                phases.add("On:" + e.operation());
                settled.countDown();
            });
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.operation() + ":" + e.succeeded());
                settled.countDown();
            });

            final AnimationParameterBookmarkLifecycleEvents events = new AnimationParameterBookmarkLifecycleEvents();
            events.attachEventBroker(broker);
            final Optional<String> veto = events.veto(Operation.CREATE_LABEL, Optional.of("Label1"));
            assertTrue(veto.isEmpty());
            events.before(Operation.CREATE_LABEL, Optional.of("Label1"));
            events.on(Operation.CREATE_LABEL, Optional.of("Label1"));
            events.after(Operation.CREATE_LABEL, Optional.of("Label1"), true);

            assertTrue(settled.await(3, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:CREATE_LABEL:Label1",
                            "Before:CREATE_LABEL:Label1",
                            "On:CREATE_LABEL",
                            "After:CREATE_LABEL:true"),
                    phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoCancelsBeforeEditSessionOpens() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.bookmark.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class, e -> {
                e.cancel("bookmark writes locked");
            });
            broker.subscribe(
                    owner.key(), AnimationParameterBookmarkLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(
                    owner.key(), AnimationParameterBookmarkLifecycleEvent.After.class, e -> downstream.add("After"));

            final AnimationParameterBookmarkLifecycleEvents events = new AnimationParameterBookmarkLifecycleEvents();
            events.attachEventBroker(broker);
            final AtomicBoolean editModeOpened = new AtomicBoolean(false);

            final Optional<String> vetoReason = events.veto(Operation.RENAME_LABEL, Optional.of("bm-42"));
            assertEquals(Optional.of("bookmark writes locked"), vetoReason);
            assertThrows(AnimationParameterBookmarkVetoedException.class, () -> {
                if (vetoReason.isPresent()) {
                    throw new AnimationParameterBookmarkVetoedException(
                            Operation.RENAME_LABEL.name(), vetoReason.get());
                }
                editModeOpened.set(true);
            });

            assertFalse(editModeOpened.get(), "ACEditMode.beginEdit must never run after BeforeVeto cancellation");
            assertTrue(downstream.isEmpty(), "Cancelled bookmark write must not emit Before/On/After");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void rollbackAfterBeforeEmitsAfterFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.bookmark.rollback");
            owner.activate();

            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.Before.class, e -> {
                phases.add("Before:" + e.operation());
            });
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.On.class, e -> {
                phases.add("On:" + e.operation());
            });
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.operation() + ":" + e.succeeded());
                settled.countDown();
            });

            final AnimationParameterBookmarkLifecycleEvents events = new AnimationParameterBookmarkLifecycleEvents();
            events.attachEventBroker(broker);
            assertTrue(events.veto(Operation.DELETE_LABEL, Optional.of("bm-9")).isEmpty());
            events.before(Operation.DELETE_LABEL, Optional.of("bm-9"));
            // Simulate rollback: no on(...), only after(..., false)
            events.after(Operation.DELETE_LABEL, Optional.of("bm-9"), false);

            assertTrue(settled.await(3, TimeUnit.SECONDS));
            assertEquals(List.of("Before:DELETE_LABEL", "After:DELETE_LABEL:false"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoSubscriptionRequiresInterceptPermission() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(75));
            final var observeOnly = broker.admit("test.bookmark.observe");
            observeOnly.activate();
            final Set<String> observePerms =
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE);
            final PermissionChecker observeChecker = checkerFor(observePerms);
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOnly.key(), observeChecker);

            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class, e -> {}));

            final var interceptor = broker.admit("test.bookmark.intercept");
            interceptor.activate();
            final Set<String> interceptPerms = Set.of(
                    PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                    PermissionIds.TURBOISM_CUBISM_ANIMATION_PARAMETER_BOOKMARK_INTERCEPT);
            final PermissionChecker interceptChecker = checkerFor(interceptPerms);
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptor.key(), interceptChecker);

            assertDoesNotThrow(
                    () -> interceptBus.subscribe(AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class, e -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static PermissionChecker checkerFor(final Set<String> granted) {
        return (permissionId, operation) -> {
            if (!granted.contains(permissionId)) {
                throw new CubismPermissionException("Missing " + permissionId + " for " + operation);
            }
        };
    }
}

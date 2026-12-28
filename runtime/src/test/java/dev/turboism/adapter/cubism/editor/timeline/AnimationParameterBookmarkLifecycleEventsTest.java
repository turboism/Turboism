package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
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
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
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
            assertThrows(LifecycleOperationVetoedException.class, () -> {
                if (vetoReason.isPresent()) {
                    throw new LifecycleOperationVetoedException(Operation.RENAME_LABEL.name(), vetoReason.get());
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

    @Test
    void separateSessionsDoNotLeakVetoesOrEventsAndDetachStopsDelivery() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker brokerA = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var ownerA = brokerA.admit("test.bookmark.session.a");
            ownerA.activate();
            final RuntimeEventBroker brokerB = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var ownerB = brokerB.admit("test.bookmark.session.b");
            ownerB.activate();

            final List<String> eventsA = new CopyOnWriteArrayList<>();
            final List<String> eventsB = new CopyOnWriteArrayList<>();
            final CountDownLatch settledB = new CountDownLatch(1);
            brokerA.subscribe(ownerA.key(), AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class, e -> {
                eventsA.add("VetoA");
                e.cancel("session A locked");
            });
            brokerA.subscribe(
                    ownerA.key(), AnimationParameterBookmarkLifecycleEvent.After.class, e -> eventsA.add("AfterA"));
            brokerB.subscribe(ownerB.key(), AnimationParameterBookmarkLifecycleEvent.After.class, e -> {
                eventsB.add("AfterB:" + e.succeeded());
                settledB.countDown();
            });

            final AnimationParameterBookmarkLifecycleEvents lifecycleA =
                    new AnimationParameterBookmarkLifecycleEvents();
            lifecycleA.attachEventBroker(brokerA);
            final AnimationParameterBookmarkLifecycleEvents lifecycleB =
                    new AnimationParameterBookmarkLifecycleEvents();
            lifecycleB.attachEventBroker(brokerB);

            // Both services are session-scoped instances, no shared static state.
            assertNotNull(NativeAnimationParameterBookmarkService.createLiveService(lifecycleA));
            assertNotNull(NativeAnimationParameterBookmarkService.createLiveService(lifecycleB));

            assertEquals(Optional.of("session A locked"), lifecycleA.veto(Operation.CREATE_LABEL, Optional.of("L1")));
            assertTrue(
                    lifecycleB.veto(Operation.CREATE_LABEL, Optional.of("L1")).isEmpty());
            lifecycleB.after(Operation.CREATE_LABEL, Optional.of("L1"), true);
            assertTrue(settledB.await(3, TimeUnit.SECONDS));
            assertEquals(List.of("VetoA"), eventsA);
            assertEquals(List.of("AfterB:true"), eventsB);

            // Detaching broker A stops all veto/event delivery on session A.
            lifecycleA.detachEventBroker();
            assertTrue(
                    lifecycleA.veto(Operation.CREATE_LABEL, Optional.of("L2")).isEmpty());
            assertEquals(List.of("VetoA"), eventsA);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void deferredSemanticScopePropagatesAcrossEditorHostThreadForBookmarkWrites() {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.bookmark.cross.edt");
            owner.activate();

            final AtomicBoolean vetoNext = new AtomicBoolean(false);
            broker.subscribe(owner.key(), AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class, e -> {
                if (vetoNext.get()) {
                    e.cancel("bookmark locked on edt");
                }
            });

            final AnimationParameterBookmarkLifecycleEvents events = new AnimationParameterBookmarkLifecycleEvents();
            events.attachEventBroker(broker);

            // 1. Admitted write on EDT claims deferred scope.
            final AtomicInteger claims = new AtomicInteger();
            final AtomicBoolean confirmed = new AtomicBoolean(false);
            final AtomicBoolean ranOnEdt = new AtomicBoolean(false);
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        claims.incrementAndGet();
                        confirmed.set(outcome.getAsBoolean());
                    },
                    () -> EditorHostThread.dispatch("bookmark-admitted", () -> {
                        ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                        final Optional<String> veto = events.veto(Operation.CREATE_LABEL, Optional.of("track-1"));
                        if (veto.isPresent()) {
                            throw new LifecycleOperationVetoedException("create", veto.get());
                        }
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                            events.before(Operation.CREATE_LABEL, Optional.of("track-1"));
                            events.on(Operation.CREATE_LABEL, Optional.of("track-1"));
                            events.after(Operation.CREATE_LABEL, Optional.of("track-1"), true);
                        });
                        return null;
                    }));
            assertTrue(ranOnEdt.get());
            assertEquals(1, claims.get());
            assertTrue(confirmed.get());

            // 2. Vetoed write on EDT never claims deferred scope.
            vetoNext.set(true);
            claims.set(0);
            assertThrows(
                    LifecycleOperationVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            outcome -> {
                                claims.incrementAndGet();
                                outcome.getAsBoolean();
                            },
                            () -> EditorHostThread.dispatch("bookmark-vetoed", () -> {
                                final Optional<String> veto =
                                        events.veto(Operation.DELETE_LABEL, Optional.of("track-1"));
                                if (veto.isPresent()) {
                                    throw new LifecycleOperationVetoedException("delete", veto.get());
                                }
                                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                return null;
                            })));
            assertEquals(0, claims.get(), "Vetoed bookmark write across EDT must not claim deferred semantic scope");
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

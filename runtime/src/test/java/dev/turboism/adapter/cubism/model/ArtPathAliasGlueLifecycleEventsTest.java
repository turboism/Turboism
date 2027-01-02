package dev.turboism.adapter.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/**
 * Verifies four-phase lifecycle ordering, {@code BeforeVeto} cancellation, deferred semantic
 * lifecycle integration, failure reporting, reentrancy guards, high-frequency keyform fast paths,
 * and post-hoc observation for {@link ArtPathLifecycleEvents}, {@link AliasLifecycleEvents}, and
 * {@link GlueLifecycleEvents}.
 */
final class ArtPathAliasGlueLifecycleEventsTest {

    @Test
    void artPathFourPhaseOrderWithDeferredSemanticLifecycle() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ArtPathLifecycleEvents events = new ArtPathLifecycleEvents();
            events.attachEventBroker(broker);

            final List<String> trace = new CopyOnWriteArrayList<>();
            final CountDownLatch asyncDone = new CountDownLatch(2);
            final RuntimeEventBroker.Owner owner = broker.admit("artpath-order-test");
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.BeforeVeto.class, e -> {
                trace.add("before-veto:" + e.operation() + ":" + e.brushGuid().orElse(""));
            });
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.Before.class, e -> {
                trace.add("before:" + e.operation() + ":" + e.brushGuid().orElse(""));
            });
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.On.class, e -> {
                trace.add("on:" + e.operation() + ":" + e.brushGuid().orElse(""));
                asyncDone.countDown();
            });
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.After.class, e -> {
                trace.add("after:" + e.operation() + ":" + e.brushGuid().orElse("") + ":" + e.succeeded());
                asyncDone.countDown();
            });
            owner.activate();

            final String createdGuid = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    new RecordingSemanticRunner(trace),
                    () -> ArtPathLifecycleEvents.runGuarded(
                            events,
                            ArtPathLifecycleEvent.Operation.CREATE_BRUSH,
                            Optional.empty(),
                            Optional.empty(),
                            () -> {
                                trace.add("mutate");
                                return "brush-42";
                            },
                            guid -> guid != null && !guid.isBlank(),
                            Optional::of));

            assertEquals("brush-42", createdGuid);
            assertTrue(asyncDone.await(5, TimeUnit.SECONDS), "expected On and After; got " + trace);
            // Synchronous phase ordering: BeforeVeto -> semantic-before -> Before -> mutate -> semantic-after
            final int idxVeto = trace.indexOf("before-veto:CREATE_BRUSH:");
            final int idxSemBefore = trace.indexOf("semantic-before");
            final int idxBefore = trace.indexOf("before:CREATE_BRUSH:");
            final int idxMutate = trace.indexOf("mutate");
            final int idxSemAfter = trace.indexOf("semantic-after:true");
            assertTrue(idxVeto >= 0 && idxVeto < idxSemBefore, "BeforeVeto must precede semantic-before: " + trace);
            assertTrue(idxSemBefore < idxBefore, "semantic-before must precede domain Before: " + trace);
            assertTrue(idxBefore < idxMutate, "domain Before must precede mutation: " + trace);
            assertTrue(idxMutate < idxSemAfter, "mutation must precede semantic-after: " + trace);
            assertTrue(trace.contains("on:CREATE_BRUSH:brush-42"), "expected resolved brushGuid on On: " + trace);
            assertTrue(
                    trace.contains("after:CREATE_BRUSH:brush-42:true"),
                    "expected resolved brushGuid on After: " + trace);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoCancellationShortCircuitsMutationAndSemanticLifecycleAcrossAllThreeFamilies() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ArtPathLifecycleEvents artPathEvents = new ArtPathLifecycleEvents();
            final AliasLifecycleEvents aliasEvents = new AliasLifecycleEvents();
            final GlueLifecycleEvents glueEvents = new GlueLifecycleEvents();
            artPathEvents.attachEventBroker(broker);
            aliasEvents.attachEventBroker(broker);
            glueEvents.attachEventBroker(broker);

            final List<String> trace = new CopyOnWriteArrayList<>();
            final AtomicBoolean mutated = new AtomicBoolean();
            final RuntimeEventBroker.Owner owner = broker.admit("veto-short-circuit-test");
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.BeforeVeto.class, e -> e.cancel("artpath-blocked"));
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.Before.class, e -> trace.add("artpath-before"));
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.On.class, e -> trace.add("artpath-on"));
            broker.subscribe(owner.key(), ArtPathLifecycleEvent.After.class, e -> trace.add("artpath-after"));

            broker.subscribe(owner.key(), AliasLifecycleEvent.BeforeVeto.class, e -> e.cancel("alias-blocked"));
            broker.subscribe(owner.key(), AliasLifecycleEvent.Before.class, e -> trace.add("alias-before"));
            broker.subscribe(owner.key(), AliasLifecycleEvent.On.class, e -> trace.add("alias-on"));
            broker.subscribe(owner.key(), AliasLifecycleEvent.After.class, e -> trace.add("alias-after"));

            broker.subscribe(owner.key(), GlueLifecycleEvent.BeforeVeto.class, e -> e.cancel("glue-blocked"));
            broker.subscribe(owner.key(), GlueLifecycleEvent.Before.class, e -> trace.add("glue-before"));
            broker.subscribe(owner.key(), GlueLifecycleEvent.On.class, e -> trace.add("glue-on"));
            broker.subscribe(owner.key(), GlueLifecycleEvent.After.class, e -> trace.add("glue-after"));
            owner.activate();

            final IllegalStateException artPathEx = assertThrows(
                    IllegalStateException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            new RecordingSemanticRunner(trace), () -> {
                                ArtPathLifecycleEvents.runGuarded(
                                        artPathEvents,
                                        ArtPathLifecycleEvent.Operation.SET_OPACITY,
                                        Optional.of(new ArtPathId("ArtPath1")),
                                        Optional.empty(),
                                        () -> mutated.set(true));
                                return null;
                            }));
            assertTrue(artPathEx.getMessage().contains("artpath-blocked"));

            final IllegalStateException aliasEx = assertThrows(
                    IllegalStateException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            new RecordingSemanticRunner(trace), () -> {
                                AliasLifecycleEvents.runGuarded(
                                        aliasEvents,
                                        AliasLifecycleEvent.Operation.SET_VISIBLE,
                                        Optional.of(new AliasId("Alias1")),
                                        () -> mutated.set(true));
                                return null;
                            }));
            assertTrue(aliasEx.getMessage().contains("alias-blocked"));

            final IllegalStateException glueEx = assertThrows(
                    IllegalStateException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            new RecordingSemanticRunner(trace), () -> {
                                GlueLifecycleEvents.runGuarded(
                                        glueEvents,
                                        GlueLifecycleEvent.Operation.SET_INTENSITY,
                                        Optional.of(new GlueId("Glue1")),
                                        () -> mutated.set(true));
                                return null;
                            }));
            assertTrue(glueEx.getMessage().contains("glue-blocked"));

            assertFalse(mutated.get(), "vetoed operations must never execute mutations");
            assertEquals(List.of(), trace, "vetoed operations must not emit Before, On, After, or semantic events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void runtimeFailureAfterBeforeEmitsAfterFailureWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final AliasLifecycleEvents aliasEvents = new AliasLifecycleEvents();
            aliasEvents.attachEventBroker(broker);

            final List<String> trace = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);
            final RuntimeEventBroker.Owner owner = broker.admit("failure-test");
            broker.subscribe(owner.key(), AliasLifecycleEvent.Before.class, e -> trace.add("before"));
            broker.subscribe(owner.key(), AliasLifecycleEvent.On.class, e -> trace.add("on"));
            broker.subscribe(owner.key(), AliasLifecycleEvent.After.class, e -> {
                trace.add("after:" + e.succeeded() + ":" + e.resultSummary().orElse(""));
                afterLatch.countDown();
            });
            owner.activate();

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AliasLifecycleEvents.runGuarded(
                            aliasEvents,
                            AliasLifecycleEvent.Operation.SET_OPACITY,
                            Optional.of(new AliasId("Alias1")),
                            () -> {
                                throw new IllegalArgumentException("invalid opacity");
                            }));

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "expected After(succeeded=false); got " + trace);
            assertEquals(List.of("before", "after:false:invalid opacity"), trace);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void reentrancyGuardSuppressesNestedEmissions() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final GlueLifecycleEvents glueEvents = new GlueLifecycleEvents();
            glueEvents.attachEventBroker(broker);

            final List<String> operations = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);
            final RuntimeEventBroker.Owner owner = broker.admit("reentrancy-test");
            broker.subscribe(
                    owner.key(), GlueLifecycleEvent.Before.class, e -> operations.add("before:" + e.operation()));
            broker.subscribe(owner.key(), GlueLifecycleEvent.After.class, e -> {
                operations.add("after:" + e.operation());
                afterLatch.countDown();
            });
            owner.activate();

            GlueLifecycleEvents.runGuarded(
                    glueEvents,
                    GlueLifecycleEvent.Operation.SET_ORDINARY_KEYFORM_VALUES,
                    Optional.of(new GlueId("Glue1")),
                    () -> GlueLifecycleEvents.runGuarded(
                            glueEvents,
                            GlueLifecycleEvent.Operation.SET_INTENSITY,
                            Optional.of(new GlueId("Glue1")),
                            () -> {}));

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    List.of("before:SET_ORDINARY_KEYFORM_VALUES", "after:SET_ORDINARY_KEYFORM_VALUES"), operations);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void keyformFastPathSkipsDomainAllocationWhenNoObserversWhileEnteringDeferredSemanticScope() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ArtPathLifecycleEvents artPathEvents = new ArtPathLifecycleEvents();
            final AliasLifecycleEvents aliasEvents = new AliasLifecycleEvents();
            final GlueLifecycleEvents glueEvents = new GlueLifecycleEvents();
            artPathEvents.attachEventBroker(broker);
            aliasEvents.attachEventBroker(broker);
            glueEvents.attachEventBroker(broker);

            assertFalse(artPathEvents.hasAnyObserver());
            assertFalse(aliasEvents.hasAnyObserver());
            assertFalse(glueEvents.hasAnyObserver());

            final AtomicInteger idLookups = new AtomicInteger();
            final List<String> trace = new ArrayList<>();

            DeferredSemanticLifecycleScope.withDeferredSemantic(new RecordingSemanticRunner(trace), () -> {
                ArtPathLifecycleEvents.runGuardedKeyform(
                        artPathEvents,
                        ArtPathLifecycleEvent.Operation.SET_ORDINARY_KEYFORM_VALUES,
                        () -> {
                            idLookups.incrementAndGet();
                            return Optional.of(new ArtPathId("ArtPath1"));
                        },
                        () -> trace.add("artpath-keyform"));
                return null;
            });

            DeferredSemanticLifecycleScope.withDeferredSemantic(new RecordingSemanticRunner(trace), () -> {
                AliasLifecycleEvents.runGuardedKeyform(
                        aliasEvents,
                        AliasLifecycleEvent.Operation.SET_ORDINARY_KEYFORM_VALUES,
                        () -> {
                            idLookups.incrementAndGet();
                            return Optional.of(new AliasId("Alias1"));
                        },
                        () -> trace.add("alias-keyform"));
                return null;
            });

            DeferredSemanticLifecycleScope.withDeferredSemantic(new RecordingSemanticRunner(trace), () -> {
                GlueLifecycleEvents.runGuardedKeyform(
                        glueEvents,
                        GlueLifecycleEvent.Operation.SET_ORDINARY_KEYFORM_VALUES,
                        () -> {
                            idLookups.incrementAndGet();
                            return Optional.of(new GlueId("Glue1"));
                        },
                        () -> trace.add("glue-keyform"));
                return null;
            });

            assertEquals(0, idLookups.get(), "fast path must not even evaluate subject ID supplier without observers");
            assertEquals(
                    List.of(
                            "semantic-before",
                            "artpath-keyform",
                            "semantic-after:true",
                            "semantic-before",
                            "alias-keyform",
                            "semantic-after:true",
                            "semantic-before",
                            "glue-keyform",
                            "semantic-after:true"),
                    trace);
        } finally {
            scheduler.shutdown();
        }
    }

    private static final class RecordingSemanticRunner implements DeferredSemanticLifecycleScope.ConfirmedRunner {
        private final List<String> trace;

        private RecordingSemanticRunner(final List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void run(final BooleanSupplier admittedOutcome) {
            trace.add("semantic-before");
            boolean succeeded = false;
            try {
                succeeded = admittedOutcome.getAsBoolean();
            } finally {
                trace.add("semantic-after:" + succeeded);
            }
        }
    }
}

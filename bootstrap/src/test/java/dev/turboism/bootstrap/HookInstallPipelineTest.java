package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline;
import dev.turboism.bootstrap.pipeline.HookInstallPipeline;
import dev.turboism.bootstrap.pipeline.HookRegistry;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.DeferredWeave;
import dev.turboism.bootstrap.weave.HookInstallCostProbe;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.bootstrap.weave.WeaveRetransform;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Pins the hook phase schedule: binding, declaration-ordered weaving, batch-retransform eligibility,
 * deferred post-weave callbacks, and per-hook containment.
 *
 * <p>The retransformation gateway is a fake, so every path runs without a real
 * {@link Instrumentation}.</p>
 */
class HookInstallPipelineTest {

    private static final HookContributor.Phase PHASE = HookContributor.Phase.HOST_RESOLVED;

    private final List<String> events = new ArrayList<>();
    private final HookRegistry registry = new HookRegistry();

    /** Target stand-in: the fake gateway never hands these classes to a JVM. */
    private static final class FirstTarget {}

    /** Second target stand-in, so a batch covers more than one hook. */
    private static final class SecondTarget {}

    /** Unmodifiable target stand-in, skipped during pre-capture. */
    private static final class UnmodifiableTarget {}

    @Test
    void deferredHooksWeaveInDeclarationOrderUnderOneBatchedRetransformation() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final HookContributor inline = FakeContributor.inline("inline", events);
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, inline, second), PHASE, environment());

        assertEquals(List.of(first, inline, second), installed);
        assertEquals(List.of("gateway", "prepare:a", "prepare:b", "retransform", "finish:a", "finish:b"), events);
        assertEquals(List.of(List.of(FirstTarget.class, SecondTarget.class)), retransform.batched());
    }

    @Test
    void phaseWithoutASharedGatewayWeavesEveryHookOnItsOwnInDeclarationOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, false, false);
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertEquals(List.of("gateway", "weave:a", "weave:b"), events);
        assertTrue(retransform.batched().isEmpty(), "a refused gateway must see no retransformation");
    }

    @Test
    void failedBatchedRetransformationRollsBackAndReplaysEveryHookAlone() {
        final FakeRetransform retransform = new FakeRetransform(events, true, true);
        final List<String> warnings = new ArrayList<>();
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed =
                pipeline(retransform, warnings::add).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertEquals(
                List.of("gateway", "prepare:a", "prepare:b", "rollback:b", "rollback:a", "weave:a", "weave:b"), events);
        assertEquals(
                List.of("Turboism batched retransform fell back to per-hook weaving: IllegalStateException"), warnings);
    }

    @Test
    void deferredPostWeaveLoggingRunsAfterTheWeaveThatPopulatesItsTargets() {
        final FakeWeave woven = new FakeWeave(events, "a", false, FirstTarget.class);
        final FakeWeave sibling = new FakeWeave(events, "b", false, SecondTarget.class);
        final HookContributor first = FakeContributor.deferred("first", events, List.of(woven::logAfterWeave), woven);
        final HookContributor second =
                FakeContributor.deferred("second", events, List.of(sibling::logAfterWeave), sibling);

        pipeline(new FakeRetransform(events, true, false)).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(
                List.of(
                        "gateway",
                        "prepare:a",
                        "prepare:b",
                        "retransform",
                        "finish:a",
                        "log:a:after-weave",
                        "finish:b",
                        "log:b:after-weave"),
                events);
    }

    @Test
    void failedInstallWithdrawsOnlyThatHookAndNeverEnrollsIt() {
        final HookContributor rejected = FakeContributor.rejectingInstall("rejected", events);
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed = pipeline(new FakeRetransform(events, true, false))
                .installPhase(List.of(rejected, first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertFalse(registry.contains(rejected.id()), "a failed install must not enroll a handle");
        assertTrue(registry.contains(first.id()));
        assertTrue(registry.contains(second.id()));
    }

    @Test
    void failedWeaveProofWithdrawsOnlyThatHookAndKeepsItsSiblingWoven() {
        final HookContributor failing =
                FakeContributor.deferring("failing", events, new FakeWeave(events, "bad", true, FirstTarget.class));
        final HookContributor healthy =
                FakeContributor.deferring("healthy", events, new FakeWeave(events, "good", false, SecondTarget.class));

        final List<HookContributor> installed = pipeline(new FakeRetransform(events, true, false))
                .installPhase(List.of(failing, healthy), PHASE, environment());

        assertEquals(List.of(healthy), installed);
        assertEquals(
                List.of(
                        "gateway",
                        "prepare:bad",
                        "prepare:good",
                        "retransform",
                        "finish:bad",
                        "close:failing",
                        "finish:good"),
                events);
        assertFalse(registry.contains(failing.id()), "a failed weave proof must close its handle");
        assertTrue(registry.contains(healthy.id()));
    }

    @Test
    void runtimeStartedSerialContributorsBatchIntoOneRetransformationInManifestOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final HookContributor first = FakeContributor.serialForPhase(
                "first",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(() -> events.add("log:a")),
                new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor inline =
                FakeContributor.serialForPhase("inline", HookContributor.Phase.RUNTIME_STARTED, events, List.of());
        final HookContributor second = FakeContributor.serialForPhase(
                "second",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(() -> events.add("log:b")),
                new FakeWeave(events, "b", false, FirstTarget.class, SecondTarget.class));

        final List<HookContributor> installed = pipeline(retransform)
                .installPhase(List.of(first, inline, second), HookContributor.Phase.RUNTIME_STARTED, environment());

        assertEquals(List.of(first, inline, second), installed);
        assertEquals(
                List.of("gateway", "prepare:a", "prepare:b", "retransform", "finish:a", "log:a", "finish:b", "log:b"),
                events);
        assertEquals(
                List.of(List.of(FirstTarget.class, SecondTarget.class)),
                retransform.batched(),
                "shared targets across RUNTIME_STARTED contributors must be deduplicated into one batch");
    }

    @Test
    void runtimeStartedBatchFailureRollsBackAndReplaysEachHookIndividually() {
        final FakeRetransform retransform = new FakeRetransform(events, true, true);
        final List<String> warnings = new ArrayList<>();
        final HookContributor first = FakeContributor.serialForPhase(
                "first",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(),
                new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second = FakeContributor.serialForPhase(
                "second",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(),
                new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed = pipeline(retransform, warnings::add)
                .installPhase(List.of(first, second), HookContributor.Phase.RUNTIME_STARTED, environment());

        assertEquals(List.of(first, second), installed);
        assertEquals(
                List.of("gateway", "prepare:a", "prepare:b", "rollback:b", "rollback:a", "weave:a", "weave:b"), events);
        assertEquals(
                List.of("Turboism batched retransform fell back to per-hook weaving: IllegalStateException"), warnings);
    }

    @Test
    void directRetransformDuringDeferredBindIsRejectedWhileHealthySiblingStillWeaves() {
        final List<List<Class<?>>> retransformCalls = java.util.Collections.synchronizedList(new ArrayList<>());
        final Instrumentation base = recordingInstrumentation(retransformCalls);
        final HookEnvironment env =
                HookEnvironment.builder().instrumentation(base).build();

        final HookContributor offending = new HookContributor() {
            @Override
            public String id() {
                return "OFFENDING_DIRECT_RETRANSFORM";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) throws Exception {
                environment.instrumentation().retransformClasses(FirstTarget.class);
                return () -> {};
            }
        };

        final HookContributor healthy = new HookContributor() {
            @Override
            public String id() {
                return "HEALTHY_DEFERRED";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                WeaveDeferral.defer(new DeferredWeave() {
                    @Override
                    public Instrumentation instrumentation() {
                        return environment.instrumentation();
                    }

                    @Override
                    public List<Class<?>> prepareAndRegister() {
                        events.add("prepare:healthy");
                        return List.of(SecondTarget.class);
                    }

                    @Override
                    public void finishAfterRetransform() {
                        events.add("finish:healthy");
                    }

                    @Override
                    public void weave() throws Exception {
                        events.add("weave:healthy");
                        environment.instrumentation().retransformClasses(SecondTarget.class);
                    }

                    @Override
                    public void resetAfterBatchRollback() {}
                });
                return () -> {};
            }
        };

        final List<HookContributor> installed =
                pipeline(WeaveRetransform.instrumentation()).installPhase(List.of(offending, healthy), PHASE, env);

        assertEquals(List.of(healthy), installed);
        assertFalse(registry.contains(offending.id()), "offending contributor must not be enrolled");
        assertTrue(registry.contains(healthy.id()), "healthy sibling must still install");
        assertEquals(List.of(List.of(SecondTarget.class)), retransformCalls);
    }

    @Test
    void instrumentationGatewayUnwrapsPerHookReportingWrappersOverSameBase() throws Exception {
        final List<List<Class<?>>> retransformCalls = new ArrayList<>();
        final Instrumentation base = recordingInstrumentation(retransformCalls);
        final Instrumentation hookA = HookInstrumentation.wrap(base, "HOOK_A");
        final Instrumentation hookB = HookInstrumentation.wrap(base, "HOOK_B");

        final DeferredWeave weaveA = new FakeWeave(events, "a", false, hookA, FirstTarget.class);
        final DeferredWeave weaveB = new FakeWeave(events, "b", false, hookB, SecondTarget.class);

        final Optional<WeaveRetransform.Gateway> gateway =
                WeaveRetransform.instrumentation().gatewayFor(List.of(weaveA, weaveB));
        assertTrue(gateway.isPresent(), "wrappers over the same base Instrumentation must share a gateway");
        gateway.orElseThrow().retransform(List.of(FirstTarget.class, SecondTarget.class));
        assertEquals(List.of(List.of(FirstTarget.class, SecondTarget.class)), retransformCalls);
    }

    @Test
    void hostResolvedPrecaptureSharesOneRetransformAndSkipsUnmodifiableClasses() {
        final List<List<Class<?>>> retransformCalls = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<String> infoLogs = java.util.Collections.synchronizedList(new ArrayList<>());
        final Instrumentation base = capturingInstrumentation(retransformCalls, UnmodifiableTarget.class);
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(System.nanoTime());
        final HookEnvironment env = HookEnvironment.builder()
                .instrumentation(base)
                .startupTimeline(timeline)
                .build();

        final HookContributor first = new HookContributor() {
            @Override
            public String id() {
                return "PRECAPTURE_FIRST";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
                return List.of(FirstTarget.class, SecondTarget.class, UnmodifiableTarget.class);
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) throws Exception {
                VerifiedHookInstallerSupport.captureLoadedBytes(
                        environment.instrumentation(),
                        List.of(FirstTarget.class, SecondTarget.class),
                        "unmodifiable",
                        "absent",
                        null);
                return () -> {};
            }
        };

        final HookContributor second = new HookContributor() {
            @Override
            public String id() {
                return "PRECAPTURE_SECOND";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
                return List.of(SecondTarget.class);
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) throws Exception {
                VerifiedHookInstallerSupport.captureLoadedBytes(
                        environment.instrumentation(), SecondTarget.class, "unmodifiable", "absent");
                return () -> {};
            }
        };

        final List<HookContributor> installed = pipeline(WeaveRetransform.instrumentation(), infoLogs::add, msg -> {})
                .installPhase(List.of(first, second), PHASE, env);

        assertEquals(List.of(first, second), installed);
        assertEquals(
                List.of(List.of(FirstTarget.class, SecondTarget.class)),
                retransformCalls,
                "shared pre-capture must deduplicate across contributors, skip unmodifiable classes, and warm cache");
        assertTrue(
                infoLogs.stream()
                        .anyMatch(line -> line.contains("hook phase HOST_RESOLVED completed:")
                                && line.contains("loadedCaptures=1")
                                && line.contains("loadedCaptureMs=")
                                && line.contains("batchRetransforms=0")),
                "phase completion log must report loadedCaptures, loadedCaptureMs, and batchRetransforms: " + infoLogs);
        final PerformanceProbeStartupTimeline.HookPhaseMetrics recorded =
                timeline.snapshot().hookPhases().get("HOST_RESOLVED");
        assertTrue(recorded != null, "startup timeline must record HOST_RESOLVED metrics");
        assertEquals(1L, recorded.loadedCaptures());
        assertEquals(0L, recorded.batchRetransforms());
    }

    @Test
    void runtimeStartedConcurrentDeferredContributorsPreserveManifestOrderAndRecordMetrics() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final List<String> infoLogs = java.util.Collections.synchronizedList(new ArrayList<>());
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(System.nanoTime());
        final HookEnvironment env =
                HookEnvironment.builder().startupTimeline(timeline).build();
        final HookContributor first = FakeContributor.deferredForPhase(
                "first",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(() -> events.add("log:a")),
                new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second = FakeContributor.deferredForPhase(
                "second",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(() -> events.add("log:b")),
                new FakeWeave(events, "b", false, FirstTarget.class, SecondTarget.class));

        final List<HookContributor> installed = pipeline(retransform, infoLogs::add, msg -> {})
                .installPhase(List.of(first, second), HookContributor.Phase.RUNTIME_STARTED, env);

        assertEquals(List.of(first, second), installed);
        assertEquals(
                List.of("gateway", "prepare:a", "prepare:b", "retransform", "finish:a", "log:a", "finish:b", "log:b"),
                events);
        assertEquals(List.of(List.of(FirstTarget.class, SecondTarget.class)), retransform.batched());
        assertTrue(
                infoLogs.stream()
                        .anyMatch(line -> line.contains("hook phase RUNTIME_STARTED completed:")
                                && line.contains("loadedCaptures=0")
                                && line.contains("batchRetransforms=1")),
                "RUNTIME_STARTED phase completion log must report batchRetransforms=1: " + infoLogs);
        final PerformanceProbeStartupTimeline.HookPhaseMetrics recorded =
                timeline.snapshot().hookPhases().get("RUNTIME_STARTED");
        assertTrue(recorded != null, "startup timeline must record RUNTIME_STARTED metrics");
        assertEquals(0L, recorded.loadedCaptures());
        assertEquals(1L, recorded.batchRetransforms());
    }

    @Test
    void runtimeStartedConcurrentDeferredBatchFailureRollsBackAndReplaysIndividually() {
        final FakeRetransform retransform = new FakeRetransform(events, true, true);
        final List<String> warnings = new ArrayList<>();
        final HookContributor first = FakeContributor.deferredForPhase(
                "first",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(),
                new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second = FakeContributor.deferredForPhase(
                "second",
                HookContributor.Phase.RUNTIME_STARTED,
                events,
                List.of(),
                new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed = pipeline(retransform, warnings::add)
                .installPhase(List.of(first, second), HookContributor.Phase.RUNTIME_STARTED, environment());

        assertEquals(List.of(first, second), installed);
        assertEquals(
                List.of("gateway", "prepare:a", "prepare:b", "rollback:b", "rollback:a", "weave:a", "weave:b"), events);
        assertEquals(
                List.of("Turboism batched retransform fell back to per-hook weaving: IllegalStateException"), warnings);
    }

    @Test
    void runtimeStartedDirectRetransformDuringDeferredBindIsRejectedWhileHealthySiblingStillWeaves() {
        final List<List<Class<?>>> retransformCalls = java.util.Collections.synchronizedList(new ArrayList<>());
        final Instrumentation base = recordingInstrumentation(retransformCalls);
        final HookEnvironment env =
                HookEnvironment.builder().instrumentation(base).build();

        final HookContributor offending = new HookContributor() {
            @Override
            public String id() {
                return "RUNTIME_OFFENDING_DIRECT_RETRANSFORM";
            }

            @Override
            public Phase phase() {
                return Phase.RUNTIME_STARTED;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) throws Exception {
                environment.instrumentation().retransformClasses(FirstTarget.class);
                return () -> {};
            }
        };

        final HookContributor healthy = new HookContributor() {
            @Override
            public String id() {
                return "RUNTIME_HEALTHY_DEFERRED";
            }

            @Override
            public Phase phase() {
                return Phase.RUNTIME_STARTED;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                WeaveDeferral.defer(new DeferredWeave() {
                    @Override
                    public Instrumentation instrumentation() {
                        return environment.instrumentation();
                    }

                    @Override
                    public List<Class<?>> prepareAndRegister() {
                        return List.of(SecondTarget.class);
                    }

                    @Override
                    public void finishAfterRetransform() {}

                    @Override
                    public void weave() throws Exception {
                        environment.instrumentation().retransformClasses(SecondTarget.class);
                    }

                    @Override
                    public void resetAfterBatchRollback() {}
                });
                return () -> {};
            }
        };

        final List<HookContributor> installed = pipeline(WeaveRetransform.instrumentation())
                .installPhase(List.of(offending, healthy), HookContributor.Phase.RUNTIME_STARTED, env);

        assertEquals(List.of(healthy), installed);
        assertFalse(registry.contains(offending.id()));
        assertTrue(registry.contains(healthy.id()));
        assertEquals(List.of(List.of(SecondTarget.class)), retransformCalls);
    }

    @Test
    void parallelReadOnlyPrepareRunsConcurrentlyWhileRegistrationPreservesDeclarationOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final java.util.concurrent.CountDownLatch bothPreparing = new java.util.concurrent.CountDownLatch(2);
        final java.util.concurrent.atomic.AtomicBoolean sawConcurrentOverlap =
                new java.util.concurrent.atomic.AtomicBoolean();
        final List<String> prepareThreads = java.util.Collections.synchronizedList(new ArrayList<>());

        final DeferredWeave parallelA = new ParallelFakeWeave(events, "a", FirstTarget.class, () -> {
            prepareThreads.add(Thread.currentThread().getName());
            bothPreparing.countDown();
            if (bothPreparing.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                sawConcurrentOverlap.set(true);
            }
        });
        final DeferredWeave serialMid = new FakeWeave(events, "mid", false, SecondTarget.class);
        final DeferredWeave parallelB = new ParallelFakeWeave(events, "b", SecondTarget.class, () -> {
            prepareThreads.add(Thread.currentThread().getName());
            bothPreparing.countDown();
            if (bothPreparing.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                sawConcurrentOverlap.set(true);
            }
        });

        final HookContributor first = FakeContributor.deferring("first", events, parallelA);
        final HookContributor middle = FakeContributor.deferring("middle", events, serialMid);
        final HookContributor third = FakeContributor.deferring("third", events, parallelB);

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, middle, third), PHASE, environment());

        assertEquals(List.of(first, middle, third), installed);
        assertTrue(sawConcurrentOverlap.get(), "eligible weaves must run prepareReadOnly concurrently");
        assertEquals(2, prepareThreads.size());
        assertTrue(
                prepareThreads.stream().allMatch(name -> name.startsWith("turboism-hook-phase")),
                "parallel read-only prepare must run on the shared phase pool: " + prepareThreads);
        assertEquals(
                List.of(
                        "gateway",
                        "prepare:a",
                        "prepare:mid",
                        "prepare:b",
                        "retransform",
                        "finish:a",
                        "finish:mid",
                        "finish:b"),
                events,
                "serial registration and finish must preserve exact manifest declaration order");
    }

    @Test
    void parallelReadOnlyPrepareFailureIsIsolatedAndPreservesHealthySiblingsInOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final DeferredWeave failingA = new ParallelFakeWeave(events, "bad", FirstTarget.class, () -> {
            throw new IllegalStateException("injected parallel prepare failure");
        });
        final DeferredWeave healthyB = new ParallelFakeWeave(events, "good", SecondTarget.class, () -> {});

        final HookContributor first = FakeContributor.deferring("failing", events, failingA);
        final HookContributor second = FakeContributor.deferring("healthy", events, healthyB);

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(second), installed);
        assertFalse(registry.contains(first.id()), "failing hook must be closed and removed from registry");
        assertTrue(registry.contains(second.id()), "healthy sibling must remain installed");
        assertEquals(
                List.of("gateway", "close:failing", "prepare:good", "retransform", "finish:good"),
                events,
                "parallel prepare failure must be handled in declaration order without affecting siblings");
    }

    @Test
    void parallelReadOnlyPrepareBatchFailureRollsBackAndReplaysInDeclarationOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, true, true);
        final List<String> warnings = new ArrayList<>();
        final DeferredWeave parallelA = new ParallelFakeWeave(events, "a", FirstTarget.class, () -> {});
        final DeferredWeave parallelB = new ParallelFakeWeave(events, "b", SecondTarget.class, () -> {});

        final HookContributor first = FakeContributor.deferring("first", events, parallelA);
        final HookContributor second = FakeContributor.deferring("second", events, parallelB);

        final List<HookContributor> installed =
                pipeline(retransform, warnings::add).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertEquals(
                List.of("gateway", "prepare:a", "prepare:b", "rollback:b", "rollback:a", "weave:a", "weave:b"), events);
    }

    @Test
    void parallelReadOnlyPrepareTimeoutAbortsDeferredPhaseWithoutRunningSerialPrepare() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final List<String> warnings = java.util.Collections.synchronizedList(new ArrayList<>());
        final java.util.concurrent.CountDownLatch stuckStarted = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseStuck = new java.util.concurrent.CountDownLatch(1);
        final DeferredWeave stuck = new ParallelFakeWeave(events, "stuck", FirstTarget.class, () -> {
            stuckStarted.countDown();
            try {
                releaseStuck.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        });
        final DeferredWeave fast = new ParallelFakeWeave(events, "fast", SecondTarget.class, () -> {});
        final HookContributor inline = FakeContributor.inline("inline", events);
        final HookContributor first = FakeContributor.deferring("stuck", events, stuck);
        final HookContributor second = FakeContributor.deferring("fast", events, fast);

        final HookInstallPipeline shortTimeout = pipeline(retransform, warnings::add)
                .withPrepareTimeouts(
                        java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(100L),
                        java.util.concurrent.TimeUnit.SECONDS.toNanos(2L));
        try {
            final List<HookContributor> installed =
                    shortTimeout.installPhase(List.of(inline, first, second), PHASE, environment());

            assertEquals(List.of(inline), installed, "timeout must abort deferred hooks while keeping inline hooks");
            assertFalse(events.contains("prepare:stuck"), "timeout must NOT proceed to serial prepare");
            assertFalse(events.contains("prepare:fast"), "timeout must NOT proceed to serial prepare");
            assertFalse(events.contains("retransform"), "timeout must NOT run batched retransform");
            assertTrue(
                    warnings.stream().anyMatch(w -> w.contains("timed out") && w.contains("aborted safely")),
                    "timeout must emit contained abort warning: " + warnings);
            assertFalse(registry.contains(first.id()), "quiesced deferred hooks must be closed cleanly");
            assertFalse(registry.contains(second.id()), "quiesced deferred hooks must be closed cleanly");
        } finally {
            releaseStuck.countDown();
        }
    }

    @Test
    void parallelReadOnlyPrepareFatalFailureCancelsSiblingsAndPropagatesPromptly() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final java.util.concurrent.CountDownLatch siblingStarted = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicBoolean siblingInterrupted =
                new java.util.concurrent.atomic.AtomicBoolean();
        final DeferredWeave blockingSibling = new ParallelFakeWeave(events, "sibling", FirstTarget.class, () -> {
            siblingStarted.countDown();
            try {
                new java.util.concurrent.CountDownLatch(1).await(30, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                siblingInterrupted.set(true);
                Thread.currentThread().interrupt();
            }
        });
        final DeferredWeave fatalWeave = new ParallelFakeWeave(events, "fatal", SecondTarget.class, () -> {
            siblingStarted.await(5, java.util.concurrent.TimeUnit.SECONDS);
            throw new OutOfMemoryError("injected fatal worker failure");
        });
        final HookContributor first = FakeContributor.deferring("sibling", events, blockingSibling);
        final HookContributor second = FakeContributor.deferring("fatal", events, fatalWeave);

        final long startedAt = System.nanoTime();
        final OutOfMemoryError thrown = org.junit.jupiter.api.Assertions.assertThrows(
                OutOfMemoryError.class,
                () -> pipeline(retransform).installPhase(List.of(first, second), PHASE, environment()));
        final long elapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        assertEquals("injected fatal worker failure", thrown.getMessage());
        assertTrue(siblingInterrupted.get(), "fatal worker failure must cancel running sibling workers");
        assertTrue(elapsedMs < 5_000L, "fatal failure must propagate promptly after quiesce, took " + elapsedMs + "ms");
    }

    @Test
    void parallelReadOnlyPrepareRestoresWorkerInterruptFlagAndIsolatesInDeclarationOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final DeferredWeave interruptedFirst = new ParallelFakeWeave(events, "interrupted", FirstTarget.class, () -> {
            throw new InterruptedException("injected worker interrupt");
        });
        final DeferredWeave healthySecond = new ParallelFakeWeave(events, "healthy", SecondTarget.class, () -> {});
        final HookContributor first = FakeContributor.deferring("interrupted", events, interruptedFirst);
        final HookContributor second = FakeContributor.deferring("healthy", events, healthySecond);

        assertFalse(Thread.currentThread().isInterrupted());
        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(second), installed, "interrupted hook must be isolated without blocking healthy sibling");
        assertEquals(
                List.of("gateway", "close:interrupted", "prepare:healthy", "retransform", "finish:healthy"), events);
        // Clear interrupt flag on phase thread if prepareBoundHook re-threw InterruptedException through FatalErrors.
        Thread.interrupted();
    }

    @Test
    void parallelReadOnlyPrepareFoldsWorkerReferenceReadAndPrepareMetricsIntoPhaseCost() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final List<String> infoLogs = java.util.Collections.synchronizedList(new ArrayList<>());
        final DeferredWeave parallelA = new ParallelFakeWeave(events, "a", FirstTarget.class, () -> {
            HookInstallCostProbe.recordReferenceRead(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2L));
            HookInstallCostProbe.recordStep("prepareMs", java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(5L));
        });
        final DeferredWeave parallelB = new ParallelFakeWeave(events, "b", SecondTarget.class, () -> {
            HookInstallCostProbe.recordReferenceRead(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(3L));
            HookInstallCostProbe.recordStep("prepareMs", java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(7L));
        });
        final HookContributor first = FakeContributor.deferring("first", events, parallelA);
        final HookContributor second = FakeContributor.deferring("second", events, parallelB);

        final List<HookContributor> installed = pipeline(retransform, infoLogs::add, msg -> {})
                .installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertTrue(
                infoLogs.stream()
                        .anyMatch(line -> line.contains("hook phase HOST_RESOLVED completed:")
                                && line.contains("referenceReads=2")
                                && line.contains("referenceReadMs=5")
                                && line.contains("prepareMs=12")),
                "phase completion log must include folded worker referenceReads, referenceReadMs, and prepareMs: "
                        + infoLogs);
    }

    @Test
    void parallelReadOnlyPrepareOutOfOrderCompletionAndMiddleFailurePreserveDeclarationOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final java.util.concurrent.CountDownLatch thirdFinished = new java.util.concurrent.CountDownLatch(1);
        final DeferredWeave firstParallel = new ParallelFakeWeave(events, "first", FirstTarget.class, () -> {
            thirdFinished.await(5, java.util.concurrent.TimeUnit.SECONDS);
        });
        final DeferredWeave failingMiddle = new ParallelFakeWeave(events, "bad-mid", SecondTarget.class, () -> {
            throw new IllegalStateException("middle prepare failed");
        });
        final DeferredWeave thirdParallel =
                new ParallelFakeWeave(events, "third", SecondTarget.class, thirdFinished::countDown);
        final DeferredWeave fourthSerial = new FakeWeave(events, "fourth-serial", false, FirstTarget.class);

        final HookContributor c1 = FakeContributor.deferring("first", events, firstParallel);
        final HookContributor c2 = FakeContributor.deferring("bad-mid", events, failingMiddle);
        final HookContributor c3 = FakeContributor.deferring("third", events, thirdParallel);
        final HookContributor c4 = FakeContributor.deferring("fourth-serial", events, fourthSerial);

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(c1, c2, c3, c4), PHASE, environment());

        assertEquals(List.of(c1, c3, c4), installed);
        assertTrue(registry.contains(c1.id()));
        assertFalse(registry.contains(c2.id()));
        assertTrue(registry.contains(c3.id()));
        assertTrue(registry.contains(c4.id()));
        assertEquals(
                List.of(
                        "gateway",
                        "prepare:first",
                        "close:bad-mid",
                        "prepare:third",
                        "prepare:fourth-serial",
                        "retransform",
                        "finish:first",
                        "finish:third",
                        "finish:fourth-serial"),
                events,
                "out-of-order parallel completion and middle failure must preserve declaration order for serial registration and finish");
    }

    @Test
    void resolvePhaseThreadCountScalesWithAvailableProcessorsCapsAndHonorsOverride() {
        assertEquals(1, HookInstallPipeline.resolvePhaseThreadCount(1, 16, null));
        assertEquals(2, HookInstallPipeline.resolvePhaseThreadCount(4, 1, null));
        assertEquals(2, HookInstallPipeline.resolvePhaseThreadCount(4, 2, null));
        assertEquals(4, HookInstallPipeline.resolvePhaseThreadCount(10, 4, null));
        assertEquals(8, HookInstallPipeline.resolvePhaseThreadCount(10, 8, null));
        assertEquals(10, HookInstallPipeline.resolvePhaseThreadCount(10, 16, null));
        assertEquals(16, HookInstallPipeline.resolvePhaseThreadCount(32, 64, null));

        // Explicit system property override is respected up to workItems and hard cap (32).
        assertEquals(3, HookInstallPipeline.resolvePhaseThreadCount(10, 16, "3"));
        assertEquals(10, HookInstallPipeline.resolvePhaseThreadCount(10, 16, "24"));
        assertEquals(32, HookInstallPipeline.resolvePhaseThreadCount(40, 64, "99"));

        // Invalid or non-positive overrides fall back to adaptive CPU sizing.
        assertEquals(8, HookInstallPipeline.resolvePhaseThreadCount(10, 8, "0"));
        assertEquals(8, HookInstallPipeline.resolvePhaseThreadCount(10, 8, "-4"));
        assertEquals(8, HookInstallPipeline.resolvePhaseThreadCount(10, 8, "not-a-number"));
    }

    @Test
    void sharedPhasePoolIsReusedAcrossConcurrentPrecaptureBindAndParallelPrepare() {
        final List<List<Class<?>>> retransformCalls = new ArrayList<>();
        final Instrumentation instrumentation = capturingInstrumentation(retransformCalls, null);
        final HookEnvironment env =
                HookEnvironment.builder().instrumentation(instrumentation).build();

        final java.util.Set<String> precaptureThreads =
                java.util.Collections.synchronizedSet(new java.util.HashSet<>());
        final java.util.Set<String> bindThreads = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
        final java.util.Set<String> prepareThreads = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
        final java.util.concurrent.CountDownLatch precaptureOverlap = new java.util.concurrent.CountDownLatch(2);
        final java.util.concurrent.atomic.AtomicBoolean sawPrecaptureConcurrency =
                new java.util.concurrent.atomic.AtomicBoolean();

        final HookContributor first = new HookContributor() {
            @Override
            public String id() {
                return "shared-first";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public List<Class<?>> precaptureTargets(final HookEnvironment environment) {
                precaptureThreads.add(Thread.currentThread().getName());
                precaptureOverlap.countDown();
                try {
                    if (precaptureOverlap.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        sawPrecaptureConcurrency.set(true);
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                return List.of(FirstTarget.class, SecondTarget.class);
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                bindThreads.add(Thread.currentThread().getName());
                WeaveDeferral.defer(new ParallelFakeWeave(
                        events,
                        "first",
                        FirstTarget.class,
                        () -> prepareThreads.add(Thread.currentThread().getName())));
                return () -> events.add("close:shared-first");
            }
        };

        final HookContributor second = new HookContributor() {
            @Override
            public String id() {
                return "shared-second";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public boolean defersWeave() {
                return true;
            }

            @Override
            public List<Class<?>> precaptureTargets(final HookEnvironment environment) {
                precaptureThreads.add(Thread.currentThread().getName());
                precaptureOverlap.countDown();
                try {
                    if (precaptureOverlap.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        sawPrecaptureConcurrency.set(true);
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                return List.of(SecondTarget.class, ThirdTarget.class);
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                bindThreads.add(Thread.currentThread().getName());
                WeaveDeferral.defer(new ParallelFakeWeave(
                        events,
                        "second",
                        SecondTarget.class,
                        () -> prepareThreads.add(Thread.currentThread().getName())));
                return () -> events.add("close:shared-second");
            }
        };

        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final List<HookContributor> installed = pipeline(retransform).installPhase(List.of(first, second), PHASE, env);

        assertEquals(List.of(first, second), installed);
        assertTrue(
                sawPrecaptureConcurrency.get(), "precaptureTargets must execute concurrently on the shared phase pool");
        assertTrue(
                precaptureThreads.stream().allMatch(n -> n.startsWith("turboism-hook-phase")),
                "precapture threads must use shared phase pool: " + precaptureThreads);
        assertTrue(
                bindThreads.stream().allMatch(n -> n.startsWith("turboism-hook-phase")),
                "bind threads must use shared phase pool: " + bindThreads);
        assertTrue(
                prepareThreads.stream().allMatch(n -> n.startsWith("turboism-hook-phase")),
                "prepare threads must use shared phase pool: " + prepareThreads);
        assertEquals(
                List.of(List.of(FirstTarget.class, SecondTarget.class, ThirdTarget.class)),
                retransformCalls,
                "precapture targets must be deduplicated in strict manifest declaration order");
    }

    @Test
    void concurrentPrecaptureIsolatesNonFatalFailuresAndPropagatesFatalErrors() {
        final List<List<Class<?>>> retransformCalls = new ArrayList<>();
        final Instrumentation instrumentation = capturingInstrumentation(retransformCalls, null);
        final HookEnvironment env =
                HookEnvironment.builder().instrumentation(instrumentation).build();

        final HookContributor failingPrecapture = new HookContributor() {
            @Override
            public String id() {
                return "precapture-fail";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public List<Class<?>> precaptureTargets(final HookEnvironment environment) {
                throw new IllegalStateException("injected precapture failure");
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                return () -> {};
            }
        };
        final HookContributor healthyPrecapture = new HookContributor() {
            @Override
            public String id() {
                return "precapture-healthy";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public List<Class<?>> precaptureTargets(final HookEnvironment environment) {
                return List.of(FirstTarget.class);
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                return () -> {};
            }
        };

        final List<HookContributor> installed = pipeline(new FakeRetransform(events, true, false))
                .installPhase(List.of(failingPrecapture, healthyPrecapture), PHASE, env);
        assertEquals(List.of(failingPrecapture, healthyPrecapture), installed);
        assertEquals(
                List.of(List.of(FirstTarget.class)),
                retransformCalls,
                "non-fatal precapture failure must be isolated without blocking healthy siblings");

        final HookContributor fatalPrecapture = new HookContributor() {
            @Override
            public String id() {
                return "precapture-fatal";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public List<Class<?>> precaptureTargets(final HookEnvironment environment) {
                throw new OutOfMemoryError("fatal precapture error");
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                return () -> {};
            }
        };

        final OutOfMemoryError thrown = org.junit.jupiter.api.Assertions.assertThrows(
                OutOfMemoryError.class,
                () -> pipeline(new FakeRetransform(events, true, false))
                        .installPhase(List.of(fatalPrecapture, healthyPrecapture), PHASE, env));
        assertEquals("fatal precapture error", thrown.getMessage());
    }

    @Test
    void installPhaseRecordsSubPhaseMetricsOnStartupTimeline() {
        final dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline timeline =
                new dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline(System.nanoTime());
        final HookEnvironment env =
                HookEnvironment.builder().startupTimeline(timeline).build();
        final DeferredWeave parallelA = new ParallelFakeWeave(events, "a", FirstTarget.class, () -> {
            HookInstallCostProbe.recordReferenceRead(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(4L));
        });
        final DeferredWeave parallelB = new ParallelFakeWeave(events, "b", SecondTarget.class, () -> {
            HookInstallCostProbe.recordReferenceRead(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(6L));
        });
        final HookContributor first = FakeContributor.deferring("first", events, parallelA);
        final HookContributor second = FakeContributor.deferring("second", events, parallelB);

        final List<HookContributor> installed =
                pipeline(new FakeRetransform(events, true, false)).installPhase(List.of(first, second), PHASE, env);

        assertEquals(List.of(first, second), installed);
        final dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline.HookPhaseMetrics metrics =
                timeline.snapshot().hookPhases().get(PHASE.name());
        org.junit.jupiter.api.Assertions.assertNotNull(metrics);
        assertEquals(1L, metrics.batchRetransforms());
        assertEquals(2L, metrics.referenceReads());
        assertEquals(10L, metrics.referenceReadMs());
        assertTrue(metrics.precaptureMs() >= 0L);
        assertTrue(metrics.bindMs() >= 0L);
        assertTrue(metrics.prepareMs() >= 0L);
        assertTrue(metrics.retransformMs() >= 0L);
    }

    @Test
    void allPhaseHooksCompletePrepareReadOnlyBeforeAnyEagerPrepareAndRegisterRuns() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final DeferredWeave eagerSerial = new DeferredWeave() {
            @Override
            public Instrumentation instrumentation() {
                return null;
            }

            @Override
            public void prepareReadOnly() {
                events.add("read-only:eager-serial");
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                events.add("prepare-and-register:eager-serial");
                return List.of(FirstTarget.class);
            }

            @Override
            public void finishAfterRetransform() {
                events.add("finish:eager-serial");
            }

            @Override
            public void weave() {
                events.add("weave:eager-serial");
            }

            @Override
            public void resetAfterBatchRollback() {
                events.add("rollback:eager-serial");
            }
        };
        final DeferredWeave lazySerial = new DeferredWeave() {
            @Override
            public Instrumentation instrumentation() {
                return null;
            }

            @Override
            public void prepareReadOnly() {
                events.add("read-only:lazy-serial");
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                events.add("prepare-and-register:lazy-serial");
                return List.of();
            }

            @Override
            public void finishAfterRetransform() {
                events.add("finish:lazy-serial");
            }

            @Override
            public void weave() {
                events.add("weave:lazy-serial");
            }

            @Override
            public void resetAfterBatchRollback() {
                events.add("rollback:lazy-serial");
            }
        };
        final DeferredWeave parallelSibling = new ParallelFakeWeave(
                events, "parallel-sibling", SecondTarget.class, () -> events.add("read-only:parallel-sibling"));

        final HookContributor first = FakeContributor.deferring("first", events, eagerSerial);
        final HookContributor second = FakeContributor.deferring("second", events, lazySerial);
        final HookContributor third = FakeContributor.deferring("third", events, parallelSibling);

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, second, third), PHASE, environment());

        assertEquals(List.of(first, second, third), installed);
        final int eagerRegisterIndex = events.indexOf("prepare-and-register:eager-serial");
        assertTrue(eagerRegisterIndex > 0, "eager prepareAndRegister must run: " + events);
        assertTrue(
                events.indexOf("read-only:parallel-sibling") < eagerRegisterIndex,
                "parallel prepareReadOnly must finish before any prepareAndRegister runs: " + events);
        assertTrue(
                events.indexOf("read-only:eager-serial") < eagerRegisterIndex,
                "serial prepareReadOnly must finish before any prepareAndRegister runs: " + events);
        assertTrue(
                events.indexOf("read-only:lazy-serial") < eagerRegisterIndex,
                "sibling serial prepareReadOnly must finish before earlier hook's prepareAndRegister runs: " + events);
    }

    @Test
    void defaultHasPrecaptureTargetsInvokesOverriddenPrecaptureTargetsAndSkipsEmptyRetransform() {
        final List<List<Class<?>>> retransformCalls = new ArrayList<>();
        final Instrumentation instrumentation = capturingInstrumentation(retransformCalls, null);
        final HookEnvironment env =
                HookEnvironment.builder().instrumentation(instrumentation).build();
        final java.util.concurrent.atomic.AtomicInteger precaptureCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final HookContributor customContributor = new HookContributor() {
            @Override
            public String id() {
                return "custom-precapture-only";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
                precaptureCalls.incrementAndGet();
                return List.of(FirstTarget.class);
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                return () -> {};
            }
        };

        assertTrue(
                customContributor.hasPrecaptureTargets(),
                "hasPrecaptureTargets must default to true so custom precaptureTargets overrides still run");
        final List<HookContributor> installed =
                pipeline(new FakeRetransform(events, true, false)).installPhase(List.of(customContributor), PHASE, env);

        assertEquals(List.of(customContributor), installed);
        assertEquals(
                1,
                precaptureCalls.get(),
                "precaptureTargets must be invoked when hasPrecaptureTargets defaults to true");
        assertEquals(List.of(List.of(FirstTarget.class)), retransformCalls);

        // Verify a default-true contributor returning empty targets does not trigger retransformation.
        retransformCalls.clear();
        final HookContributor emptyDefaultContributor = new HookContributor() {
            @Override
            public String id() {
                return "default-empty-precapture";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                return () -> {};
            }
        };
        assertTrue(emptyDefaultContributor.hasPrecaptureTargets());
        pipeline(new FakeRetransform(events, true, false)).installPhase(List.of(emptyDefaultContributor), PHASE, env);
        assertTrue(retransformCalls.isEmpty(), "empty precaptureTargets must not trigger retransformation");
    }

    @Test
    void explicitFalseHasPrecaptureTargetsSkipsPrecapturePassWithoutInvokingPrecaptureTargets() {
        final List<List<Class<?>>> retransformCalls = new ArrayList<>();
        final Instrumentation instrumentation = capturingInstrumentation(retransformCalls, null);
        final HookEnvironment env =
                HookEnvironment.builder().instrumentation(instrumentation).build();
        final java.util.concurrent.atomic.AtomicInteger precaptureCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final HookContributor optOutContributor = new HookContributor() {
            @Override
            public String id() {
                return "explicit-no-precapture";
            }

            @Override
            public Phase phase() {
                return PHASE;
            }

            @Override
            public boolean admitted(final HookEnvironment environment) {
                return true;
            }

            @Override
            public boolean hasPrecaptureTargets() {
                return false;
            }

            @Override
            public Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
                precaptureCalls.incrementAndGet();
                return List.of(FirstTarget.class);
            }

            @Override
            public AutoCloseable install(final HookEnvironment environment) {
                return () -> {};
            }
        };

        assertFalse(optOutContributor.hasPrecaptureTargets());
        final List<HookContributor> installed =
                pipeline(new FakeRetransform(events, true, false)).installPhase(List.of(optOutContributor), PHASE, env);

        assertEquals(List.of(optOutContributor), installed);
        assertEquals(
                0, precaptureCalls.get(), "precaptureTargets must not be invoked when hasPrecaptureTargets is false");
        assertTrue(retransformCalls.isEmpty(), "no precapture retransformation should occur");
    }

    @Test
    void participantWeaveForwardsParallelPrepareReadOnlyThroughPhasePool() {
        final java.util.concurrent.CountDownLatch overlap = new java.util.concurrent.CountDownLatch(2);
        final java.util.concurrent.atomic.AtomicBoolean sawConcurrency =
                new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.List<String> prepareThreads = java.util.Collections.synchronizedList(new ArrayList<>());

        final dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant firstParticipant =
                parallelParticipant("p1", FirstTarget.class, overlap, sawConcurrency, prepareThreads);
        final dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant secondParticipant =
                parallelParticipant("p2", SecondTarget.class, overlap, sawConcurrency, prepareThreads);

        final HookContributor first = FakeContributor.deferring("first", events, DeferredWeave.of(firstParticipant));
        final HookContributor second = FakeContributor.deferring("second", events, DeferredWeave.of(secondParticipant));

        final List<HookContributor> installed = pipeline(new FakeRetransform(events, true, false))
                .installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertTrue(sawConcurrency.get(), "ParticipantWeave must run prepareReadOnly concurrently on phase pool");
        assertTrue(
                prepareThreads.stream().allMatch(name -> name.startsWith("turboism-hook-phase")),
                "ParticipantWeave prepareReadOnly must execute on shared phase pool: " + prepareThreads);
        assertTrue(
                events.indexOf("prepare-readonly:p1") < events.indexOf("prepare-register:p1"),
                "prepareReadOnly must precede prepareAndRegister: " + events);
        assertTrue(
                events.indexOf("prepare-readonly:p2") < events.indexOf("prepare-register:p2"),
                "prepareReadOnly must precede prepareAndRegister: " + events);
    }

    private dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant parallelParticipant(
            final String id,
            final Class<?> target,
            final java.util.concurrent.CountDownLatch overlap,
            final java.util.concurrent.atomic.AtomicBoolean sawConcurrency,
            final List<String> prepareThreads) {
        return new dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return null;
            }

            @Override
            public boolean supportsParallelPrepare() {
                return true;
            }

            @Override
            public void prepareReadOnly() {
                prepareThreads.add(Thread.currentThread().getName());
                events.add("prepare-readonly:" + id);
                overlap.countDown();
                try {
                    if (overlap.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        sawConcurrency.set(true);
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                events.add("prepare-register:" + id);
                return List.of(target);
            }

            @Override
            public void finishAfterRetransform() {
                events.add("finish:" + id);
            }

            @Override
            public void weave() {
                events.add("weave:" + id);
            }

            @Override
            public void resetAfterBatchRollback() {
                events.add("reset:" + id);
            }
        };
    }

    private static final class ThirdTarget {}

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }

    /** Scheduling unit opting into parallel read-only preparation. */
    private static final class ParallelFakeWeave implements DeferredWeave {
        private final List<String> events;
        private final String id;
        private final Class<?> target;
        private final ThrowingAction onPrepareReadOnly;

        private ParallelFakeWeave(
                final List<String> events,
                final String id,
                final Class<?> target,
                final ThrowingAction onPrepareReadOnly) {
            this.events = events;
            this.id = id;
            this.target = target;
            this.onPrepareReadOnly = onPrepareReadOnly;
        }

        @Override
        public Instrumentation instrumentation() {
            return null;
        }

        @Override
        public boolean supportsParallelPrepare() {
            return true;
        }

        @Override
        public void prepareReadOnly() throws Exception {
            onPrepareReadOnly.run();
        }

        @Override
        public List<Class<?>> prepareAndRegister() {
            events.add("prepare:" + id);
            return List.of(target);
        }

        @Override
        public void finishAfterRetransform() {
            events.add("finish:" + id);
        }

        @Override
        public void weave() {
            events.add("weave:" + id);
        }

        @Override
        public void resetAfterBatchRollback() {
            events.add("rollback:" + id);
        }
    }

    private static Instrumentation capturingInstrumentation(
            final List<List<Class<?>>> retransformCalls, final Class<?> unmodifiable) {
        final List<ClassFileTransformer> transformers = new CopyOnWriteArrayList<>();
        return (Instrumentation) java.lang.reflect.Proxy.newProxyInstance(
                HookInstallPipelineTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "isModifiableClass" -> args[0] != unmodifiable;
                    case "addTransformer" -> {
                        transformers.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> transformers.remove((ClassFileTransformer) args[0]);
                    case "retransformClasses" -> {
                        final Class<?>[] targets = (Class<?>[]) args[0];
                        retransformCalls.add(List.of(targets));
                        for (final Class<?> target : targets) {
                            final String internal = target.getName().replace('.', '/');
                            final byte[] payload = internal.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                            for (final ClassFileTransformer transformer : transformers) {
                                transformer.transform(
                                        target.getModule(),
                                        target.getClassLoader(),
                                        internal,
                                        target,
                                        target.getProtectionDomain(),
                                        payload);
                            }
                        }
                        yield null;
                    }
                    case "toString" -> "CapturingInstrumentation";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Instrumentation recordingInstrumentation(final List<List<Class<?>>> retransformCalls) {
        return (Instrumentation) java.lang.reflect.Proxy.newProxyInstance(
                HookInstallPipelineTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        retransformCalls.add(List.of((Class<?>[]) args[0]));
                        yield null;
                    }
                    case "addTransformer" -> null;
                    case "removeTransformer" -> true;
                    case "toString" -> "RecordingInstrumentation";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private HookInstallPipeline pipeline(final WeaveRetransform retransform) {
        return pipeline(retransform, message -> {});
    }

    private HookInstallPipeline pipeline(final WeaveRetransform retransform, final Consumer<String> warn) {
        return pipeline(retransform, message -> {}, warn);
    }

    private HookInstallPipeline pipeline(
            final WeaveRetransform retransform, final Consumer<String> info, final Consumer<String> warn) {
        return HookInstallPipeline.create(() -> registry, info, warn, retransform);
    }

    private static HookEnvironment environment() {
        return HookEnvironment.builder().build();
    }

    /** One scheduling unit that records each protocol step the phase ran on it. */
    private static final class FakeWeave implements DeferredWeave {

        private final List<String> events;
        private final String id;
        private final boolean failsOnFinish;
        private final Instrumentation instrumentation;
        private final List<Class<?>> targets;
        private boolean finished;

        private FakeWeave(
                final List<String> events, final String id, final boolean failsOnFinish, final Class<?>... targets) {
            this(events, id, failsOnFinish, null, targets);
        }

        private FakeWeave(
                final List<String> events,
                final String id,
                final boolean failsOnFinish,
                final Instrumentation instrumentation,
                final Class<?>... targets) {
            this.events = events;
            this.id = id;
            this.failsOnFinish = failsOnFinish;
            this.instrumentation = instrumentation;
            this.targets = List.of(targets);
        }

        @Override
        public Instrumentation instrumentation() {
            return instrumentation;
        }

        @Override
        public List<Class<?>> prepareAndRegister() {
            events.add("prepare:" + id);
            return targets;
        }

        @Override
        public void finishAfterRetransform() {
            events.add("finish:" + id);
            if (failsOnFinish) {
                throw new IllegalStateException("weave proof rejected: " + id);
            }
            finished = true;
        }

        @Override
        public void weave() {
            events.add("weave:" + id);
            finished = true;
        }

        @Override
        public void resetAfterBatchRollback() {
            events.add("rollback:" + id);
        }

        private void logAfterWeave() {
            events.add("log:" + id + (finished ? ":after-weave" : ":before-weave"));
        }
    }

    /** Contributor that publishes its weaves through the phase batch, like the verified family. */
    private static final class FakeContributor implements HookContributor {

        private final String id;
        private final Phase phase;
        private final List<String> events;
        private final List<Runnable> afterWeave;
        private final List<DeferredWeave> weaves;
        private final boolean defersWeave;
        private final boolean rejectsInstall;

        private FakeContributor(
                final String id,
                final Phase phase,
                final List<String> events,
                final List<Runnable> afterWeave,
                final List<DeferredWeave> weaves,
                final boolean defersWeave,
                final boolean rejectsInstall) {
            this.id = id;
            this.phase = phase;
            this.events = events;
            this.afterWeave = afterWeave;
            this.weaves = weaves;
            this.defersWeave = defersWeave;
            this.rejectsInstall = rejectsInstall;
        }

        private static FakeContributor deferred(
                final String id,
                final List<String> events,
                final List<Runnable> afterWeave,
                final DeferredWeave weave) {
            return new FakeContributor(id, PHASE, events, afterWeave, List.of(weave), true, false);
        }

        private static FakeContributor deferring(
                final String id, final List<String> events, final DeferredWeave weave) {
            return deferred(id, events, List.of(), weave);
        }

        private static FakeContributor serialForPhase(
                final String id,
                final Phase phase,
                final List<String> events,
                final List<Runnable> afterWeave,
                final DeferredWeave... weaves) {
            return new FakeContributor(id, phase, events, afterWeave, List.of(weaves), false, false);
        }

        private static FakeContributor deferredForPhase(
                final String id,
                final Phase phase,
                final List<String> events,
                final List<Runnable> afterWeave,
                final DeferredWeave... weaves) {
            return new FakeContributor(id, phase, events, afterWeave, List.of(weaves), true, false);
        }

        private static FakeContributor inline(final String id, final List<String> events) {
            return new FakeContributor(id, PHASE, events, List.of(), List.of(), false, false);
        }

        private static FakeContributor rejectingInstall(final String id, final List<String> events) {
            return new FakeContributor(id, PHASE, events, List.of(), List.of(), false, true);
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public Phase phase() {
            return phase;
        }

        @Override
        public boolean admitted(final HookEnvironment environment) {
            return true;
        }

        @Override
        public AutoCloseable install(final HookEnvironment environment) {
            if (rejectsInstall) {
                throw new IllegalStateException("install rejected: " + id);
            }
            for (DeferredWeave weave : weaves) {
                WeaveDeferral.defer(weave);
            }
            for (Runnable action : afterWeave) {
                WeaveDeferral.afterWeave(action);
            }
            return () -> events.add("close:" + id);
        }

        @Override
        public boolean defersWeave() {
            return defersWeave;
        }
    }

    /** Fake seam: records the batched targets, and can refuse or fail the batch. */
    private static final class FakeRetransform implements WeaveRetransform {

        private final List<String> events;
        private final List<List<Class<?>>> batched = new ArrayList<>();
        private final boolean batches;
        private final boolean fails;

        private FakeRetransform(final List<String> events, final boolean batches, final boolean fails) {
            this.events = events;
            this.batches = batches;
            this.fails = fails;
        }

        @Override
        public Optional<Gateway> gatewayFor(final List<DeferredWeave> weaves) {
            events.add("gateway");
            if (!batches) {
                return Optional.empty();
            }
            return Optional.of(targets -> {
                if (fails) {
                    throw new IllegalStateException("retransformation rejected");
                }
                batched.add(List.copyOf(targets));
                events.add("retransform");
            });
        }

        private List<List<Class<?>>> batched() {
            return List.copyOf(batched);
        }
    }
}

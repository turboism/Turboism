package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mesh.NativeMeshToolSessionBridge;
import dev.turboism.bootstrap.contributor.mesh.MeshToolSessionHookContributor;
import dev.turboism.bootstrap.contributor.modeling.ModelingToolHookContributor;
import dev.turboism.bootstrap.contributor.modeling.TemporaryDeformHookContributor;
import dev.turboism.bootstrap.contributor.probe.PerformanceProbeHookContributor;
import dev.turboism.bootstrap.pipeline.HookInstallPipeline;
import dev.turboism.bootstrap.pipeline.HookRegistry;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.DeferredWeave;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies that all four remaining {@code RUNTIME_STARTED} contributors defer weaving for
 * parallel binding, that {@code WeaveDeferral.afterWeave} gates post-weave lifecycle readiness,
 * and that cross-bridge listener registration on {@link NativeMeshToolSessionBridge} is safe
 * under concurrent execution.
 */
final class RuntimeStartedParallelBindTest {

    @Test
    void allFourRuntimeStartedContributorsDeferWeave() {
        final List<HookContributor> contributors = List.of(
                new PerformanceProbeHookContributor(),
                new TemporaryDeformHookContributor(),
                new ModelingToolHookContributor(),
                new MeshToolSessionHookContributor());
        for (final HookContributor contributor : contributors) {
            assertEquals(
                    HookContributor.Phase.RUNTIME_STARTED,
                    contributor.phase(),
                    contributor.id() + " must be in RUNTIME_STARTED phase");
            assertTrue(
                    contributor.defersWeave(),
                    contributor.id() + " must return defersWeave() == true for parallel bind");
        }
    }

    @Test
    void deferredLifecycleReadyFiresOnlyAfterBatchWeaveCompletesAndInDeclarationOrder() {
        final List<String> events = new CopyOnWriteArrayList<>();
        final AtomicBoolean firstReady = new AtomicBoolean();
        final AtomicBoolean secondReady = new AtomicBoolean();
        final HookContributor first = deferredContributor("MESH_TOOL", DummyTarget.class, events, firstReady);
        final HookContributor second =
                deferredContributor("MODELING_TOOL", SecondDummyTarget.class, events, secondReady);

        final HookRegistry registry = new HookRegistry();
        final HookInstallPipeline pipeline = HookInstallPipeline.create(
                () -> registry, msg -> {}, msg -> {}, weaves -> Optional.of(targets -> events.add("retransform")));

        final List<HookContributor> installed = pipeline.installPhase(
                List.of(first, second),
                HookContributor.Phase.RUNTIME_STARTED,
                HookEnvironment.builder().build());
        assertEquals(List.of(first, second), installed);
        assertTrue(firstReady.get(), "first lifecycleReady must fire after weave completes");
        assertTrue(secondReady.get(), "second lifecycleReady must fire after weave completes");
        final int retransformIdx = events.indexOf("retransform");
        final int firstReadyIdx = events.indexOf("lifecycleReady:MESH_TOOL");
        final int secondReadyIdx = events.indexOf("lifecycleReady:MODELING_TOOL");
        assertTrue(retransformIdx >= 0, "batched retransform must run");
        assertTrue(firstReadyIdx > retransformIdx, "first lifecycleReady must run after batched retransform");
        assertTrue(secondReadyIdx > firstReadyIdx, "lifecycleReady callbacks must preserve declaration order");
    }

    private static HookContributor deferredContributor(
            final String id, final Class<?> target, final List<String> events, final AtomicBoolean lifecycleReady) {
        return new HookContributor() {
            @Override
            public String id() {
                return id;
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
                events.add("install:" + id);
                WeaveDeferral.defer(new DeferredWeave() {
                    @Override
                    public Instrumentation instrumentation() {
                        return null;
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
                });
                WeaveDeferral.afterWeave(() -> {
                    lifecycleReady.set(true);
                    events.add("lifecycleReady:" + id);
                });
                assertFalse(lifecycleReady.get(), "lifecycleReady must not fire synchronously inside install()");
                return () -> events.add("close:" + id);
            }
        };
    }

    @Test
    void meshToolSessionBridgeListenerRegistrationIsThreadSafeUnderConcurrentStress() throws Exception {
        final int threads = 8;
        final int roundsPerThread = 200;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch startGate = new CountDownLatch(1);
        final AtomicInteger invocations = new AtomicInteger();
        final List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    startGate.await();
                    for (int i = 0; i < roundsPerThread; i++) {
                        final Object owner = new Object();
                        NativeMeshToolSessionBridge.registerEditModeChangeListener(
                                owner, (mode, active) -> invocations.incrementAndGet());
                        NativeMeshToolSessionBridge.unregisterEditModeChangeListener(owner);
                    }
                    return null;
                }));
            }
            startGate.countDown();
            for (final Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static final class DummyTarget {}

    private static final class SecondDummyTarget {}
}

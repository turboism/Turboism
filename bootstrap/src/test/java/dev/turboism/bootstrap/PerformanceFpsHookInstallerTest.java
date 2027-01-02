package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.performance.PerformanceProbeMethodTransformer;
import dev.turboism.adapter.cubism.performance.PerformanceProbeMetric;
import dev.turboism.adapter.cubism.performance.PerformanceProbeTargets;
import dev.turboism.bootstrap.carrier.PerformanceProbeCallback;
import dev.turboism.bootstrap.carrier.PerformanceProbeCarrier;
import dev.turboism.bootstrap.installer.probe.PerformanceFpsHookInstaller;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.test.Stubs;
import dev.turboism.test.concurrent.Await;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * FPS counting digest admission, exact-version target routing, and the S7
 * install timing contract. Digest routing is the reviewed-constants seam the
 * constructor delegates to (the same {@code forArtifact} idiom as
 * {@code MeshMirrorHostProfile} and {@code EditorModelVerificationManifest});
 * a file-based accept test cannot fabricate a SHA-256 preimage, so the
 * constructor's reject path is exercised with a real fake artifact file.
 *
 * <p>Install-timing tests use the package-private wiring seam (exact targets
 * + bounded L&F-readiness timeout) and a recording {@link Instrumentation}
 * proxy, driving the real Swing {@code UIManager} so the S1 EDT-dispatch
 * pattern is exercised for real.
 */
final class PerformanceFpsHookInstallerTest {

    private static final long CUBISM_5203_SIZE = ReviewedHostArtifacts.CUBISM_5_2_03.size();
    private static final String CUBISM_5203_SHA256 = ReviewedHostArtifacts.CUBISM_5_2_03.sha256();
    private static final long CUBISM_5302_SIZE = ReviewedHostArtifacts.CUBISM_5_3_02.size();
    private static final String CUBISM_5302_SHA256 = ReviewedHostArtifacts.CUBISM_5_3_02.sha256();
    private static final long CUBISM_5303_SIZE = ReviewedHostArtifacts.CUBISM_5_3_03.size();
    private static final String CUBISM_5303_SHA256 = ReviewedHostArtifacts.CUBISM_5_3_03.sha256();

    @TempDir
    Path temporary;

    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        final Thread thread = new Thread(r, "fps-hook-test-worker");
        thread.setDaemon(true);
        return thread;
    });

    @BeforeEach
    void resetToMetalLookAndFeel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            installLookAndFeel(new javax.swing.plaf.metal.MetalLookAndFeel());
        });
    }

    @AfterEach
    void resetUIManager() throws Exception {
        UIManager.getDefaults().remove("PanelUI");
        SwingUtilities.invokeAndWait(() -> {
            try {
                UIManager.setLookAndFeel(new javax.swing.plaf.metal.MetalLookAndFeel());
            } catch (UnsupportedLookAndFeelException exception) {
                throw new IllegalStateException(exception);
            }
        });
        workers.shutdownNow();
    }

    @Test
    void acceptsReviewed5203DigestAndSelectsExactRenderSceneTarget() {
        final List<PerformanceProbeMethodTransformer.Target> targets =
                PerformanceFpsHookInstaller.fpsTargetsFor(new HostArtifactDigest(CUBISM_5203_SIZE, CUBISM_5203_SHA256));

        assertEquals(1, targets.size());
        final PerformanceProbeMethodTransformer.Target target = targets.get(0);
        assertEquals("com/live2d/cubism/view/context/CEViewContext", target.ownerInternalName());
        assertEquals("renderScene_exe", target.methodName());
        assertEquals("(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;Lcom/live2d/type/CRect;)V", target.descriptor());
        assertEquals(PerformanceProbeMetric.RENDER_SCENE, target.metric());
    }

    @Test
    void acceptsReviewed5302DigestRegression() {
        final List<PerformanceProbeMethodTransformer.Target> expected =
                PerformanceProbeTargets.targetsFor(generation(ReviewedHostArtifacts.CUBISM_5_3_02), false).stream()
                        .filter(target -> target.metric() == PerformanceProbeMetric.RENDER_SCENE)
                        .toList();
        final List<PerformanceProbeMethodTransformer.Target> targets =
                PerformanceFpsHookInstaller.fpsTargetsFor(new HostArtifactDigest(CUBISM_5302_SIZE, CUBISM_5302_SHA256));

        assertEquals(expected, targets);
        assertEquals(1, targets.size());
        assertEquals(
                "com/live2d/cubism/view/context/CEViewContext", targets.get(0).ownerInternalName());
        assertEquals("renderScene_exe", targets.get(0).methodName());
        assertEquals(
                "(Lcom/live2d/graphics3d/a;Lcom/live2d/type/CRect;Lcom/live2d/type/CRect;)V",
                targets.get(0).descriptor());
    }

    @Test
    void acceptsReviewed5303DigestThroughItsExactProfile() {
        final List<PerformanceProbeMethodTransformer.Target> expected =
                PerformanceProbeTargets.targetsFor(generation(ReviewedHostArtifacts.CUBISM_5_3_03), false).stream()
                        .filter(target -> target.metric() == PerformanceProbeMetric.RENDER_SCENE)
                        .toList();
        final List<PerformanceProbeMethodTransformer.Target> targets =
                PerformanceFpsHookInstaller.fpsTargetsFor(new HostArtifactDigest(CUBISM_5303_SIZE, CUBISM_5303_SHA256));

        assertEquals(expected, targets);
        assertEquals(1, targets.size());
        assertEquals(PerformanceProbeMetric.RENDER_SCENE, targets.get(0).metric());
    }

    @Test
    void rejectsUnknownDigest() {
        assertThrows(
                IllegalArgumentException.class,
                () -> PerformanceFpsHookInstaller.fpsTargetsFor(new HostArtifactDigest(1_234L, "a".repeat(64))));
    }

    @Test
    void constructorRejectsFakeArtifactFile() throws Exception {
        final Path fakeArtifact = temporary.resolve("fake-artifact.jar");
        Files.write(fakeArtifact, new byte[] {1, 2, 3, 4, 5});

        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> defaultValue(method.getReturnType()));

        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceFpsHookInstaller(
                        instrumentation, fakeArtifact, getClass().getClassLoader()));
        final HostArtifactDigest fakeDigest = HostArtifactDigest.from(fakeArtifact);
        assertEquals(
                "unsupported Cubism artifact for FPS counting"
                        + " (expected a reviewed Cubism artifact; got size="
                        + fakeDigest.size() + " sha256=" + fakeDigest.sha256() + ")",
                failure.getMessage());
    }

    @Test
    void installRegistersTransformerBeforeReturningAndDefersRetransform() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetRenderScene.class);

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(2_000L)
                .build();
        try {
            installer.install();
            // The transformer must be registered synchronously; install() must
            // not run the loaded-target retransform during early startup.
            assertTrue(calls.contains("add:true"), "addTransformer must be registered before install() returns");
            assertFalse(hasRetransform(calls), "install() must not retransform synchronously");
            awaitDeferredPolling();
            assertFalse(hasRetransform(calls), "retransform must stay deferred while the host L&F is not ready");
        } finally {
            installer.close();
        }
    }

    @Test
    void retransformRunsExactlyOnceAfterHostLafIsReady() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetRenderScene.class);

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        try {
            installer.install();
            awaitDeferredPolling();
            assertFalse(hasRetransform(calls), "no retransform while the host L&F is not ready");

            installCubismLikeLaf();
            awaitRetransform(calls, 5_000L);
            assertEquals(1L, retransformCount(calls), "deferred retransform must run exactly once");
            awaitDeferredFinished();
            assertEquals(1L, retransformCount(calls), "deferred retransform must not repeat");
        } finally {
            installer.close();
        }
    }

    @Test
    void retransformRunsExactlyOnceAfterReadinessTimeout() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetRenderScene.class);

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(200L)
                .build();
        try {
            installer.install();
            // Metal L&F never becomes FlatLaf-ready: the timeout fallback must
            // still run one retransform pass (late beats lost counts).
            awaitRetransform(calls, 5_000L);
            assertEquals(1L, retransformCount(calls), "timeout fallback must run exactly once");
        } finally {
            installer.close();
        }
    }

    @Test
    void readinessPollingDispatchesUIManagerReadsToTheEdt() throws Exception {
        installCubismLikeLaf();
        final List<String> calls = new CopyOnWriteArrayList<>();
        final PerformanceFpsHookInstaller installer = new InstallerBuilder(
                        recordingInstrumentation(calls, TargetRenderScene.class))
                .lafReadyTimeoutMillis(5_000L)
                .build();
        try (EdtHold hold = new EdtHold()) {
            final AtomicReference<Thread> polling = new AtomicReference<>();
            final Future<Boolean> poll = workers.submit(() -> {
                polling.set(Thread.currentThread());
                return installer.waitForHostLafReady(5_000L);
            });
            // While the EDT is held, an EDT-dispatched poll cannot observe the
            // installed look-and-feel; a direct UIManager read would return at once.
            Await.condition(() -> polling.get() != null
                    && (polling.get().getState() == Thread.State.TIMED_WAITING
                            || polling.get().getState() == Thread.State.WAITING)
                    && java.util.Arrays.stream(polling.get().getStackTrace())
                            .anyMatch(frame -> frame.getClassName().equals("dev.turboism.ui.host.EdtDispatch")));
            assertFalse(poll.isDone(), "readiness polling must run UIManager reads on the EDT");
            hold.release();
            assertTrue(poll.get(5, TimeUnit.SECONDS), "poll must find the installed look-and-feel");
        }
    }

    @Test
    void pollingSleepStaysOnTheDaemonWorkerSoTheEdtStaysResponsive() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final PerformanceFpsHookInstaller installer = new InstallerBuilder(
                        recordingInstrumentation(calls, TargetRenderScene.class))
                .lafReadyTimeoutMillis(5_000L)
                .build();
        final AtomicReference<Thread> edtThread = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> edtThread.set(Thread.currentThread()));
        final AtomicReference<Thread> pollThread = new AtomicReference<>();
        final CountDownLatch pollStarted = new CountDownLatch(1);
        final Future<Boolean> poll = workers.submit(() -> {
            pollThread.set(Thread.currentThread());
            pollStarted.countDown();
            return installer.waitForHostLafReady(5_000L);
        });
        assertTrue(pollStarted.await(2, TimeUnit.SECONDS), "poll worker must start");
        assertNotSame(edtThread.get(), pollThread.get(), "poll must run on a non-EDT worker");
        assertTrue(
                awaitPollingSleep(pollThread.get(), 2_000L),
                "polling sleep must be observed on the poll worker's own stack");
        final CountDownLatch edtProbe = new CountDownLatch(1);
        SwingUtilities.invokeLater(edtProbe::countDown);
        assertTrue(edtProbe.await(2, TimeUnit.SECONDS), "EDT must remain responsive while the poll is active");
        assertFalse(poll.isDone(), "poll must remain active while the probe fires");
        poll.cancel(true);
    }

    @Test
    void closeBeforeDeferredPassSkipsTheRetransform() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetRenderScene.class);

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        try {
            installer.install();
            installer.close();
            // Late L&F readiness must not trigger a retransform on a closed hook.
            installCubismLikeLaf();
            awaitDeferredFinished();
            assertFalse(hasRetransform(calls), "no retransform may run after close()");
            assertFalse(installer.isInstalled());
        } finally {
            installer.close();
        }
    }

    @Test
    void closeRestorationStillRetransformsInstrumentedOwners() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetRenderScene.class);

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        installer.install();
        installCubismLikeLaf();
        awaitRetransform(calls, 5_000L);
        assertEquals(1L, retransformCount(calls), "deferred pass must run once before close()");

        installer.close();
        assertFalse(installer.isInstalled());
        assertTrue(
                calls.stream().anyMatch(call -> call.startsWith("remove:")),
                "close() must remove the transformer and observer");
        assertTrue(
                calls.stream()
                        .anyMatch(call -> call.startsWith("retransform:")
                                && !call.startsWith("retransform:" + FPS_DAEMON_THREAD)),
                "close() must retransform instrumented owners back to original bytes on the caller thread");
    }

    @Test
    void delayedInstallDiscoversTargetClassesLoadedAfterConstruction() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final AtomicReference<Class<?>[]> loaded = new AtomicReference<>(new Class<?>[0]);
        final Instrumentation instrumentation = dynamicInstrumentation(
                calls, loaded::get, new CopyOnWriteArrayList<>(), new CopyOnWriteArrayList<>(), classes -> {});

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        try {
            // Target class loads after installer construction (delayed install path).
            loaded.set(new Class<?>[] {TargetRenderScene.class});
            installCubismLikeLaf();
            installer.install();
            awaitRetransform(calls, 5_000L);
            assertEquals(1L, retransformCount(calls), "deferred pass must discover classes loaded after construction");
        } finally {
            installer.close();
        }
    }

    @Test
    void reopenCyclesCreateFreshTransformerAndRetransformTargetsAgain() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final List<ClassFileTransformer> addedTransformers = new CopyOnWriteArrayList<>();
        final List<ClassFileTransformer> removedTransformers = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = dynamicInstrumentation(
                calls,
                () -> new Class<?>[] {TargetRenderScene.class},
                addedTransformers,
                removedTransformers,
                classes -> {});

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        installCubismLikeLaf();
        try {
            // Cycle 1
            installer.install();
            Await.condition(() -> retransformCount(calls) == 1L, Duration.ofSeconds(5));
            installer.close();
            assertFalse(installer.isInstalled());

            // Cycle 2
            installer.install();
            Await.condition(() -> retransformCount(calls) == 2L, Duration.ofSeconds(5));
            installer.close();
            assertFalse(installer.isInstalled());

            assertEquals(2, addedTransformers.size(), "each install cycle must register a transformer");
            assertNotSame(
                    addedTransformers.get(0),
                    addedTransformers.get(1),
                    "reopen cycle must construct a fresh transformer instance");
            assertEquals(
                    addedTransformers,
                    removedTransformers,
                    "each close() must remove the exact transformer registered by its cycle");
        } finally {
            installer.close();
        }
    }

    @Test
    void closeRestoresTargetsLoadedAfterInstall() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final AtomicReference<Class<?>[]> loaded = new AtomicReference<>(new Class<?>[0]);
        final List<Class<?>> closeRetransformed = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = dynamicInstrumentation(
                calls, loaded::get, new CopyOnWriteArrayList<>(), new CopyOnWriteArrayList<>(), classes -> {
                    if (!FPS_DAEMON_THREAD.equals(Thread.currentThread().getName())) {
                        closeRetransformed.addAll(Arrays.asList(classes));
                    }
                });

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        installCubismLikeLaf();
        try {
            installer.install();
            awaitDeferredFinished();
            assertFalse(hasRetransform(calls), "no targets were loaded during the deferred pass");

            // Target loads after install() and deferred pass (on-load instrumentation path).
            loaded.set(new Class<?>[] {TargetRenderScene.class});
            installer.close();
            assertTrue(
                    closeRetransformed.contains(TargetRenderScene.class),
                    "close() must sample live loaded classes and restore targets loaded after install()");
        } finally {
            installer.close();
        }
    }

    @Test
    void concurrentCloseAndInstallSerializeTeardownAndCarrierOwnership() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final List<ClassFileTransformer> addedTransformers = new CopyOnWriteArrayList<>();
        final CountDownLatch closeInRetransform = new CountDownLatch(1);
        final CountDownLatch releaseClose = new CountDownLatch(1);
        final Instrumentation instrumentation = dynamicInstrumentation(
                calls,
                () -> new Class<?>[] {TargetRenderScene.class},
                addedTransformers,
                new CopyOnWriteArrayList<>(),
                classes -> {
                    if (!FPS_DAEMON_THREAD.equals(Thread.currentThread().getName())) {
                        closeInRetransform.countDown();
                        try {
                            assertTrue(releaseClose.await(5, TimeUnit.SECONDS), "close latch must release");
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(interrupted);
                        }
                    }
                });

        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        installCubismLikeLaf();
        try {
            installer.install();
            Await.condition(() -> retransformCount(calls) == 1L, Duration.ofSeconds(5));

            final Future<?> closing = workers.submit(installer::close);
            assertTrue(closeInRetransform.await(5, TimeUnit.SECONDS), "close() must reach retransformAll()");

            final Future<?> reinstalling = workers.submit(installer::install);
            // install() must wait for close() teardown to complete instead of racing on PerformanceProbeCarrier.
            Thread.sleep(50L);
            assertFalse(reinstalling.isDone(), "install() must wait until close() releases lifecycleLock");

            releaseClose.countDown();
            closing.get(5, TimeUnit.SECONDS);
            reinstalling.get(5, TimeUnit.SECONDS);

            assertTrue(installer.isInstalled(), "concurrent install() must succeed after serialized close()");
            Await.condition(() -> retransformCount(calls) == 2L, Duration.ofSeconds(5));
            assertEquals(2, addedTransformers.size());
            assertNotSame(addedTransformers.get(0), addedTransformers.get(1));
        } finally {
            releaseClose.countDown();
            installer.close();
        }
    }

    @Test
    void installRollsBackWhenCarrierIsOwnedByAnotherProbeAndRecoversAfterClear() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetRenderScene.class);
        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();

        final PerformanceProbeCallback foreignCallback = new PerformanceProbeCallback() {
            @Override
            public long enter(final int metricId) {
                return 0L;
            }

            @Override
            public void exit(final int metricId, final long startedNanos) {}
        };
        PerformanceProbeCarrier.install(foreignCallback);
        try {
            assertThrows(IllegalStateException.class, installer::install);
            assertFalse(installer.isInstalled(), "failed install() must roll back installed state");
            assertFalse(calls.contains("add:true"), "failed carrier install must not register transformer");

            // Closing after a failed install must be a no-op and must not clear the foreign carrier owner.
            installer.close();
            assertThrows(IllegalStateException.class, () -> PerformanceProbeCarrier.install(foreignCallback));
        } finally {
            PerformanceProbeCarrier.clear(foreignCallback);
        }

        installCubismLikeLaf();
        try {
            installer.install();
            assertTrue(installer.isInstalled(), "installer must recover cleanly after foreign carrier is cleared");
            awaitRetransform(calls, 5_000L);
            assertEquals(1L, retransformCount(calls));
        } finally {
            installer.close();
        }
    }

    @Test
    void staleDeferredThreadFromClosedCycleDoesNotRunDuringReopenedCycle() throws Exception {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetRenderScene.class);
        final PerformanceFpsHookInstaller installer = new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(5_000L)
                .build();
        try {
            try (EdtHold hold = new EdtHold()) {
                installer.install();
                Await.condition(() -> Thread.getAllStackTraces().entrySet().stream()
                        .anyMatch(entry -> entry.getKey().getName().equals(FPS_DAEMON_THREAD)
                                && Arrays.stream(entry.getValue())
                                        .anyMatch(frame ->
                                                frame.getClassName().equals("dev.turboism.ui.host.EdtDispatch"))));

                installer.close();
                installer.install();
                hold.release();
            }
            installCubismLikeLaf();
            awaitRetransform(calls, 5_000L);
            awaitDeferredFinished();
            assertEquals(
                    1L,
                    retransformCount(calls),
                    "stale deferred thread from closed cycle must not trigger an extra retransform in reopened cycle");
        } finally {
            installer.close();
        }
    }

    private PerformanceFpsHookInstaller newInstaller(
            final Instrumentation instrumentation, final long lafReadyTimeoutMillis) {
        return new InstallerBuilder(instrumentation)
                .lafReadyTimeoutMillis(lafReadyTimeoutMillis)
                .build();
    }

    /**
     * Recording instrumentation: {@code getAllLoadedClasses} returns the test
     * render target so the deferred pass (and close restoration) can be
     * observed through {@code retransformClasses} calls.
     */
    private static Instrumentation recordingInstrumentation(final List<String> calls, final Class<?> targetClass) {
        return dynamicInstrumentation(
                calls,
                () -> new Class<?>[] {targetClass},
                new CopyOnWriteArrayList<>(),
                new CopyOnWriteArrayList<>(),
                classes -> {});
    }

    private static Instrumentation dynamicInstrumentation(
            final List<String> calls,
            final Supplier<Class<?>[]> loadedClasses,
            final List<ClassFileTransformer> addedTransformers,
            final List<ClassFileTransformer> removedTransformers,
            final Consumer<Class<?>[]> onRetransform) {
        return (Instrumentation) Proxy.newProxyInstance(
                PerformanceFpsHookInstallerTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        addedTransformers.add((ClassFileTransformer) arguments[0]);
                        calls.add("add:" + arguments[1]);
                        yield null;
                    }
                    case "removeTransformer" -> {
                        removedTransformers.add((ClassFileTransformer) arguments[0]);
                        calls.add("remove:" + arguments[0].getClass().getSimpleName());
                        yield true;
                    }
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> loadedClasses.get();
                    case "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        // Deferred pass runs on the turboism-fps-laf-ready daemon
                        // thread; close() restoration runs on the caller thread, so
                        // the two are distinguishable in the recorded trace.
                        final Class<?>[] targets = (Class<?>[]) arguments[0];
                        onRetransform.accept(targets);
                        calls.add("retransform:" + Thread.currentThread().getName());
                        yield null;
                    }
                    default -> defaultValue(method.getReturnType());
                });
    }

    /** Binds the exact test target and a bounded L&F-readiness timeout. */
    private final class InstallerBuilder {
        private final Instrumentation instrumentation;
        private long lafReadyTimeoutMillis = 30_000L;

        private InstallerBuilder(final Instrumentation instrumentation) {
            this.instrumentation = instrumentation;
        }

        private InstallerBuilder lafReadyTimeoutMillis(final long timeoutMillis) {
            this.lafReadyTimeoutMillis = timeoutMillis;
            return this;
        }

        private PerformanceFpsHookInstaller build() {
            final String owner = TargetRenderScene.class.getName().replace('.', '/');
            return new PerformanceFpsHookInstaller(
                    instrumentation,
                    null,
                    TargetRenderScene.class.getClassLoader(),
                    List.of(new PerformanceProbeMethodTransformer.Target(
                            owner, "render", "(I)V", PerformanceProbeMetric.RENDER_SCENE)),
                    lafReadyTimeoutMillis);
        }
    }

    private static final String FPS_DAEMON_THREAD = "turboism-fps-laf-ready";

    private static boolean hasRetransform(final List<String> calls) {
        return retransformCount(calls) > 0;
    }

    private static long retransformCount(final List<String> calls) {
        return calls.stream()
                .filter(call -> call.startsWith("retransform:" + FPS_DAEMON_THREAD))
                .count();
    }

    private static void awaitRetransform(final List<String> calls, final long timeoutMillis) {
        Await.condition(() -> hasRetransform(calls), Duration.ofMillis(timeoutMillis));
    }

    private static void awaitDeferredPolling() {
        Await.condition(() -> Thread.getAllStackTraces().entrySet().stream()
                .anyMatch(entry ->
                        entry.getKey().getName().equals(FPS_DAEMON_THREAD) && isPollingSleep(entry.getValue())));
    }

    private static void awaitDeferredFinished() {
        Await.condition(() -> Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.getName().equals(FPS_DAEMON_THREAD) && thread.isAlive()));
    }

    /**
     * Bounded state sampling: waits until the worker is observed sleeping in
     * the readiness poll (TIMED_WAITING with {@code Thread.sleep} on the
     * {@code waitForHostLafReady} stack). No latency threshold is asserted.
     */
    private static boolean awaitPollingSleep(final Thread worker, final long timeoutMillis)
            throws InterruptedException {
        final long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (worker.getState() == Thread.State.TIMED_WAITING && isPollingSleep(worker.getStackTrace())) {
                return true;
            }
            Thread.sleep(5L);
        }
        return false;
    }

    private static boolean isPollingSleep(final StackTraceElement[] stack) {
        boolean awaiting = false;
        boolean waitingInMethod = false;
        for (StackTraceElement element : stack) {
            awaiting |= "java.util.concurrent.CountDownLatch".equals(element.getClassName())
                    && "await".equals(element.getMethodName());
            waitingInMethod |= PerformanceFpsHookInstaller.class.getName().equals(element.getClassName())
                    && "waitForHostLafReady".equals(element.getMethodName());
        }
        return awaiting && waitingInMethod;
    }

    private static void installCubismLikeLaf() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            installLookAndFeel(new TestCubismLightTheme());
            UIManager.put("PanelUI", "javax.swing.plaf.metal.MetalPanelUI");
        });
    }

    private static void installLookAndFeel(final javax.swing.LookAndFeel lookAndFeel) {
        try {
            UIManager.setLookAndFeel(lookAndFeel);
        } catch (UnsupportedLookAndFeelException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Occupies the EDT until {@link #release()}, so EDT-dispatched work can be observed. */
    private static final class EdtHold implements AutoCloseable {
        private final CountDownLatch held = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        private EdtHold() throws Exception {
            SwingUtilities.invokeLater(() -> {
                held.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(held.await(2, TimeUnit.SECONDS), "EDT hold did not start");
        }

        void release() {
            release.countDown();
        }

        @Override
        public void close() {
            release.countDown();
        }
    }

    /**
     * Look-and-feel whose class name trips the FlatLaf detector, so the poll
     * can succeed without a real FlatLaf on the test classpath.
     */
    private static final class TestCubismLightTheme extends javax.swing.LookAndFeel {
        @Override
        public String getName() {
            return "TestCubismLightTheme";
        }

        @Override
        public String getID() {
            return "TestCubismLightTheme";
        }

        @Override
        public String getDescription() {
            return "Stub look and feel for FPS hook install timing tests";
        }

        @Override
        public boolean isNativeLookAndFeel() {
            return false;
        }

        @Override
        public boolean isSupportedLookAndFeel() {
            return true;
        }

        @Override
        public UIDefaults getDefaults() {
            return new UIDefaults();
        }
    }

    /** Class used as the retransform target owner; loaded by the test classloader. */
    static final class TargetRenderScene {
        void render(final int frame) {}
    }

    private static Object defaultValue(final Class<?> type) {
        return Stubs.defaultValue(type);
    }

    /** The declared reviewed generation of one reviewed artifact. */
    private static String generation(final HostArtifactDigest artifact) {
        return ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
    }
}

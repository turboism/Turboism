package dev.turboism.bootstrap.installer.probe;

import dev.turboism.adapter.cubism.performance.NativePerformanceProbeBridge;
import dev.turboism.adapter.cubism.performance.PerformanceFpsHook;
import dev.turboism.adapter.cubism.performance.PerformanceProbeMethodTransformer;
import dev.turboism.adapter.cubism.performance.PerformanceProbeMetric;
import dev.turboism.adapter.cubism.performance.PerformanceProbeRecorder;
import dev.turboism.adapter.cubism.performance.PerformanceProbeTargets;
import dev.turboism.bootstrap.carrier.PerformanceProbeCallback;
import dev.turboism.bootstrap.carrier.PerformanceProbeCarrier;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.ui.appearance.SwingFlatLafHostOperations;
import java.beans.PropertyChangeListener;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.UIDefaults;
import javax.swing.UIManager;

/**
 * FPS counting hook for the preview agent: bytecode-instruments the Cubism
 * renderScene entry (unified with the validation probe — same carrier,
 * transformer, bridge, and recorder, mounted with the plugin lifecycle).
 *
 * <p>Install mounts the transformer via {@link VerifiedInstall} and enables
 * RENDER_SCENE counting for the whole host session; classes loaded later are
 * instrumented on load. Close removes the transformer and retransforms every
 * instrumented class, which restores the original JVM definition. Unsupported
 * host artifacts are rejected in the constructor.
 */
public final class PerformanceFpsHookInstaller implements PerformanceFpsHook {

    private static final Admission ADMISSION = new Admission("cubism.performance-fps", PolicyCheck.SKIP, JvmCheck.ANY);

    /**
     * How long the deferred loaded-target retransform waits for the host
     * FlatLaf look-and-feel before it runs anyway: the startup race window
     * only exists early, so a late pass is safe and a timeout must not drop
     * counts.
     */
    static final long LAF_READY_TIMEOUT_MILLIS = 30_000L;

    private final Instrumentation instrumentation;
    private final Path hostArtifact;
    private final ClassLoader hostClassLoader;
    private final List<PerformanceProbeMethodTransformer.Target> targets;
    private final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
    private final AtomicBoolean installed = new AtomicBoolean();
    private final Object lifecycleLock = new Object();
    private VerifiedInstall<List<PerformanceProbeMethodTransformer.Target>> hook;
    private PerformanceProbeCallback activeCallback;
    private long lifecycleGeneration;
    private Thread deferredRetransformThread;
    private final long lafReadyTimeoutMillis;

    /**
     * Creates a new {@code PerformanceFpsHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the host artifact
     * @param hostClassLoader the host class loader
     * @throws Exception if the operation fails with {@code Exception}
     */
    public PerformanceFpsHookInstaller(
            final Instrumentation instrumentation, final Path hostArtifact, final ClassLoader hostClassLoader)
            throws Exception {
        this(instrumentation, hostArtifact, hostClassLoader, java.util.Optional.empty());
    }

    /**
     * Same admission as {@link #PerformanceFpsHookInstaller(Instrumentation, Path, ClassLoader)}
     * plus a compatibility fallback: when the artifact digest is not a reviewed
     * build but the host bound its declared reviewed generation, targets are
     * keyed by that generation's reviewed bytecode contract.
     *
     * @param admittedGeneration the generation the resolution bound to the
     *     declared version, empty unless the host is declared-generation-bound
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @throws Exception if the operation fails
     */
    public PerformanceFpsHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final java.util.Optional<String> admittedGeneration)
            throws Exception {
        this(
                instrumentation,
                hostArtifact,
                hostClassLoader,
                fpsTargets(HostArtifactDigestCache.cached(hostArtifact), admittedGeneration),
                LAF_READY_TIMEOUT_MILLIS);
    }

    private static List<PerformanceProbeMethodTransformer.Target> fpsTargets(
            final HostArtifactDigest digest, final java.util.Optional<String> admittedGeneration) {
        final java.util.Optional<String> reviewedVersion = ReviewedHostArtifacts.cubismVersionOf(digest);
        if (reviewedVersion.isPresent()) {
            return fpsTargetsForVersion(reviewedVersion.orElseThrow());
        }
        if (admittedGeneration.isPresent()) {
            return fpsTargetsForVersion(admittedGeneration.orElseThrow());
        }
        throw new IllegalArgumentException("unsupported Cubism artifact for FPS counting"
                + " (expected a reviewed Cubism artifact; got size=" + digest.size()
                + " sha256=" + digest.sha256() + ")");
    }

    /**
     * Resolves FPS counting targets for an admitted Cubism version.
     *
     * <p>Reads the per-generation {@code renderScene} selector from {@link PerformanceProbeTargets}.</p>
     * @param cubismVersion the cubismVersion
     * @return the result
     */
    public static List<PerformanceProbeMethodTransformer.Target> fpsTargetsForVersion(final String cubismVersion) {
        if (ReviewedHostArtifacts.reviewedCubismVersions().contains(cubismVersion)) {
            return PerformanceProbeTargets.renderSceneTargets(cubismVersion);
        }
        throw new IllegalArgumentException("unsupported Cubism version for FPS counting: " + cubismVersion);
    }

    /**
     * Wiring seam shared with the reviewed-artifact constructor: binds exact
     * targets and a bounded L&amp;F-readiness timeout. The artifact parameter is
     * only used for protection-domain filtering and may be {@code null} in
     * tests.
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param targets the targets
     * @param lafReadyTimeoutMillis the lafReadyTimeoutMillis
     */
    public PerformanceFpsHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final List<PerformanceProbeMethodTransformer.Target> targets,
            final long lafReadyTimeoutMillis) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostArtifact = hostArtifact;
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.targets = List.copyOf(targets);
        this.lafReadyTimeoutMillis = lafReadyTimeoutMillis;
    }

    /**
     * FPS counting targets for one reviewed host artifact, keyed by the reviewed
     * version the digest belongs to rather than the digest itself. Unreviewed
     * artifacts fail closed.
     * @param digest the digest
     * @return the result
     */
    public static List<PerformanceProbeMethodTransformer.Target> fpsTargetsFor(final HostArtifactDigest digest) {
        return fpsTargets(digest, java.util.Optional.empty());
    }

    @Override
    public void install() {
        synchronized (lifecycleLock) {
            if (!installed.compareAndSet(false, true)) return;
            if (!instrumentation.isRetransformClassesSupported()) {
                installed.set(false);
                throw new IllegalStateException("Class retransformation is unavailable.");
            }
            final PerformanceProbeCallback mounted = new PerformanceProbeCallback() {
                @Override
                public long enter(final int metricId) {
                    return NativePerformanceProbeBridge.enter(recorder, metricId);
                }

                @Override
                public void exit(final int metricId, final long startedNanos) {
                    NativePerformanceProbeBridge.exit(recorder, metricId, startedNanos);
                }
            };
            final PerformanceProbeMethodTransformer activeTransformer =
                    new PerformanceProbeMethodTransformer(hostClassLoader, hostArtifact, targets);
            final AtomicBoolean carrierOwned = new AtomicBoolean();
            final WeaveSpec<List<PerformanceProbeMethodTransformer.Target>> spec = new WeaveSpec<>(
                    ADMISSION,
                    "performance FPS",
                    ctx -> Optional.of(targets),
                    new WeavePlan<>(
                            (resolvedTargets, source) -> resolvedTargets.stream()
                                    .map(PerformanceProbeMethodTransformer.Target::ownerInternalName)
                                    .distinct()
                                    .map(owner -> WeaveTarget.onLoad(owner, activeTransformer, -1, () -> 0, () -> null))
                                    .toList(),
                            WeavePlan.PostCheck.NONE),
                    (resolvedTargets, ctx) -> BridgeLayer.NONE,
                    new WeaveEffects<>() {
                        @Override
                        public void withdrawn(
                                final VerifiedInstall<List<PerformanceProbeMethodTransformer.Target>> closingHook) {
                            if (carrierOwned.get()) {
                                PerformanceProbeCarrier.disable();
                            }
                        }
                    });
            final InstallContext context = hostArtifact != null
                    ? InstallContext.of(instrumentation, hostArtifact, hostClassLoader)
                    : InstallContext.withoutArtifact(instrumentation, hostClassLoader);
            boolean completed = false;
            try {
                PerformanceProbeCarrier.install(mounted);
                carrierOwned.set(true);
                PerformanceProbeCarrier.enable(PerformanceProbeMetric.RENDER_SCENE.mask());
                final VerifiedInstall.Attempt<List<PerformanceProbeMethodTransformer.Target>> attempt =
                        VerifiedInstall.install(spec, context);
                if (!(attempt
                        instanceof
                        VerifiedInstall.Attempt.Installed<List<PerformanceProbeMethodTransformer.Target>>
                                installedAttempt)) {
                    throw new IllegalStateException(VerifiedInstall.refusedMessage("performance FPS"));
                }
                final VerifiedInstall<List<PerformanceProbeMethodTransformer.Target>> activeHook =
                        installedAttempt.hook();
                activeHook.restoreLoadedLazyTargetsOnClose();
                hook = activeHook;
                activeCallback = mounted;
                final long generation = ++lifecycleGeneration;
                deferredRetransformThread = deferLoadedTargetRetransform(generation, activeHook, activeTransformer);
                completed = true;
            } catch (RuntimeException runtime) {
                throw runtime;
            } catch (Exception failure) {
                throw new IllegalStateException("performance FPS hook installation failed", failure);
            } finally {
                if (!completed) {
                    if (carrierOwned.compareAndSet(true, false)) {
                        PerformanceProbeCarrier.disable();
                        PerformanceProbeCarrier.clear(mounted);
                    }
                    hook = null;
                    activeCallback = null;
                    deferredRetransformThread = null;
                    installed.set(false);
                }
            }
        }
    }

    /**
     * Defers the loaded-target retransform until the host FlatLaf
     * look-and-feel is installed: the S3 synchronous pass ran during early
     * startup (getAllLoadedClasses scan + retransform) and disturbed Cubism
     * 5.2.03 EDT window construction (279 "no ComponentUI class" errors).
     * The transformer stays registered immediately, so classes loaded after
     * {@code install()} are instrumented on load and counts are never lost;
     * the deferred pass only covers classes that were already loaded before
     * registration. It runs exactly once on a daemon thread (EDT-dispatched
     * readiness reads, sleeps on the daemon thread) and still runs after the
     * timeout — the startup race window is gone by then, and a late pass is
     * preferable to a lost count.
     */
    private Thread deferLoadedTargetRetransform(
            final long generation,
            final VerifiedInstall<List<PerformanceProbeMethodTransformer.Target>> activeHook,
            final PerformanceProbeMethodTransformer activeTransformer) {
        final Thread thread = new Thread(
                () -> {
                    waitForHostLafReady(lafReadyTimeoutMillis);
                    synchronized (lifecycleLock) {
                        if (!installed.get() || lifecycleGeneration != generation || hook != activeHook) {
                            return; // closed or superseded before the deferred pass ran
                        }
                        try {
                            activeHook.retransformLoadedLazyTargets(activeTransformer.wovenOwners());
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            // Fail-open diagnostic: on-load instrumentation keeps
                            // counting; only pre-install loaded classes are missed.
                            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                    "performance", "FPS counting hook deferred retransform failed safely", failure);
                        } finally {
                            if (deferredRetransformThread == Thread.currentThread()) {
                                deferredRetransformThread = null;
                            }
                        }
                    }
                },
                "turboism-fps-laf-ready");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /**
     * Waits for host FlatLaf readiness (EDT-dispatched reads, S1 pattern) via
     * {@link UIManager} and {@link UIDefaults} property-change events; returns
     * when ready or the timeout elapses. Package-private for focused tests.
     * @param timeoutMillis the timeoutMillis
     * @return the result
     */
    public boolean waitForHostLafReady(final long timeoutMillis) {
        if (isHostLafReadySafely()) {
            return true;
        }
        if (timeoutMillis <= 0L) {
            return false;
        }
        final CountDownLatch ready = new CountDownLatch(1);
        final PropertyChangeListener listener = event -> {
            if (ready.getCount() > 0L && isHostLafReadySafely()) {
                ready.countDown();
            }
        };
        final UIDefaults defaults = UIManager.getDefaults();
        UIManager.addPropertyChangeListener(listener);
        defaults.addPropertyChangeListener(listener);
        try {
            if (isHostLafReadySafely()) {
                return true;
            }
            return ready.await(timeoutMillis, TimeUnit.MILLISECONDS) || isHostLafReadySafely();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            UIManager.removePropertyChangeListener(listener);
            defaults.removePropertyChangeListener(listener);
        }
    }

    private static boolean isHostLafReadySafely() {
        try {
            return SwingFlatLafHostOperations.isHostLafReady();
        } catch (RuntimeException ignored) {
            // UIManager may not be ready while the host boots.
            return false;
        }
    }

    @Override
    public boolean isInstalled() {
        return installed.get();
    }

    @Override
    public long renderSceneCalls() {
        return recorder.renderSceneCalls();
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (!installed.compareAndSet(true, false)) return;
            lifecycleGeneration++;
            final VerifiedInstall<List<PerformanceProbeMethodTransformer.Target>> activeHook = hook;
            final PerformanceProbeCallback mountedCallback = activeCallback;
            final Thread deferred = deferredRetransformThread;
            if (deferred != null) {
                deferred.interrupt();
            }
            hook = null;
            activeCallback = null;
            deferredRetransformThread = null;
            try {
                if (activeHook != null) {
                    try {
                        activeHook.close();
                    } catch (RuntimeException failure) {
                        throw new IllegalStateException("performance FPS hook bytecode restoration failed", failure);
                    }
                }
            } finally {
                if (mountedCallback != null) {
                    PerformanceProbeCarrier.disable();
                    PerformanceProbeCarrier.clear(mountedCallback);
                }
            }
        }
    }
}

package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTarget;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTransformer;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact admission, dependency verification and restoration for the test-only
 * skipped-frame upload elision experiment. Two host classes are rewritten —
 * the float wrapper {@code mesh/a/b} and the integer/index wrapper
 * {@code mesh/a/c}, each inside {@code b(GL2ES2,int)}. The bridge reads
 * {@code a.a.i()}, {@code <wrapper>.b()} and {@code shader/A.a(Buffer)}; every
 * such dependency body is verified against the official artifact before any
 * rewrite. On close {@link VerifiedInstall} removes each transformer and retransforms
 * each wrapper so the JVM restores its original definition.
 *
 * <p>Composition: the transform touches only {@code mesh/a/*}; the
 * uniform-location hooks target {@code shader/GShader}, {@code shader/A} and
 * JOGL classes, and the glGetError elision targets {@code shader/A.a(GL,String,Z)}
 * — a different method on a class this experiment does not rewrite, so the
 * dependency check on {@code shader/A.a(Buffer)} still sees the official body
 * under either of those transforms. The two experiments remain disjoint.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}: one target per wrapper, both retransformed
 * in one call and both restored on close. The validation mode never consults the startup policy —
 * the harness owns its gate — while the production mode keeps the kill switch.</p>
 */
public final class VerifiedSkippedFrameUploadElisionInstaller implements AutoCloseable {

    /** Operator kill-switch id checked through the startup hook policy. */
    public static final String HOOK_ID = "cubism.render.upload-elision";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The validation-mode row: the harness's system property is the only switch. */
    private static final Admission VALIDATION_ADMISSION =
            new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    /** Each wrapper transformer rewrites exactly one site; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores both rewritten wrappers; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 2;

    private static final String INT_BUFFER_RETURN_DESCRIPTOR = "()Ljava/nio/IntBuffer;";
    private static final String BOOLEAN_RETURN_DESCRIPTOR = "()Z";
    private static final String BUFFER_RETURN_DESCRIPTOR = "()Ljava/nio/Buffer;";
    private static final String BUFFER_SIZE_DESCRIPTOR = "(Ljava/nio/Buffer;)J";

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    SkippedFrameUploadElisionTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(SkippedFrameUploadElisionTarget.OWNERS);
                        owners.add(SkippedFrameUploadElisionTarget.BASE_OWNER);
                        owners.add(target.sizeOwner());
                        return owners;
                    },
                    target -> {
                        final List<ReviewedHostContract.MethodSignatureSpec> required = new ArrayList<>();
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                SkippedFrameUploadElisionTarget.BASE_OWNER,
                                SkippedFrameUploadElisionTarget.BUFFER_NAME_METHOD,
                                INT_BUFFER_RETURN_DESCRIPTOR));
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                SkippedFrameUploadElisionTarget.BASE_OWNER,
                                SkippedFrameUploadElisionTarget.DIRTY_METHOD,
                                BOOLEAN_RETURN_DESCRIPTOR));
                        for (final String owner : SkippedFrameUploadElisionTarget.OWNERS) {
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    owner,
                                    SkippedFrameUploadElisionTarget.PAYLOAD_BUFFER_METHOD,
                                    BUFFER_RETURN_DESCRIPTOR));
                        }
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                target.sizeOwner(),
                                SkippedFrameUploadElisionTarget.PAYLOAD_SIZE_METHOD,
                                BUFFER_SIZE_DESCRIPTOR));
                        return required;
                    },
                    SkippedFrameUploadElisionTarget::sizeOwner);

    private final InstallContext context;
    private final boolean production;
    private SkippedFrameUploadElisionBridge bridge;
    private final VerifiedHookHandle<SkippedFrameUploadElisionTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(VerifiedInstall.refusedMessage("upload elision")));

    /**
     * Creates a new {@code VerifiedSkippedFrameUploadElisionInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedSkippedFrameUploadElisionInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        this(InstallContext.of(instrumentation, artifact, loader), false);
    }

    /**
     * Creates a new {@code VerifiedSkippedFrameUploadElisionInstaller} instance.
     *
     * @param context the context
     * @param production the production
     */
    public VerifiedSkippedFrameUploadElisionInstaller(final InstallContext context, final boolean production) {
        this.context = context;
        this.production = production;
    }

    /**
     * Admits a host archive whose target classes and method signatures match a reviewed contract.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(
            final Path artifact,
            final dev.turboism.config.RuntimeStartupConfig config,
            final boolean requested,
            final int jvm) {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvm, () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    /**
     * Digest-keyed admission overload retained for parity matrix tests.
     *
     * @param digest the digest
     * @param config the config
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(
            final HostArtifactDigest digest,
            final dev.turboism.config.RuntimeStartupConfig config,
            final boolean requested,
            final int jvm) {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                jvm,
                () -> SkippedFrameUploadElisionTarget.of(digest).isPresent());
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<SkippedFrameUploadElisionTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedSkippedFrameUploadElisionInstaller::targets,
            VerifiedSkippedFrameUploadElisionInstaller::guardsProven);

    private WeaveSpec<SkippedFrameUploadElisionTarget> spec() {
        return new WeaveSpec<SkippedFrameUploadElisionTarget>(
                production ? ADMISSION : VALIDATION_ADMISSION,
                "upload elision",
                VerifiedSkippedFrameUploadElisionInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    bridge = new SkippedFrameUploadElisionBridge(launch.hostLoader(), production, target.sizeOwner());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<SkippedFrameUploadElisionTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, SkippedFrameUploadElisionTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final SkippedFrameUploadElisionTarget target, final WeaveSource source)
            throws Exception {
        final List<WeaveTarget> targets = new ArrayList<>(SkippedFrameUploadElisionTarget.OWNERS.size());
        final Map<String, byte[]> referenceBytesByOwner = new HashMap<>();
        final Map<String, Class<?>> loadedByOwner = new HashMap<>();
        final List<Class<?>> loadedCaptureTargets = new ArrayList<>();
        for (final String owner : SkippedFrameUploadElisionTarget.OWNERS) {
            final byte[] referenceBytes = source.referenceBytes(owner);
            referenceBytesByOwner.put(owner, referenceBytes);
            final SkippedFrameUploadElisionTransformer transformer =
                    new SkippedFrameUploadElisionTransformer(source.loader(), source.artifact(), referenceBytes, owner);
            targets.add(
                    source.target(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
            recordLoadedIfPresent(source, owner, loadedByOwner, loadedCaptureTargets);
        }
        recordLoadedIfPresent(source, SkippedFrameUploadElisionTarget.BASE_OWNER, loadedByOwner, loadedCaptureTargets);
        recordLoadedIfPresent(source, target.sizeOwner(), loadedByOwner, loadedCaptureTargets);
        final Map<Class<?>, byte[]> observed = loadedCaptureTargets.isEmpty()
                ? Map.of()
                : VerifiedHookInstallerSupport.captureLoadedBytes(
                        source.instrumentation(),
                        loadedCaptureTargets,
                        "upload elision class unmodifiable",
                        "upload elision dependency inspection absent",
                        null);
        final Map<String, ReviewedMethodShape.ClassShapes> referenceShapesByOwner = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();
        verify(
                source,
                loadedByOwner,
                observed,
                referenceBytesByOwner,
                referenceShapesByOwner,
                observedShapesByType,
                SkippedFrameUploadElisionTarget.BASE_OWNER,
                SkippedFrameUploadElisionTarget.BUFFER_NAME_METHOD,
                "()Ljava/nio/IntBuffer;");
        verify(
                source,
                loadedByOwner,
                observed,
                referenceBytesByOwner,
                referenceShapesByOwner,
                observedShapesByType,
                SkippedFrameUploadElisionTarget.BASE_OWNER,
                SkippedFrameUploadElisionTarget.DIRTY_METHOD,
                "()Z");
        for (final String owner : SkippedFrameUploadElisionTarget.OWNERS) {
            verify(
                    source,
                    loadedByOwner,
                    observed,
                    referenceBytesByOwner,
                    referenceShapesByOwner,
                    observedShapesByType,
                    owner,
                    SkippedFrameUploadElisionTarget.PAYLOAD_BUFFER_METHOD,
                    "()Ljava/nio/Buffer;");
        }
        verify(
                source,
                loadedByOwner,
                observed,
                referenceBytesByOwner,
                referenceShapesByOwner,
                observedShapesByType,
                target.sizeOwner(),
                SkippedFrameUploadElisionTarget.PAYLOAD_SIZE_METHOD,
                "(Ljava/nio/Buffer;)J");
        return targets;
    }

    private static void recordLoadedIfPresent(
            final WeaveSource source,
            final String owner,
            final Map<String, Class<?>> loadedByOwner,
            final List<Class<?>> loadedCaptureTargets)
            throws Exception {
        if (!loadedByOwner.containsKey(owner)) {
            final Class<?> loaded = source.loadedOrNull(owner);
            loadedByOwner.put(owner, loaded);
            if (loaded != null) {
                loadedCaptureTargets.add(loaded);
            }
        }
    }

    private static void verify(
            final WeaveSource source,
            final Map<String, Class<?>> loadedByOwner,
            final Map<Class<?>, byte[]> observed,
            final Map<String, byte[]> referenceBytesByOwner,
            final Map<String, ReviewedMethodShape.ClassShapes> referenceShapesByOwner,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType,
            final String owner,
            final String method,
            final String descriptor)
            throws Exception {
        ReviewedMethodShape.ClassShapes referenceShapes = referenceShapesByOwner.get(owner);
        if (referenceShapes == null) {
            byte[] referenceBytes = referenceBytesByOwner.get(owner);
            if (referenceBytes == null) {
                referenceBytes = source.referenceBytes(owner);
                referenceBytesByOwner.put(owner, referenceBytes);
            }
            referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
            referenceShapesByOwner.put(owner, referenceShapes);
        }
        final List<String> expected = referenceShapes.read(method, descriptor);
        if (expected == null) {
            throw new IllegalStateException("upload elision dependency body mismatch: " + owner + "." + method);
        }
        final Class<?> loadedType = loadedByOwner.get(owner);
        if (loadedType != null) {
            final byte[] actual = observed.get(loadedType);
            if (actual == null) {
                throw new IllegalStateException("upload elision dependency inspection absent: " + loadedType.getName());
            }
            ReviewedMethodShape.ClassShapes observedShapes = observedShapesByType.get(loadedType);
            if (observedShapes == null) {
                observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
                observedShapesByType.put(loadedType, observedShapes);
            }
            if (!expected.equals(observedShapes.read(method, descriptor))) {
                throw new IllegalStateException("upload elision dependency body mismatch: " + owner + "." + method);
            }
        }
    }

    /** Each wrapper must guard exactly two upload call sites, not merely match one method. */
    private static String guardsProven(final List<WeaveTarget> targets) {
        for (final WeaveTarget target : targets) {
            final int guarded = target.transformer(SkippedFrameUploadElisionTransformer.class)
                    .guarded();
            if (guarded != 2) {
                return "guarded=" + guarded + " in " + target.displayName();
            }
        }
        return null;
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not a reviewed upload-elision host
     * @throws Exception when registration, retransformation or the match proof fails
     */
    public synchronized void install() throws Exception {
        handle.installOnceWoven(() -> VerifiedInstall.bind(spec(), context));
    }

    /**
     * Guarded upload call sites across both rewritten wrappers.
     *
     * @return the result
     */
    public int sites() {
        int total = 0;
        for (final WeaveTarget target : handle.get().targets()) {
            total += target.transformer(SkippedFrameUploadElisionTransformer.class)
                    .guarded();
        }
        return total;
    }

    @Override
    public synchronized void close() {
        if (!handle.bound()) return;
        final Map<String, Long> stats = bridge.snapshot();
        try {
            handle.close();
        } catch (RuntimeException | Error failure) {
            log(stats, false);
            throw failure;
        }
        log(stats, handle.restored());
    }

    private static void log(final Map<String, Long> stats, final boolean restored) {
        RuntimeDiagnostics.info(
                "bootstrap",
                "TURBOISM_UPLOAD_ELISION closed elided=" + stats.get("elided")
                        + " passed=" + stats.get("passed") + " calls=" + stats.get("calls")
                        + " clears=" + stats.get("clears") + reportTail(stats)
                        + " restored=" + restored);
    }

    /** Pass-reason, per-kind and content-mode counters for the close marker. */
    private static String reportTail(final Map<String, Long> stats) {
        return " contextClears=" + stats.get("contextClears")
                + " nonSkippedClears=" + stats.get("nonSkippedClears")
                + " lifecycleClears=" + stats.get("lifecycleClears")
                + " exceptionClears=" + stats.get("exceptionClears")
                + " observerFailures=" + stats.get("observerFailures")
                + " floatElided=" + stats.get("floatElided")
                + " floatPassed=" + stats.get("floatPassed")
                + " indexElided=" + stats.get("indexElided")
                + " indexPassed=" + stats.get("indexPassed")
                + " passGate=" + stats.get("passGate")
                + " passNoBaseline=" + stats.get("passNoBaseline")
                + " passSize=" + stats.get("passSize")
                + " passBuffer=" + stats.get("passBuffer")
                + " passRegion=" + stats.get("passRegion")
                + " passContent=" + stats.get("passContent")
                + " compares=" + stats.get("compares")
                + " compareNanos=" + stats.get("compareNanos")
                + " contentElided=" + stats.get("contentElided")
                + " snapshotBytes=" + stats.get("snapshotBytes")
                + " snapshotBytesPeak=" + stats.get("snapshotBytesPeak")
                + " entries=" + stats.get("entries")
                + " peakEntries=" + stats.get("peakEntries")
                + " capacity=" + stats.get("capacity")
                + " failedInserts=" + stats.get("failedInserts")
                + " grows=" + stats.get("grows");
    }

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
    }
}

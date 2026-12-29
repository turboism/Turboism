package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTarget;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.HookEnvironment;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.NativeOptimizationPolicy;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.VerifiedHookHandle;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveEffects;
import dev.turboism.bootstrap.WeavePlan;
import dev.turboism.bootstrap.WeaveSource;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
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

    static final WeavePlan<SkippedFrameUploadElisionTarget> PLAN = WeavePlan.parallelPrepare(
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

    /**
     * Declares the buffer-base, wrapper and size-owner classes verified during installation so the
     * phase pass can pre-capture their loaded bytes in a single batch.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = InstallContext.of(environment);
        final boolean validation =
                NativeOptimizationPolicy.validationMode(SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY);
        final Admission admission = validation ? VALIDATION_ADMISSION : ADMISSION;
        if (!VerifiedInstall.admits(admission, context.policy(), true, context.jvmFeature(), () -> true)) {
            return List.of();
        }
        final Optional<SkippedFrameUploadElisionTarget> resolved = resolve(context);
        if (resolved.isEmpty()) {
            return List.of();
        }
        final List<Class<?>> targets = new ArrayList<>(SkippedFrameUploadElisionTarget.OWNERS.size() + 2);
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                context.instrumentation(),
                VerifiedHookInstallerSupport.loadClassForPrecapture(
                        context.hostLoader(), SkippedFrameUploadElisionTarget.BASE_OWNER));
        for (final String owner : SkippedFrameUploadElisionTarget.OWNERS) {
            VerifiedHookInstallerSupport.addPrecaptureClass(
                    targets,
                    context.instrumentation(),
                    VerifiedHookInstallerSupport.loadClassForPrecapture(context.hostLoader(), owner));
        }
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                context.instrumentation(),
                VerifiedHookInstallerSupport.loadClassForPrecapture(
                        context.hostLoader(), resolved.get().sizeOwner()));
        return targets;
    }

    private static List<WeaveTarget> targets(final SkippedFrameUploadElisionTarget target, final WeaveSource source)
            throws Exception {
        final List<WeaveTarget> targets = new ArrayList<>(SkippedFrameUploadElisionTarget.OWNERS.size());
        final List<Class<?>> wrapperTypes = new ArrayList<>(SkippedFrameUploadElisionTarget.OWNERS.size());
        final Map<Class<?>, byte[]> referenceBytesByType = new HashMap<>();
        for (final String owner : SkippedFrameUploadElisionTarget.OWNERS) {
            final Class<?> type = source.load(owner);
            wrapperTypes.add(type);
            final byte[] referenceBytes = source.referenceBytes(type);
            referenceBytesByType.put(type, referenceBytes);
            final SkippedFrameUploadElisionTransformer transformer =
                    new SkippedFrameUploadElisionTransformer(source.loader(), source.artifact(), referenceBytes, owner);
            targets.add(WeaveTarget.single(
                    type, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
        }
        final Class<?> base = source.load(SkippedFrameUploadElisionTarget.BASE_OWNER);
        final Class<?> sizeOwner = source.load(target.sizeOwner());
        final List<Class<?>> captureTargets = new ArrayList<>(wrapperTypes.size() + 2);
        captureTargets.add(base);
        captureTargets.addAll(wrapperTypes);
        captureTargets.add(sizeOwner);
        final Map<Class<?>, byte[]> observed = VerifiedHookInstallerSupport.captureLoadedBytes(
                source.instrumentation(),
                captureTargets,
                "upload elision class unmodifiable",
                "upload elision dependency inspection absent",
                null);
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();
        verify(
                source,
                base,
                observed.get(base),
                referenceBytesByType,
                referenceShapesByType,
                observedShapesByType,
                SkippedFrameUploadElisionTarget.BASE_OWNER,
                SkippedFrameUploadElisionTarget.BUFFER_NAME_METHOD,
                "()Ljava/nio/IntBuffer;");
        verify(
                source,
                base,
                observed.get(base),
                referenceBytesByType,
                referenceShapesByType,
                observedShapesByType,
                SkippedFrameUploadElisionTarget.BASE_OWNER,
                SkippedFrameUploadElisionTarget.DIRTY_METHOD,
                "()Z");
        for (int index = 0; index < SkippedFrameUploadElisionTarget.OWNERS.size(); index++) {
            final String owner = SkippedFrameUploadElisionTarget.OWNERS.get(index);
            final Class<?> type = wrapperTypes.get(index);
            verify(
                    source,
                    type,
                    observed.get(type),
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType,
                    owner,
                    SkippedFrameUploadElisionTarget.PAYLOAD_BUFFER_METHOD,
                    "()Ljava/nio/Buffer;");
        }
        verify(
                source,
                sizeOwner,
                observed.get(sizeOwner),
                referenceBytesByType,
                referenceShapesByType,
                observedShapesByType,
                target.sizeOwner(),
                SkippedFrameUploadElisionTarget.PAYLOAD_SIZE_METHOD,
                "(Ljava/nio/Buffer;)J");
        return targets;
    }

    private static void verify(
            final WeaveSource source,
            final Class<?> type,
            final byte[] actual,
            final Map<Class<?>, byte[]> referenceBytesByType,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType,
            final String owner,
            final String method,
            final String descriptor)
            throws Exception {
        if (actual == null) {
            throw new IllegalStateException("upload elision dependency inspection absent: " + type.getName());
        }
        ReviewedMethodShape.ClassShapes referenceShapes = referenceShapesByType.get(type);
        if (referenceShapes == null) {
            byte[] referenceBytes = referenceBytesByType.get(type);
            if (referenceBytes == null) {
                referenceBytes = source.referenceBytes(type);
                referenceBytesByType.put(type, referenceBytes);
            }
            referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
            referenceShapesByType.put(type, referenceShapes);
        }
        ReviewedMethodShape.ClassShapes observedShapes = observedShapesByType.get(type);
        if (observedShapes == null) {
            observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
            observedShapesByType.put(type, observedShapes);
        }
        final List<String> expected = referenceShapes.read(method, descriptor);
        if (expected == null || !expected.equals(observedShapes.read(method, descriptor))) {
            throw new IllegalStateException("upload elision dependency body mismatch: " + owner + "." + method);
        }
    }

    /** Each wrapper must guard exactly two upload call sites, not merely match one method. */
    private static String guardsProven(final List<WeaveTarget> targets) {
        for (final WeaveTarget target : targets) {
            final int guarded = target.transformer(SkippedFrameUploadElisionTransformer.class)
                    .guarded();
            if (guarded != 2) {
                return "guarded=" + guarded + " in " + target.type().getName();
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

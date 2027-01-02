package dev.turboism.bootstrap.installer.mesh;

import dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionBridge;
import dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionTarget;
import dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionTransformer;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.adapter.cubism.weaving.ReviewedMethodShape;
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
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.HostBindingTable;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact admission, dependency verification, weaving and restoration for the
 * skipped-frame {@code GMesh2.setup} elision.
 *
 * <p>Only the reviewed {@link SkippedFrameMeshSetupElisionTarget#OWNER} setup
 * method is rewritten. The bridge reads the persistent buffer base's protected
 * dirty flag and the frame's {@code GL3} context; every such dependency body is
 * verified against the official artifact before any rewrite. On close
 * {@link VerifiedInstall} removes the transformer and retransforms the class so the
 * JVM restores its original definition.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * target, its setup-shape gate and its dependency-body proof.</p>
 */
public final class VerifiedSkippedFrameMeshSetupElisionInstaller implements AutoCloseable {

    /** Operator kill-switch id checked through the startup hook policy. */
    public static final String HOOK_ID = "cubism.render.mesh-setup-elision";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The one setup method this hook rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final HostBindingTable.Table BINDINGS = HostBindingTable.load("skipped-frame-mesh-setup");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    SkippedFrameMeshSetupElisionTarget::forReviewedVersion,
                    List.of(
                            SkippedFrameMeshSetupElisionTarget.OWNER,
                            SkippedFrameMeshSetupElisionTarget.FRAME_OWNER,
                            SkippedFrameMeshSetupElisionTarget.BASE_OWNER),
                    List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    SkippedFrameMeshSetupElisionTarget.OWNER,
                                    SkippedFrameMeshSetupElisionTarget.METHOD,
                                    SkippedFrameMeshSetupElisionTarget.DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    SkippedFrameMeshSetupElisionTarget.FRAME_OWNER,
                                    SkippedFrameMeshSetupElisionTarget.FRAME_METHOD,
                                    SkippedFrameMeshSetupElisionTarget.FRAME_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    SkippedFrameMeshSetupElisionTarget.BASE_OWNER,
                                    SkippedFrameMeshSetupElisionTarget.DIRTY_METHOD,
                                    SkippedFrameMeshSetupElisionTarget.DIRTY_DESCRIPTOR)),
                    HOOK_ID);

    private final InstallContext context;
    private SkippedFrameMeshSetupElisionBridge bridge;
    private final VerifiedHookHandle<SkippedFrameMeshSetupElisionTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("mesh setup elision")));

    /**
     * Creates a new {@code VerifiedSkippedFrameMeshSetupElisionInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedSkippedFrameMeshSetupElisionInstaller(final InstallContext context) {
        this.context = context;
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
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvm) {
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
            final RuntimeStartupConfig config,
            final boolean requested,
            final int jvm) {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                jvm,
                () -> SkippedFrameMeshSetupElisionTarget.of(digest).isPresent());
    }

    /**
     * Admission for one launch, including the reviewed generation the compatibility binding declared.
     *
     * <p>The generation branch reaches the same resolution {@link #resolve} performs, so a
     * compatibility-bound host is admitted exactly when this installer could bind its contract. The
     * shared gate runs first, so a refused launch never opens the artifact.</p>
     *
     * @param context the launch facts for this attempt
     * @return whether the installer's reviewed contract admits the host
     */
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedSkippedFrameMeshSetupElisionInstaller::resolve);
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<SkippedFrameMeshSetupElisionTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedSkippedFrameMeshSetupElisionInstaller::targets,
            VerifiedSkippedFrameMeshSetupElisionInstaller::guardProven);

    private WeaveSpec<SkippedFrameMeshSetupElisionTarget> spec() {
        return new WeaveSpec<SkippedFrameMeshSetupElisionTarget>(
                ADMISSION,
                "mesh setup elision",
                VerifiedSkippedFrameMeshSetupElisionInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    bridge = new SkippedFrameMeshSetupElisionBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<SkippedFrameMeshSetupElisionTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, SkippedFrameMeshSetupElisionTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final SkippedFrameMeshSetupElisionTarget target, final WeaveSource source)
            throws Exception {
        final byte[] reference = source.referenceBytes(SkippedFrameMeshSetupElisionTarget.OWNER);
        final ReviewedMethodShape.ClassShapes entryReferenceShapes =
                ReviewedMethodShape.inspectClass(reference, SkippedFrameMeshSetupElisionTarget.OWNER);
        if (!SkippedFrameMeshSetupElisionTarget.hasReviewedSetupShape(entryReferenceShapes.read(
                SkippedFrameMeshSetupElisionTarget.METHOD, SkippedFrameMeshSetupElisionTarget.DESCRIPTOR))) {
            throw new IllegalStateException("GMesh2.setup shape is not the reviewed version-compatible body");
        }
        final SkippedFrameMeshSetupElisionTransformer transformer =
                new SkippedFrameMeshSetupElisionTransformer(source.loader(), source.artifact(), reference);
        final Map<String, Class<?>> loadedByOwner = new HashMap<>();
        final List<Class<?>> loadedCaptureTargets = new ArrayList<>(3);
        recordLoadedIfPresent(
                source, SkippedFrameMeshSetupElisionTarget.FRAME_OWNER, loadedByOwner, loadedCaptureTargets);
        recordLoadedIfPresent(
                source, SkippedFrameMeshSetupElisionTarget.BASE_OWNER, loadedByOwner, loadedCaptureTargets);
        recordLoadedIfPresent(source, SkippedFrameMeshSetupElisionTarget.OWNER, loadedByOwner, loadedCaptureTargets);
        final Map<Class<?>, byte[]> observed = loadedCaptureTargets.isEmpty()
                ? Map.of()
                : VerifiedHookInstallerSupport.captureLoadedBytes(
                        source.instrumentation(),
                        loadedCaptureTargets,
                        "mesh setup elision class unmodifiable",
                        "mesh setup elision dependency inspection absent",
                        null);
        final Map<String, ReviewedMethodShape.ClassShapes> referenceShapesByOwner = new HashMap<>();
        referenceShapesByOwner.put(SkippedFrameMeshSetupElisionTarget.OWNER, entryReferenceShapes);
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();
        verifyMethod(
                source,
                loadedByOwner,
                observed,
                referenceShapesByOwner,
                observedShapesByType,
                SkippedFrameMeshSetupElisionTarget.FRAME_OWNER,
                SkippedFrameMeshSetupElisionTarget.FRAME_METHOD,
                SkippedFrameMeshSetupElisionTarget.FRAME_DESCRIPTOR);
        verifyMethod(
                source,
                loadedByOwner,
                observed,
                referenceShapesByOwner,
                observedShapesByType,
                SkippedFrameMeshSetupElisionTarget.BASE_OWNER,
                SkippedFrameMeshSetupElisionTarget.DIRTY_METHOD,
                SkippedFrameMeshSetupElisionTarget.DIRTY_DESCRIPTOR);
        verifyMethod(
                source,
                loadedByOwner,
                observed,
                referenceShapesByOwner,
                observedShapesByType,
                SkippedFrameMeshSetupElisionTarget.BASE_OWNER,
                SkippedFrameMeshSetupElisionTarget.NAME_METHOD,
                SkippedFrameMeshSetupElisionTarget.NAME_DESCRIPTOR);
        for (final String getter : SkippedFrameMeshSetupElisionTarget.BUFFER_GETTERS) {
            final String descriptor = BINDINGS.bindingCandidates(getter).get(0).descriptor();
            verifyMethod(
                    source,
                    loadedByOwner,
                    observed,
                    referenceShapesByOwner,
                    observedShapesByType,
                    SkippedFrameMeshSetupElisionTarget.OWNER,
                    getter,
                    descriptor);
        }
        return List.of(source.target(
                SkippedFrameMeshSetupElisionTarget.OWNER,
                transformer,
                EXPECTED_MATCHES,
                transformer::matches,
                transformer::failure));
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

    private static void verifyMethod(
            final WeaveSource source,
            final Map<String, Class<?>> loadedByOwner,
            final Map<Class<?>, byte[]> observed,
            final Map<String, ReviewedMethodShape.ClassShapes> referenceShapesByOwner,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType,
            final String owner,
            final String method,
            final String descriptor)
            throws Exception {
        ReviewedMethodShape.ClassShapes referenceShapes = referenceShapesByOwner.get(owner);
        if (referenceShapes == null) {
            referenceShapes = ReviewedMethodShape.inspectClass(source.referenceBytes(owner), owner);
            referenceShapesByOwner.put(owner, referenceShapes);
        }
        final List<String> expected = referenceShapes.read(method, descriptor);
        if (expected == null) {
            throw new IllegalStateException("mesh setup elision dependency body mismatch: " + owner + "." + method);
        }
        final Class<?> loadedType = loadedByOwner.get(owner);
        if (loadedType != null) {
            final byte[] actual = observed.get(loadedType);
            if (actual == null) {
                throw new IllegalStateException(
                        "mesh setup elision dependency inspection absent: " + loadedType.getName());
            }
            ReviewedMethodShape.ClassShapes observedShapes = observedShapesByType.get(loadedType);
            if (observedShapes == null) {
                observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
                observedShapesByType.put(loadedType, observedShapes);
            }
            if (!expected.equals(observedShapes.read(method, descriptor))) {
                throw new IllegalStateException("mesh setup elision dependency body mismatch: " + owner + "." + method);
            }
        }
    }

    /** The rewrite must guard exactly one setup entry, not merely match the method. */
    private static String guardProven(final List<WeaveTarget> targets) {
        final int guarded = targets.get(0)
                .transformer(SkippedFrameMeshSetupElisionTransformer.class)
                .guarded();
        return guarded == 1 ? null : "guarded=" + guarded;
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not a reviewed mesh-setup host
     * @throws Exception when registration, retransformation or the match proof fails
     */
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
    }

    /**
     * Rewritten setup entry guards so far (one per admitted class).
     *
     * @return the result
     */
    public int sites() {
        return handle.get()
                .targets()
                .get(0)
                .transformer(SkippedFrameMeshSetupElisionTransformer.class)
                .guarded();
    }

    /**
     * Live work counts for the close marker; empty until this attempt built its bridge.
     *
     * @return the result
     */
    public Map<String, Long> snapshot() {
        return bridge == null ? Map.of() : bridge.snapshot();
    }

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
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
                "TURBOISM_MESH_SETUP_ELISION closed elided=" + stats.get("elided")
                        + " passed=" + stats.get("passed") + " calls=" + stats.get("calls")
                        + " skippedCalls=" + stats.get("skippedCalls")
                        + " passNotSkipped=" + stats.get("passNotSkipped")
                        + " passContext=" + stats.get("passContext")
                        + " passNoBaseline=" + stats.get("passNoBaseline")
                        + " passDirty=" + stats.get("passDirty")
                        + " completions=" + stats.get("completions")
                        + " failures=" + stats.get("failures")
                        + " observerFailures=" + stats.get("observerFailures")
                        + " contextChanges=" + stats.get("contextChanges")
                        + " tracked=" + stats.get("tracked")
                        + " restored=" + restored);
    }
}

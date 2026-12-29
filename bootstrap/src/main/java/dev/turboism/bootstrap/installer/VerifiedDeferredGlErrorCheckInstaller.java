package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.DeferredGlErrorAccessors;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckBridge;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTarget;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTransformer;
import dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTransformer;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationLifecycleTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeFactory;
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
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.HostArtifactDigest;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact deferred GL error-check admission and restoration for the production
 * {@code launcher.mesaGlThread} option. Two host classes are rewritten by one transformer: the
 * shader error-check helper (its {@code glGetError} site becomes a deferred
 * checkpoint) and the render-scope owner (every {@code render3d} return
 * consults the armed frame-end report). Reference bytecode comes from the
 * official artifact; when the upstream uniform-location lifecycle transform
 * is installed, the composed shapes it produces over the same reference bytes
 * are admitted explicitly via a private probe — never by trusting observed
 * chain output. On close {@link VerifiedInstall} removes the transformer and retransforms each
 * class so the JVM restores its pre-weave definition.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}. One transformer declared against two
 * classes is registered once and retransforms both in one call, so the composed shape it accepts
 * covers the whole rewrite set; on close, removing the transformer and retransforming both owners
 * replays the upstream chain over the original bytes.</p>
 */
public final class VerifiedDeferredGlErrorCheckInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.render.mesa-gl-thread";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The transformer's matched sites across both rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 2;

    /** The close proof restores both rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 2;

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    DeferredGlErrorCheckTarget::forReviewedVersion,
                    target -> List.of(target.errorOwner(), target.frameOwner()),
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.errorOwner(),
                                    DeferredGlErrorCheckTarget.ERROR_METHOD,
                                    DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.frameOwner(),
                                    DeferredGlErrorCheckTarget.FRAME_METHOD,
                                    DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR)),
                    target -> List.of(target.errorOwner(), target.frameOwner()));

    static final WeaveSpec<DeferredGlErrorCheckTarget> SPEC = buildSpec(false);
    static final WeaveSpec<DeferredGlErrorCheckTarget> STANDALONE_SPEC = buildSpec(true);

    private final InstallContext context;
    private final boolean standalone;
    private final VerifiedHookHandle<DeferredGlErrorCheckTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("deferred error check")));

    /**
     * Creates a new {@code VerifiedDeferredGlErrorCheckInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedDeferredGlErrorCheckInstaller(final InstallContext context) {
        this(context, false);
    }

    /**
     * Creates a new {@code VerifiedDeferredGlErrorCheckInstaller} instance.
     *
     * @param context the context
     * @param standalone the standalone
     */
    public VerifiedDeferredGlErrorCheckInstaller(final InstallContext context, final boolean standalone) {
        this.context = context;
        this.standalone = standalone;
    }

    private static WeaveSpec<DeferredGlErrorCheckTarget> buildSpec(final boolean standaloneMode) {
        final BridgeFactory<DeferredGlErrorCheckTarget> bridges = standaloneMode
                ? (target, launch) -> {
                    final DeferredGlErrorCheckBridge bridge = new DeferredGlErrorCheckBridge(launch.hostLoader());
                    return BridgeLayer.of(
                            () -> {
                                if (GlGetErrorElisionTransformer.isInstalled(
                                        launch.hostLoader(), target.errorOwner())) {
                                    throw new IllegalStateException(
                                            "deferred error check excludes the test-only elision");
                                }
                                bridge.install();
                            },
                            bridge);
                }
                : (target, launch) -> BridgeLayer.of(
                        () -> {
                            final String seamFailure = NativeOptimizationPolicy.uniformSeamPrepareFailure();
                            if (seamFailure != null) {
                                throw new SeamRefusalException(seamFailure);
                            }
                            if (GlGetErrorElisionTransformer.isInstalled(launch.hostLoader(), target.errorOwner())) {
                                throw new IllegalStateException("deferred error check excludes the test-only elision");
                            }
                        },
                        () -> {});
        return new WeaveSpec<>(
                ADMISSION,
                "deferred error check",
                VerifiedDeferredGlErrorCheckInstaller::resolve,
                WeavePlan.parallelPrepare(
                        (target, source) -> targets(target, source, standaloneMode), WeavePlan.PostCheck.NONE),
                bridges,
                WeaveEffects.none());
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
                () -> DeferredGlErrorCheckTarget.of(digest).isPresent());
    }

    /**
     * Admission for one launch, including structural contract resolution.
     *
     * @param context the launch facts for this attempt
     * @return whether the installer's reviewed contract admits the host
     */
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedDeferredGlErrorCheckInstaller::resolve);
    }

    private static Optional<DeferredGlErrorCheckTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, DeferredGlErrorCheckTarget::forReviewedVersion);
    }

    /**
     * Declares the reviewed error and frame owners verified during installation so the phase pass
     * can pre-capture their loaded bytes in a single batch.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = InstallContext.of(environment);
        if (!VerifiedInstall.admits(ADMISSION, context.policy(), true, context.jvmFeature(), () -> true)) {
            return List.of();
        }
        final Optional<DeferredGlErrorCheckTarget> resolved = resolve(context);
        if (resolved.isEmpty()) {
            return List.of();
        }
        final DeferredGlErrorCheckTarget target = resolved.get();
        final List<Class<?>> targets = new ArrayList<>(2);
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                context.instrumentation(),
                VerifiedHookInstallerSupport.loadClassForPrecapture(context.hostLoader(), target.errorOwner()));
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                context.instrumentation(),
                VerifiedHookInstallerSupport.loadClassForPrecapture(context.hostLoader(), target.frameOwner()));
        return targets;
    }

    /** Refusal thrown during sequential prepare when composed mode observes a missing or unready uniform seam. */
    public static final class SeamRefusalException extends IllegalStateException {
        /** Reason detail for this refusal. */
        private final String reason;

        SeamRefusalException(final String reason) {
            super("deferred error check refused: " + reason);
            this.reason = reason;
        }

        /**
         * Executes {@code reason}.
         *
         * @return the result
         */
        public String reason() {
            return reason;
        }
    }

    private static List<WeaveTarget> targets(
            final DeferredGlErrorCheckTarget target, final WeaveSource source, final boolean standaloneMode)
            throws Exception {
        final Class<?> errorType = source.load(target.errorOwner());
        final Class<?> frameType = source.load(target.frameOwner());
        if (GlGetErrorElisionTransformer.isInstalled(source.loader(), target.errorOwner())) {
            // The test-only elision already consumed the error-check site;
            // deferred checking is the production replacement, not a stacking
            // mode, so the pair stays mutually exclusive.
            throw new IllegalStateException("deferred error check excludes the test-only elision");
        }
        // The frame-end report needs the host logger and GLException shape the
        // bridge binds lazily; refuse admission up front when they are absent.
        if (DeferredGlErrorAccessors.resolve(source.loader()) == null) {
            throw new IllegalStateException("deferred error check report path absent");
        }
        final byte[] errorReference = source.referenceBytes(errorType);
        final byte[] frameReference = source.referenceBytes(frameType);
        final DeferredGlErrorCheckTransformer transformer = new DeferredGlErrorCheckTransformer(
                source.loader(), source.artifact(), errorReference, frameReference, target, standaloneMode);
        final List<String> errorComposed = standaloneMode
                ? null
                : composedShape(
                        source,
                        errorReference,
                        UniformLocationLifecycleTransformer.Role.ERROR,
                        target.version(),
                        errorType,
                        target.errorOwner(),
                        DeferredGlErrorCheckTarget.ERROR_METHOD,
                        DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR);
        if (errorComposed != null) {
            transformer.acceptComposedShape(target.errorOwner(), errorComposed);
        }
        final List<String> frameComposed = standaloneMode
                ? null
                : composedShape(
                        source,
                        frameReference,
                        UniformLocationLifecycleTransformer.Role.FRAME,
                        target.version(),
                        frameType,
                        target.frameOwner(),
                        DeferredGlErrorCheckTarget.FRAME_METHOD,
                        DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR);
        if (frameComposed != null) {
            transformer.acceptComposedShape(target.frameOwner(), frameComposed);
        }
        final Map<Class<?>, byte[]> observed = VerifiedHookInstallerSupport.captureLoadedBytes(
                source.instrumentation(),
                List.of(errorType, frameType),
                "deferred-check class unmodifiable",
                "deferred-check capture absent",
                null);
        verify(
                errorType,
                observed.get(errorType),
                errorReference,
                target.errorOwner(),
                DeferredGlErrorCheckTarget.ERROR_METHOD,
                DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR,
                errorComposed);
        verify(
                frameType,
                observed.get(frameType),
                frameReference,
                target.frameOwner(),
                DeferredGlErrorCheckTarget.FRAME_METHOD,
                DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR,
                frameComposed);
        return List.of(
                new WeaveTarget(errorType, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(frameType, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    /**
     * Runs the upstream lifecycle transform over the attested reference bytes
     * and reads back the exact method shape it produces — the input this
     * transform observes when that hook is installed. {@code null} when the
     * upstream rewrite does not apply; only the official shape is then
     * admitted. The shape is derived, never trusted from chain output.
     */
    private static List<String> composedShape(
            final WeaveSource source,
            final byte[] reference,
            final UniformLocationLifecycleTransformer.Role role,
            final String editorVersion,
            final Class<?> type,
            final String owner,
            final String method,
            final String descriptor) {
        try {
            final var probe = new UniformLocationLifecycleTransformer(
                    source.loader(), source.artifact(), reference, role, editorVersion);
            final byte[] output = probe.transform(
                    type.getModule(),
                    source.loader(),
                    type.getName().replace('.', '/'),
                    null,
                    type.getProtectionDomain(),
                    reference);
            return output == null
                    ? null
                    : ReviewedMethodShape.inspectClass(output, owner).read(method, descriptor);
        } catch (Exception | LinkageError failure) {
            return null;
        }
    }

    private static void verify(
            final Class<?> type,
            final byte[] actual,
            final byte[] reference,
            final String owner,
            final String method,
            final String descriptor,
            final List<String> composed) {
        if (actual == null) {
            throw new IllegalStateException("deferred-check capture absent: " + type.getName());
        }
        final ReviewedMethodShape.ClassShapes officialShapes = ReviewedMethodShape.inspectClass(reference, owner);
        final ReviewedMethodShape.ClassShapes observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
        final List<String> official = officialShapes.read(method, descriptor);
        final List<String> observed = observedShapes.read(method, descriptor);
        if (official == null || observed == null || (!official.equals(observed) && !observed.equals(composed))) {
            throw new IllegalStateException("deferred-check body mismatch: " + owner);
        }
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalArgumentException when the artifact is not a reviewed deferred-check host
     * @throws Exception when registration, retransformation or the match proof fails
     */
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(standalone ? STANDALONE_SPEC : SPEC, context));
    }

    /**
     * Returns the reviewed target description for the install marker log.
     *
     * @return the result
     */
    public String targetDescription() {
        final DeferredGlErrorCheckTarget target = handle.get().contract();
        return target.errorOwner() + "." + DeferredGlErrorCheckTarget.ERROR_METHOD
                + DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR + " + "
                + target.frameOwner() + "." + DeferredGlErrorCheckTarget.FRAME_METHOD
                + DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR;
    }

    @Override
    public synchronized void close() {
        handle.close();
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

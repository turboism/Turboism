package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.lineupload.LineRendererUploadSplitBridge;
import dev.turboism.adapter.cubism.optimization.lineupload.LineRendererUploadSplitTarget;
import dev.turboism.adapter.cubism.optimization.lineupload.LineRendererUploadSplitTransformer;
import dev.turboism.config.RuntimeStartupConfig;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact-host admission, rewrite and verified restoration for the line-renderer upload split.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * target and its dependency-member proof.</p>
 */
final class VerifiedLineRendererUploadSplitInstaller implements AutoCloseable {

    static final String HOOK_ID = "cubism.render.line-renderer-upload-split";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    /** The one split method this hook rewrites; pinned by {@code WeaveSpecTest}. */
    static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    static final int EXPECTED_OWNERS = 1;

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    LineRendererUploadSplitTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(LineRendererUploadSplitTarget.OWNER);
                        for (final LineRendererUploadSplitTarget.Dep dep : LineRendererUploadSplitTarget.DEPENDENCIES) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> {
                        final List<ReviewedHostContract.MethodSignatureSpec> required = new ArrayList<>();
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                LineRendererUploadSplitTarget.OWNER,
                                LineRendererUploadSplitTarget.METHOD,
                                LineRendererUploadSplitTarget.DESCRIPTOR));
                        for (final LineRendererUploadSplitTarget.Dep dep : LineRendererUploadSplitTarget.DEPENDENCIES) {
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()));
                        }
                        return required;
                    },
                    ignored -> HOOK_ID);

    private final InstallContext context;
    private LineRendererUploadSplitBridge bridge;
    private final VerifiedHookHandle<LineRendererUploadSplitTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("line-renderer upload split")));

    VerifiedLineRendererUploadSplitInstaller(final InstallContext context) {
        this.context = context;
    }

    /** Admits a host archive whose target classes and method signatures match a reviewed contract. */
    static boolean admitted(final Path artifact, final RuntimeStartupConfig config, final boolean requested)
            throws java.io.IOException {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                Runtime.version().feature(),
                () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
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
    static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedLineRendererUploadSplitInstaller::resolve);
    }

    private static Optional<LineRendererUploadSplitTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, LineRendererUploadSplitTarget::forReviewedVersion);
    }

    private WeaveSpec<LineRendererUploadSplitTarget> spec() {
        return new WeaveSpec<LineRendererUploadSplitTarget>(
                ADMISSION,
                "line-renderer upload split",
                VerifiedLineRendererUploadSplitInstaller::resolve,
                new WeavePlan<>(VerifiedLineRendererUploadSplitInstaller::targets, WeavePlan.PostCheck.NONE),
                (target, launch) -> {
                    bridge = new LineRendererUploadSplitBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final LineRendererUploadSplitTarget contract, final WeaveSource source)
            throws Exception {
        final Class<?> target = source.load(LineRendererUploadSplitTarget.OWNER);
        for (final LineRendererUploadSplitTarget.Dep dep : LineRendererUploadSplitTarget.DEPENDENCIES) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        final LineRendererUploadSplitTransformer transformer = new LineRendererUploadSplitTransformer(
                source.loader(), source.artifact(), source.referenceBytes(target));
        return List.of(
                WeaveTarget.single(target, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not a reviewed line-renderer host
     * @throws Exception when registration, retransformation or the match proof fails
     */
    synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
    }

    /** Live work counts for the close marker; empty until this attempt built its bridge. */
    synchronized Map<String, Long> snapshot() {
        return bridge == null ? Map.of() : bridge.snapshot();
    }

    @Override
    public synchronized void close() {
        handle.close();
    }

    boolean restored() {
        return handle.restored();
    }
}

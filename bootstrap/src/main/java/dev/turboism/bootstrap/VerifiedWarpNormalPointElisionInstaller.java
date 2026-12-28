package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.warpdraw.WarpNormalPointElisionTarget;
import dev.turboism.adapter.cubism.optimization.warpdraw.WarpNormalPointElisionTransformer;
import dev.turboism.config.RuntimeStartupConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified disabled outside-of-parent warp control-point elision weave.
 */
final class VerifiedWarpNormalPointElisionInstaller implements VerifiedHookInstaller {

    static final String HOOK_ID = "cubism.deformer.warp-normal-point-elision";

    static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    static final int EXPECTED_MATCHES = 1;

    static final int EXPECTED_OWNERS = 1;

    private static final int EXPECTED_SITES = 1;

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    WarpNormalPointElisionTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(WarpNormalPointElisionTarget.OWNER);
                        for (final WarpNormalPointElisionTarget.MethodDep dep : target.methodDependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    ignored -> List.of(new ReviewedHostContract.MethodSignatureSpec(
                            WarpNormalPointElisionTarget.OWNER,
                            WarpNormalPointElisionTarget.DRAW_NORMAL_POINT_METHOD,
                            WarpNormalPointElisionTarget.DRAW_NORMAL_POINT_DESCRIPTOR)),
                    ignored -> HOOK_ID);

    static final WeaveSpec<WarpNormalPointElisionTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            "warp normal-point elision",
            VerifiedWarpNormalPointElisionInstaller::resolve,
            WeavePlan.parallelPrepare(
                    VerifiedWarpNormalPointElisionInstaller::targets,
                    VerifiedWarpNormalPointElisionInstaller::sitesProven),
            BridgeFactory.none(),
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<WarpNormalPointElisionTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("warp normal-point elision")));

    VerifiedWarpNormalPointElisionInstaller(final InstallContext context) {
        this.context = context;
    }

    /** Admits a host archive whose target classes and method signatures match a reviewed contract. */
    static boolean admitted(final Path artifact, final RuntimeStartupConfig config, final boolean requested)
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                Runtime.version().feature(),
                () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    private static Optional<WarpNormalPointElisionTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, WarpNormalPointElisionTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final WarpNormalPointElisionTarget target, final WeaveSource source)
            throws Exception {
        final Class<?> owner = source.load(WarpNormalPointElisionTarget.OWNER);
        for (final WarpNormalPointElisionTarget.MethodDep dep : target.methodDependencies()) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        for (final WarpNormalPointElisionTarget.FieldDep dep : target.fieldDependencies()) {
            HostMemberVerifier.requireField(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        final WarpNormalPointElisionTransformer transformer = new WarpNormalPointElisionTransformer(
                source.loader(), source.artifact(), source.referenceBytes(owner), target);
        return List.of(
                WeaveTarget.single(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites = targets.get(0)
                .transformer(WarpNormalPointElisionTransformer.class)
                .sites();
        return sites == EXPECTED_SITES ? null : "sites=" + sites;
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedWarpNormalPointElisionInstaller::resolve);
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context);
    }

    @Override
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(SPEC, context));
    }

    @Override
    public synchronized void close() {
        handle.close();
    }

    boolean restored() {
        return handle.restored();
    }
}

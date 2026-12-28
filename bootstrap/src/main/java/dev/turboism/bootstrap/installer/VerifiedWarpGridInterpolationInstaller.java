package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationBridge;
import dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationTarget;
import dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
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
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Exact-host admission, bridge binding, and verified restoration for warp grid interpolation.
 */
public final class VerifiedWarpGridInterpolationInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.deformer.warp-grid-interpolation";

    /** The frozen admission row for this hook. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    /** Three rewritten helper/grid method sites expected on retransformation. */
    public static final int EXPECTED_MATCHES = 3;

    /** Three rewritten host owners restored on close. */
    public static final int EXPECTED_OWNERS = 3;

    private static final String FEATURE_NAME = "warp grid interpolation";
    private static final String DEP_SOURCE_MISMATCH = "warp grid dependency loader/source mismatch";

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    WarpGridInterpolationTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(WarpGridInterpolationTarget.OWNER);
                        owners.add(WarpGridInterpolationTarget.SIMPLE_GRID_OWNER);
                        owners.add(WarpGridInterpolationTarget.BORDER_GRID_OWNER);
                        owners.add(WarpGridInterpolationTarget.BORDER_GRID_ITEM_OWNER);
                        owners.add(WarpGridInterpolationTarget.GRECTF_OWNER);
                        owners.add(WarpGridInterpolationTarget.GVECTOR2_OWNER);
                        for (final WarpGridInterpolationTarget.Dep dep : target.dependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> target.dependencies().stream()
                            .map(dep -> new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()))
                            .toList(),
                    ignored -> HOOK_ID);

    static final WeaveSpec<WarpGridInterpolationTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedWarpGridInterpolationInstaller::resolve,
            WeavePlan.parallelPrepare(VerifiedWarpGridInterpolationInstaller::targets, WeavePlan.PostCheck.NONE),
            (target, context) -> {
                final WarpGridInterpolationBridge bridge = WarpGridInterpolationBridge.open(context.hostLoader());
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<WarpGridInterpolationTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("warp grid interpolation")));

    /**
     * Creates a new {@code VerifiedWarpGridInterpolationInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedWarpGridInterpolationInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Admits a host archive whose target classes and method signatures match a reviewed contract.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @return the result
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(final Path artifact, final RuntimeStartupConfig config, final boolean requested)
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                Runtime.version().feature(),
                () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    private static Optional<WarpGridInterpolationTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, WarpGridInterpolationTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final WarpGridInterpolationTarget target, final WeaveSource source)
            throws Exception {
        final Class<?> owner = source.load(WarpGridInterpolationTarget.OWNER);
        final Class<?> simpleGridOwner = source.load(WarpGridInterpolationTarget.SIMPLE_GRID_OWNER);
        final Class<?> borderGridOwner = source.load(WarpGridInterpolationTarget.BORDER_GRID_OWNER);
        source.load(WarpGridInterpolationTarget.BORDER_GRID_ITEM_OWNER);
        source.load(WarpGridInterpolationTarget.GRECTF_OWNER);
        source.load(WarpGridInterpolationTarget.GVECTOR2_OWNER);
        for (final WarpGridInterpolationTarget.Dep dep : target.dependencies()) {
            final Class<?> depOwner = source.load(dep.owner());
            VerifiedHookInstallerSupport.attestClassSource(
                    depOwner, source.loader(), source.artifact(), DEP_SOURCE_MISMATCH);
            HostMemberVerifier.requireMethod(depOwner, dep.name(), dep.descriptor());
        }
        final WarpGridInterpolationTransformer transformer = new WarpGridInterpolationTransformer(
                source.loader(),
                source.artifact(),
                source.referenceBytes(owner),
                source.referenceBytes(simpleGridOwner),
                source.referenceBytes(borderGridOwner),
                target);
        return List.of(
                WeaveTarget.single(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                WeaveTarget.single(
                        simpleGridOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                WeaveTarget.single(
                        borderGridOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedWarpGridInterpolationInstaller::resolve);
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

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
    }
}

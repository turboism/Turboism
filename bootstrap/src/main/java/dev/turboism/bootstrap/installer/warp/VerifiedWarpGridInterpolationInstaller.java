package dev.turboism.bootstrap.installer.warp;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationBridge;
import dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationTarget;
import dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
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

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<WarpGridInterpolationTarget> SPEC = new WeaveSpec<>(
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
        final String owner = WarpGridInterpolationTarget.OWNER;
        final String simpleGridOwner = WarpGridInterpolationTarget.SIMPLE_GRID_OWNER;
        final String borderGridOwner = WarpGridInterpolationTarget.BORDER_GRID_OWNER;
        source.verifyClass(WarpGridInterpolationTarget.BORDER_GRID_ITEM_OWNER);
        source.verifyClass(WarpGridInterpolationTarget.GRECTF_OWNER);
        source.verifyClass(WarpGridInterpolationTarget.GVECTOR2_OWNER);
        for (final WarpGridInterpolationTarget.Dep dep : target.dependencies()) {
            source.verifyMethod(dep.owner(), dep.name(), dep.descriptor());
        }
        final WarpGridInterpolationTransformer transformer = new WarpGridInterpolationTransformer(
                source.loader(),
                source.artifact(),
                source.referenceBytes(owner),
                source.referenceBytes(simpleGridOwner),
                source.referenceBytes(borderGridOwner),
                target);
        return List.of(
                source.target(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                source.target(
                        simpleGridOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                source.target(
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

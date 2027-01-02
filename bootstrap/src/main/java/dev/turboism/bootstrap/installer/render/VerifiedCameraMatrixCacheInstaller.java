package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.camera.CameraMatrixCacheBridge;
import dev.turboism.adapter.cubism.optimization.camera.CameraMatrixCacheTarget;
import dev.turboism.adapter.cubism.optimization.camera.CameraMatrixCacheTransformer;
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
 * Installs and restores the verified root-camera world-to-camera matrix cache.
 */
public final class VerifiedCameraMatrixCacheInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.render.camera-matrix-cache";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 1;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final int EXPECTED_SITES = 1;

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    CameraMatrixCacheTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(CameraMatrixCacheTarget.CAMERA_OWNER);
                        owners.add(CameraMatrixCacheTarget.MATRIX_OWNER);
                        for (final CameraMatrixCacheTarget.Dep dep : target.dependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    ignored -> List.of(new ReviewedHostContract.MethodSignatureSpec(
                            CameraMatrixCacheTarget.CAMERA_OWNER,
                            CameraMatrixCacheTarget.WORLD_TO_CAMERA_METHOD,
                            CameraMatrixCacheTarget.WORLD_TO_CAMERA_DESCRIPTOR)),
                    ignored -> HOOK_ID);

    private final InstallContext context;
    private final VerifiedHookHandle<CameraMatrixCacheTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("camera matrix cache")));

    /**
     * Creates a new {@code VerifiedCameraMatrixCacheInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedCameraMatrixCacheInstaller(final InstallContext context) {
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
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvm)
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvm, () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<CameraMatrixCacheTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedCameraMatrixCacheInstaller::targets, VerifiedCameraMatrixCacheInstaller::sitesProven);

    private WeaveSpec<CameraMatrixCacheTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "camera matrix cache",
                VerifiedCameraMatrixCacheInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    final CameraMatrixCacheBridge bridge = new CameraMatrixCacheBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<CameraMatrixCacheTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, CameraMatrixCacheTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final CameraMatrixCacheTarget target, final WeaveSource source)
            throws Exception {
        final String cameraOwner = CameraMatrixCacheTarget.CAMERA_OWNER;
        source.verifyClass(CameraMatrixCacheTarget.MATRIX_OWNER);
        for (final CameraMatrixCacheTarget.Dep dep : target.dependencies()) {
            source.verifyMethod(dep.owner(), dep.name(), dep.descriptor());
        }
        final CameraMatrixCacheTransformer transformer = new CameraMatrixCacheTransformer(
                source.loader(), source.artifact(), source.referenceBytes(cameraOwner));
        return List.of(
                source.target(cameraOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites =
                targets.get(0).transformer(CameraMatrixCacheTransformer.class).sites();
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
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedCameraMatrixCacheInstaller::resolve);
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context);
    }

    @Override
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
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

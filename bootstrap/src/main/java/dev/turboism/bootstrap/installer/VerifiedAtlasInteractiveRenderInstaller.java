package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderBridge;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderTarget;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.VerifiedHookHandle;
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
 * Installs and restores the verified interactive Texture Atlas Editor canvas, drag, and viewport
 * optimization weave.
 */
public final class VerifiedAtlasInteractiveRenderInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.textureatlas.interactive-render";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = AtlasInteractiveRenderTarget.EXPECTED_MATCHES;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = AtlasInteractiveRenderTarget.EXPECTED_MATCHES;

    private static final String FEATURE_NAME = "atlas interactive render";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("atlas interactive render");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    AtlasInteractiveRenderTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(target.targetOwners());
                        owners.add(AtlasInteractiveRenderTarget.ROBOT_OWNER);
                        for (final AtlasInteractiveRenderTarget.MethodDep dep : target.methodDependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> {
                        final AtlasInteractiveRenderTarget.Generation gen = target.generation();
                        final List<ReviewedHostContract.MethodSignatureSpec> required = new ArrayList<>();
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                gen.cameraOwner(), gen.wheelZoomMethod(), gen.wheelZoomDescriptor()));
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                AtlasInteractiveRenderTarget.ROBOT_OWNER,
                                gen.robotMoveMethod(),
                                gen.robotMoveDescriptor()));
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                AtlasInteractiveRenderTarget.INSPECTOR_OWNER,
                                gen.inspectorSyncMethod(),
                                AtlasInteractiveRenderTarget.VOID_METHOD_DESCRIPTOR));
                        for (final AtlasInteractiveRenderTarget.MethodDep dep : target.methodDependencies()) {
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()));
                        }
                        return required;
                    },
                    AtlasInteractiveRenderTarget::generation);

    static final WeaveSpec<AtlasInteractiveRenderTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedAtlasInteractiveRenderInstaller::resolve,
            WeavePlan.parallelPrepare(
                    VerifiedAtlasInteractiveRenderInstaller::targets,
                    VerifiedAtlasInteractiveRenderInstaller::sitesProven),
            (target, launch) -> {
                final AtlasInteractiveRenderBridge bridge =
                        new AtlasInteractiveRenderBridge(launch.hostLoader(), target);
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<AtlasInteractiveRenderTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedAtlasInteractiveRenderInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedAtlasInteractiveRenderInstaller(final InstallContext context) {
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

    private static Optional<AtlasInteractiveRenderTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, AtlasInteractiveRenderTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final AtlasInteractiveRenderTarget target, final WeaveSource source)
            throws Exception {
        final AtlasInteractiveRenderTarget.Generation gen = target.generation();
        final Class<?> editLayerOwner = source.load(AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER);
        final Class<?> canvasOwner = source.load(gen.canvasOwner());
        final Class<?> unitPanelOwner = source.load(gen.unitPanelOwner());
        final Class<?> cameraOwner = source.load(gen.cameraOwner());
        final Class<?> scrollDragOwner = source.load(gen.scrollDragOwner());
        final Class<?> inspectorOwner = source.load(AtlasInteractiveRenderTarget.INSPECTOR_OWNER);

        for (final AtlasInteractiveRenderTarget.MethodDep dep : target.methodDependencies()) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        for (final AtlasInteractiveRenderTarget.FieldDep dep : target.fieldDependencies()) {
            HostMemberVerifier.requireField(source.load(dep.owner()), dep.name(), dep.descriptor());
        }

        final AtlasInteractiveRenderTransformer transformer = new AtlasInteractiveRenderTransformer(
                source.loader(),
                source.artifact(),
                target,
                source.referenceBytes(editLayerOwner),
                source.referenceBytes(canvasOwner),
                source.referenceBytes(unitPanelOwner),
                source.referenceBytes(cameraOwner),
                source.referenceBytes(scrollDragOwner),
                source.referenceBytes(inspectorOwner));

        return List.of(
                new WeaveTarget(
                        editLayerOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(canvasOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(
                        unitPanelOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(cameraOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(
                        scrollDragOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(
                        inspectorOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites = targets.get(0)
                .transformer(AtlasInteractiveRenderTransformer.class)
                .sites();
        return sites == AtlasInteractiveRenderTarget.EXPECTED_SITES ? null : VerifiedInstall.SITES_PREFIX + sites;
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedAtlasInteractiveRenderInstaller::resolve);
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

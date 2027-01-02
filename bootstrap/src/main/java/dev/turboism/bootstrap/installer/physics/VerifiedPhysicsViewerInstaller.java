package dev.turboism.bootstrap.installer.physics;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerBridge;
import dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerTarget;
import dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpDeformEditAccelerationInstaller;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Verified admission, dependency verification, bytecode weaving, and restoration for the Physics
 * Settings window render-rate cap and attribute-panel repaint gate.
 */
public final class VerifiedPhysicsViewerInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = VerifiedWarpDeformEditAccelerationInstaller.HOOK_ID;

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = PhysicsViewerTarget.EXPECTED_MATCHES;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = PhysicsViewerTarget.EXPECTED_OWNERS;

    private static final String FEATURE_NAME = "physics viewer";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("physics viewer");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    PhysicsViewerTarget::forReviewedVersion,
                    PhysicsViewerTarget::contractClasses,
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.viewerOwner(),
                                    target.fpsApplyMethod(),
                                    PhysicsViewerTarget.FPS_APPLY_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    PhysicsViewerTarget.GL_PANEL_OWNER,
                                    PhysicsViewerTarget.GL_FPS_SETTER_METHOD,
                                    PhysicsViewerTarget.GL_FPS_SETTER_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.attributePanelOwner(),
                                    target.parameterMapMethod(),
                                    PhysicsViewerTarget.PARAMETER_MAP_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.attributePanelOwner(),
                                    target.parameterSyncMethod(),
                                    PhysicsViewerTarget.PARAMETER_SYNC_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.parameterRowOwner(),
                                    target.rowIdMethod(),
                                    PhysicsViewerTarget.ROW_ID_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.parameterRowOwner(),
                                    target.rowValueGetter(),
                                    PhysicsViewerTarget.ROW_VALUE_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.parameterRowOwner(),
                                    target.rowValueSetter(),
                                    PhysicsViewerTarget.ROW_VALUE_SETTER_DESCRIPTOR)),
                    target -> List.of(target.viewerOwner(), target.attributePanelOwner(), target.fpsApplyMethod()));

    private final InstallContext context;
    private final VerifiedHookHandle<PhysicsViewerTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedPhysicsViewerInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedPhysicsViewerInstaller(final InstallContext context) {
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
        return admitted(artifact, config, requested, Runtime.version().feature());
    }

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvmFeature the jvmFeature
     * @return the result
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvmFeature)
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                jvmFeature,
                () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    /**
     * Admission for one launch, including the reviewed generation the compatibility binding declared.
     *
     * @param context the launch facts for this attempt
     * @return whether the installer's reviewed contract admits the host
     */
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedPhysicsViewerInstaller::resolve);
    }

    private static Optional<PhysicsViewerTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, PhysicsViewerTarget::forReviewedVersion);
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<PhysicsViewerTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedPhysicsViewerInstaller::targets, VerifiedPhysicsViewerInstaller::sitesProven);

    private static WeaveSpec<PhysicsViewerTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedPhysicsViewerInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    final PhysicsViewerBridge bridge = new PhysicsViewerBridge();
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final PhysicsViewerTarget target, final WeaveSource source)
            throws Exception {
        verifyDependencies(target, source);
        final Map<String, byte[]> references = new LinkedHashMap<>();
        for (final String owner : target.rewrittenOwners()) {
            references.put(owner, source.referenceBytes(owner));
        }
        final PhysicsViewerTransformer transformer =
                new PhysicsViewerTransformer(source.loader(), source.artifact(), references, target);
        final List<WeaveTarget> weaveTargets =
                new ArrayList<>(target.rewrittenOwners().size());
        for (final String owner : target.rewrittenOwners()) {
            weaveTargets.add(
                    source.target(owner, transformer, 1, () -> transformer.matchesFor(owner), transformer::failure));
        }
        return weaveTargets;
    }

    private static void verifyDependencies(final PhysicsViewerTarget target, final WeaveSource source)
            throws Exception {
        source.verifyMethod(
                PhysicsViewerTarget.GL_PANEL_OWNER,
                PhysicsViewerTarget.GL_FPS_SETTER_METHOD,
                PhysicsViewerTarget.GL_FPS_SETTER_DESCRIPTOR);
        source.verifyMethod(
                PhysicsViewerTarget.BORDER_PANE_OWNER,
                PhysicsViewerTarget.REPAINT_METHOD,
                PhysicsViewerTarget.REPAINT_DESCRIPTOR);
        final String panelOwner = target.attributePanelOwner();
        source.verifyField(panelOwner, target.parameterRowsField(), PhysicsViewerTarget.PARAMETER_ROWS_DESCRIPTOR);
        source.verifyField(panelOwner, target.borderPaneField(), PhysicsViewerTarget.BORDER_PANE_DESCRIPTOR);
        source.verifyMethod(panelOwner, target.parameterMapMethod(), PhysicsViewerTarget.PARAMETER_MAP_DESCRIPTOR);
        source.verifyMethod(panelOwner, target.parameterSyncMethod(), PhysicsViewerTarget.PARAMETER_SYNC_DESCRIPTOR);
        final String rowOwner = target.parameterRowOwner();
        source.verifyMethod(rowOwner, target.rowIdMethod(), PhysicsViewerTarget.ROW_ID_DESCRIPTOR);
        source.verifyMethod(rowOwner, target.rowValueGetter(), PhysicsViewerTarget.ROW_VALUE_DESCRIPTOR);
        source.verifyMethod(rowOwner, target.rowValueSetter(), PhysicsViewerTarget.ROW_VALUE_SETTER_DESCRIPTOR);
        source.verifyMethod(target.viewerOwner(), target.fpsApplyMethod(), PhysicsViewerTarget.FPS_APPLY_DESCRIPTOR);
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final PhysicsViewerTransformer transformer = targets.get(0).transformer(PhysicsViewerTransformer.class);
        final int actual = transformer.sites();
        final int expected = PhysicsViewerTarget.EXPECTED_TOTAL_SITES;
        return actual == expected ? null : VerifiedInstall.SITES_PREFIX + actual + "/" + expected;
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

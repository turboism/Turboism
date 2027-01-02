package dev.turboism.bootstrap.installer.warp;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.warpdeform.WarpDeformEditBridge;
import dev.turboism.adapter.cubism.optimization.warpdeform.WarpDeformEditTarget;
import dev.turboism.adapter.cubism.optimization.warpdeform.WarpDeformEditTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
import dev.turboism.bootstrap.policy.HookEnvironment;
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
 * Installs and restores verified edit-mode warp deformation, overlay caching, and deform-brush weaves.
 */
public final class VerifiedWarpDeformEditAccelerationInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.deformer.warp-deform-edit-acceleration";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    private static final String FEATURE_NAME = "warp deform edit acceleration";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("warp deform edit acceleration");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    WarpDeformEditTarget::forReviewedVersion,
                    WarpDeformEditTarget::targetClasses,
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    WarpDeformEditTarget.WARP_FORM_OWNER,
                                    WarpDeformEditTarget.REINIT_METHOD,
                                    WarpDeformEditTarget.REINIT_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    WarpDeformEditTarget.WARP_FORM_OWNER,
                                    WarpDeformEditTarget.FORM_IS_INSIDE_METHOD,
                                    WarpDeformEditTarget.FORM_IS_INSIDE_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.updaterOwner(),
                                    WarpDeformEditTarget.UPDATE_MODEL_METHOD,
                                    target.coreUpdateDescriptor()),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.updaterOwner(),
                                    WarpDeformEditTarget.UPDATE_MODEL_METHOD,
                                    target.artMeshAppearanceDescriptor())),
                    target -> List.of(
                            target.targetClasses(),
                            target.coreUpdateDescriptor(),
                            target.artMeshAppearanceDescriptor(),
                            target.overlayOwner(),
                            target.overlayMethodDescriptor()));

    private final InstallContext context;
    private final VerifiedHookHandle<WarpDeformEditTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));
    private ProjectFileLifecycleCoordinator projectFileLifecycle;
    private volatile WarpDeformEditTransformer transformer;
    private WarpDeformEditBridge bridge;

    /**
     * Creates a new {@code VerifiedWarpDeformEditAccelerationInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedWarpDeformEditAccelerationInstaller(final InstallContext context) {
        this(context, null);
    }

    /**
     * Creates a new {@code VerifiedWarpDeformEditAccelerationInstaller} instance.
     *
     * @param context the context
     * @param projectFileLifecycle the projectFileLifecycle
     */
    public VerifiedWarpDeformEditAccelerationInstaller(
            final InstallContext context, final ProjectFileLifecycleCoordinator projectFileLifecycle) {
        this.context = context;
        this.projectFileLifecycle = projectFileLifecycle;
    }

    /**
     * Returns the parallel-prepare weave plan for warp-deform edit acceleration.
     *
     * @return weave plan for this installer
     */
    public WeavePlan<WarpDeformEditTarget> plan() {
        return WeavePlan.parallelPrepare(this::targets, VerifiedWarpDeformEditAccelerationInstaller::sitesProven);
    }

    private WeaveSpec<WarpDeformEditTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedWarpDeformEditAccelerationInstaller::resolve,
                plan(),
                (target, launch) -> {
                    final WarpDeformEditBridge created = new WarpDeformEditBridge(
                            launch.hostLoader(),
                            projectFileLifecycle,
                            this::topologyHooksReady,
                            this::deformerHooksReady,
                            this::glueHooksReady);
                    this.bridge = created;
                    return BridgeLayer.of(created::install, created);
                },
                WeaveEffects.none());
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

    private static Optional<WarpDeformEditTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, WarpDeformEditTarget::forReviewedVersion);
    }

    private List<WeaveTarget> targets(final WarpDeformEditTarget target, final WeaveSource source) throws Exception {
        final Map<String, byte[]> references = new LinkedHashMap<>();
        for (final String internalName : target.targetClasses()) {
            references.put(internalName, source.referenceBytes(internalName));
        }
        final WarpDeformEditTransformer createdTransformer =
                new WarpDeformEditTransformer(source.loader(), source.artifact(), references, target);
        this.transformer = createdTransformer;
        final List<WeaveTarget> weaveTargets =
                new ArrayList<>(target.targetClasses().size());
        for (final String internalName : target.targetClasses()) {
            final int expectedForOwner = createdTransformer.expectedMatchesFor(internalName);
            weaveTargets.add(source.target(
                    internalName,
                    createdTransformer,
                    expectedForOwner,
                    () -> createdTransformer.matchesFor(internalName),
                    createdTransformer::failure));
        }
        return weaveTargets;
    }

    private boolean topologyHooksReady() {
        final WarpDeformEditTransformer active = this.transformer;
        return active != null && active.topologyHooksReady();
    }

    private boolean deformerHooksReady() {
        final WarpDeformEditTransformer active = this.transformer;
        return active != null && active.deformerHooksReady();
    }

    private boolean glueHooksReady() {
        final WarpDeformEditTransformer active = this.transformer;
        return active != null && active.glueHooksReady();
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final WarpDeformEditTransformer transformer = targets.get(0).transformer(WarpDeformEditTransformer.class);
        final int actual = transformer.sites();
        final int expected = transformer.expectedTotalSites();
        return actual == expected ? null : VerifiedInstall.SITES_PREFIX + actual + "/" + expected;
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedWarpDeformEditAccelerationInstaller::resolve);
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
    public synchronized void bind(final HookEnvironment environment) {
        if (environment == null) {
            return;
        }
        environment
                .runtime()
                .map(runtime -> runtime.hostAccess().projectFileLifecycle())
                .ifPresent(this::bindProjectFileLifecycle);
    }

    /**
     * Executes {@code bindProjectFileLifecycle}.
     *
     * @param lifecycle the lifecycle
     */
    public synchronized void bindProjectFileLifecycle(final ProjectFileLifecycleCoordinator lifecycle) {
        if (lifecycle == null) {
            return;
        }
        this.projectFileLifecycle = lifecycle;
        if (bridge != null) {
            bridge.attachProjectFileLifecycle(lifecycle);
        }
    }

    /**
     * Returns whether the weave removed and restored all rewritten classes cleanly.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
    }

    @Override
    public synchronized void close() {
        handle.close();
        bridge = null;
        transformer = null;
    }
}

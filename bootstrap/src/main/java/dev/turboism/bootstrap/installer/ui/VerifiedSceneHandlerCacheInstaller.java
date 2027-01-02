package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.scenehandler.SceneHandlerCacheBridge;
import dev.turboism.adapter.cubism.optimization.scenehandler.SceneHandlerCacheTarget;
import dev.turboism.adapter.cubism.optimization.scenehandler.SceneHandlerCacheTransformer;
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
 * Installs and restores the verified scene mouse-handler traversal cache and selective invalidator.
 */
public final class VerifiedSceneHandlerCacheInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.input.scene-handler-cache";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 3;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 3;

    private static final int EXPECTED_SITES = 8;

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    SceneHandlerCacheTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(SceneHandlerCacheTarget.VIEW_CONTEXT_OWNER);
                        owners.add(SceneHandlerCacheTarget.ENTITIES_OWNER);
                        owners.add(SceneHandlerCacheTarget.COMPONENTS_OWNER);
                        owners.add(SceneHandlerCacheTarget.MOUSE_HANDLER_OWNER);
                        for (final SceneHandlerCacheTarget.Dep dep : target.dependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> {
                        final List<ReviewedHostContract.MethodSignatureSpec> required = new ArrayList<>();
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                SceneHandlerCacheTarget.VIEW_CONTEXT_OWNER,
                                SceneHandlerCacheTarget.INPUT_EVENT_METHOD,
                                SceneHandlerCacheTarget.INPUT_EVENT_DESCRIPTOR));
                        for (final SceneHandlerCacheTarget.Dep dep : target.dependencies()) {
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()));
                        }
                        return required;
                    },
                    ignored -> HOOK_ID);

    private final InstallContext context;
    private final VerifiedHookHandle<SceneHandlerCacheTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("scene handler cache")));

    /**
     * Creates a new {@code VerifiedSceneHandlerCacheInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedSceneHandlerCacheInstaller(final InstallContext context) {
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
    public static final WeavePlan<SceneHandlerCacheTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedSceneHandlerCacheInstaller::targets, VerifiedSceneHandlerCacheInstaller::sitesProven);

    private WeaveSpec<SceneHandlerCacheTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "scene handler cache",
                VerifiedSceneHandlerCacheInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    final SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<SceneHandlerCacheTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, SceneHandlerCacheTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final SceneHandlerCacheTarget target, final WeaveSource source)
            throws Exception {
        final String viewOwner = SceneHandlerCacheTarget.VIEW_CONTEXT_OWNER;
        final String entitiesOwner = SceneHandlerCacheTarget.ENTITIES_OWNER;
        final String componentsOwner = SceneHandlerCacheTarget.COMPONENTS_OWNER;
        source.verifyClass(SceneHandlerCacheTarget.MOUSE_HANDLER_OWNER);
        for (final SceneHandlerCacheTarget.Dep dep : target.dependencies()) {
            source.verifyMethod(dep.owner(), dep.name(), dep.descriptor());
        }
        final SceneHandlerCacheTransformer transformer = new SceneHandlerCacheTransformer(
                source.loader(),
                source.artifact(),
                target,
                source.referenceBytes(viewOwner),
                source.referenceBytes(entitiesOwner),
                source.referenceBytes(componentsOwner));
        return List.of(
                source.target(viewOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                source.target(entitiesOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                source.target(
                        componentsOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites =
                targets.get(0).transformer(SceneHandlerCacheTransformer.class).sites();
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedSceneHandlerCacheInstaller::resolve);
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

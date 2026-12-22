package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTarget;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTransformer;
import dev.turboism.config.RuntimeStartupConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Verified admission, bytecode weaving, bridge lifecycle, and restoration for animation baking
 * acceleration.
 *
 * <p>Installs in {@link HookContributor.Phase#HOST_RESOLVED} after
 * {@code @verified-edit-drag-responsiveness} and {@code @verified-animation-acceleration} so that
 * upstream transformers validate official host shapes while {@link AnimationBakingTransformer}
 * accepts either the unmodified official shape or the upstream composed shape on the four shared
 * timeline/viewport/track methods.</p>
 */
final class VerifiedAnimationBakingInstaller implements AutoCloseable {

    static final String HOOK_ID = "cubism.animation.baking";

    static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    static final int EXPECTED_OWNERS = 7;

    private static final String FEATURE_NAME = "animation baking";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("animation baking");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    AnimationBakingTarget::forReviewedVersion,
                    AnimationBakingTarget::targetClasses,
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER,
                                    target.bakePhysicsMethod(),
                                    AnimationBakingTarget.BAKE_COMMAND_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER,
                                    target.bakeMotionSyncMethod(),
                                    AnimationBakingTarget.BAKE_COMMAND_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER,
                                    AnimationBakingTarget.PAINT_EXE_METHOD,
                                    AnimationAccelerationTarget.paintExeDescriptor()),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.GRAPH_EDITOR_OWNER,
                                    AnimationBakingTarget.PAINT_EXE_METHOD,
                                    AnimationAccelerationTarget.paintExeDescriptor())),
                    target -> List.of(
                            target.bakePhysicsMethod(),
                            target.bakeMotionSyncMethod(),
                            target.sceneBakeMethod(),
                            target.viewportDisplayMethod(),
                            target.targetClasses()));

    private final InstallContext context;
    private final VerifiedHookHandle<AnimationBakingTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    VerifiedAnimationBakingInstaller(final InstallContext context) {
        this.context = context;
    }

    /** Admits a host archive whose target classes and method signatures match a reviewed contract. */
    static boolean admitted(final Path artifact, final RuntimeStartupConfig config, final boolean requested)
            throws IOException {
        return admitted(artifact, config, requested, Runtime.version().feature());
    }

    static boolean admitted(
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
    static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedAnimationBakingInstaller::resolve);
    }

    private static Optional<AnimationBakingTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, AnimationBakingTarget::forReviewedVersion);
    }

    private WeaveSpec<AnimationBakingTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedAnimationBakingInstaller::resolve,
                new WeavePlan<>(
                        VerifiedAnimationBakingInstaller::targets, VerifiedAnimationBakingInstaller::sitesProven),
                (target, launch) ->
                        BridgeLayer.of(() -> AnimationBakingBridge.publish(true), AnimationBakingBridge::unpublish),
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final AnimationBakingTarget target, final WeaveSource source)
            throws Exception {
        final List<String> owners = target.rewrittenOwners();
        final List<Class<?>> loadedClasses = new ArrayList<>(owners.size());
        final Map<String, byte[]> references = new LinkedHashMap<>();
        for (final String internalName : owners) {
            final Class<?> loaded = source.load(internalName);
            loadedClasses.add(loaded);
            references.put(internalName, source.referenceBytes(loaded));
        }
        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(source.loader(), source.artifact(), references, target);
        final List<WeaveTarget> weaveTargets = new ArrayList<>(loadedClasses.size());
        for (int index = 0; index < loadedClasses.size(); index++) {
            final String internalName = owners.get(index);
            final Class<?> loaded = loadedClasses.get(index);
            weaveTargets.add(WeaveTarget.single(
                    loaded, transformer, 1, () -> transformer.matchesFor(internalName), transformer::failure));
        }
        return weaveTargets;
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final AnimationBakingTransformer transformer = targets.get(0).transformer(AnimationBakingTransformer.class);
        final int actual = transformer.transformedSites();
        final int expected = transformer.expectedTotalSites();
        return actual == expected ? null : VerifiedInstall.SITES_PREFIX + actual + "/" + expected;
    }

    synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
    }

    boolean restored() {
        return handle.restored();
    }

    @Override
    public synchronized void close() {
        handle.close();
    }
}

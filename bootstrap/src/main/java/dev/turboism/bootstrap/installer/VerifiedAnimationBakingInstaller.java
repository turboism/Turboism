package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTransformer;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTarget;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTransformer;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.HookContributor;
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
public final class VerifiedAnimationBakingInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.animation.baking";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 8;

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
                                    AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER,
                                    AnimationBakingTarget.UPDATE_TRACK_GROUP_FOR_FA_METHOD,
                                    updateTrackInstanceForFaDescriptor(target)),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER,
                                    AnimationBakingTarget.PAINT_EXE_METHOD,
                                    AnimationAccelerationTarget.paintExeDescriptor()),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.GRAPH_EDITOR_OWNER,
                                    AnimationBakingTarget.PAINT_EXE_METHOD,
                                    AnimationAccelerationTarget.paintExeDescriptor()),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER,
                                    target.viewportDisplayMethod(),
                                    EditDragResponsivenessTarget.DISPLAY_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.PARAMETER_EFFECT_OWNER,
                                    AnimationBakingTarget.PARAM_TRACK_BY_SOURCE_METHOD,
                                    AnimationBakingTarget.PARAM_TRACK_BY_SOURCE_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.PARAMETER_EFFECT_OWNER,
                                    AnimationBakingTarget.PARAM_TRACK_BY_ID_METHOD,
                                    AnimationBakingTarget.PARAM_TRACK_BY_ID_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.EFFECT_MANAGER_OWNER,
                                    AnimationBakingTarget.EFFECT_MANAGER_GET_ATTR_METHOD,
                                    AnimationBakingTarget.EFFECT_MANAGER_GET_ATTR_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.PARAMETER_SET_OWNER,
                                    AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD,
                                    AnimationBakingTarget.PARAM_SET_COPY_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationBakingTarget.PARAMETER_SET_OWNER,
                                    AnimationBakingTarget.PARAM_SET_COPY_BY_ID_METHOD,
                                    AnimationBakingTarget.PARAM_SET_COPY_DESCRIPTOR)),
                    target -> List.of(
                            target.bakePhysicsMethod(),
                            target.bakeMotionSyncMethod(),
                            updateTrackInstanceForFaDescriptor(target),
                            target.viewportDisplayMethod(),
                            target.targetClasses()));

    private static String updateTrackInstanceForFaDescriptor(final AnimationBakingTarget target) {
        return AnimationAccelerationTarget.forReviewedVersion(target.version())
                .orElseThrow(() -> new IllegalStateException(
                        "missing animation acceleration contract for reviewed Cubism " + target.version()))
                .updateTrackInstanceForFaDescriptor();
    }

    private final InstallContext context;
    private final VerifiedHookHandle<AnimationBakingTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedAnimationBakingInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedAnimationBakingInstaller(final InstallContext context) {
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedAnimationBakingInstaller::resolve);
    }

    private static Optional<AnimationBakingTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, AnimationBakingTarget::forReviewedVersion);
    }

    static final WeavePlan<AnimationBakingTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedAnimationBakingInstaller::targets, VerifiedAnimationBakingInstaller::sitesProven);

    private WeaveSpec<AnimationBakingTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedAnimationBakingInstaller::resolve,
                PLAN,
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
        final AnimationBakingTransformer transformer = new AnimationBakingTransformer(
                source.loader(), source.artifact(), references, target, buildComposedShapes(references, target));
        final List<WeaveTarget> weaveTargets = new ArrayList<>(loadedClasses.size());
        for (int index = 0; index < loadedClasses.size(); index++) {
            final String internalName = owners.get(index);
            final Class<?> loaded = loadedClasses.get(index);
            weaveTargets.add(WeaveTarget.single(
                    loaded, transformer, 1, () -> transformer.matchesFor(internalName), transformer::failure));
        }
        return weaveTargets;
    }

    /**
     * Executes {@code buildComposedShapes}.
     *
     * @param references the references
     * @param target the target
     * @return the result
     */
    public static Map<AnimationBakingTransformer.MethodKey, List<String>> buildComposedShapes(
            final Map<String, byte[]> references, final AnimationBakingTarget target) {
        final Map<AnimationBakingTransformer.MethodKey, List<String>> composed = new LinkedHashMap<>();

        final byte[] displayRef = references.get(AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER);
        final List<String> composedDisplay = EditDragResponsivenessTransformer.composedCanvasDisplayShape(displayRef);
        if (composedDisplay != null) {
            composed.put(
                    new AnimationBakingTransformer.MethodKey(
                            AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER,
                            EditDragResponsivenessTarget.DISPLAY_METHOD,
                            EditDragResponsivenessTarget.DISPLAY_DESCRIPTOR),
                    composedDisplay);
        }

        final byte[] headerRef = references.get(AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER);
        final List<String> composedHeader = AnimationAccelerationTransformer.composedHeaderPaintShape(headerRef);
        if (composedHeader != null) {
            composed.put(
                    new AnimationBakingTransformer.MethodKey(
                            AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER,
                            AnimationAccelerationTarget.paintExeMethod(),
                            AnimationAccelerationTarget.paintExeDescriptor()),
                    composedHeader);
        }

        final byte[] graphRef = references.get(AnimationBakingTarget.GRAPH_EDITOR_OWNER);
        final List<String> composedGraph = AnimationAccelerationTransformer.composedGraphPaintShape(graphRef);
        if (composedGraph != null) {
            composed.put(
                    new AnimationBakingTransformer.MethodKey(
                            AnimationBakingTarget.GRAPH_EDITOR_OWNER,
                            AnimationAccelerationTarget.paintExeMethod(),
                            AnimationAccelerationTarget.paintExeDescriptor()),
                    composedGraph);
        }

        final byte[] groupRef = references.get(AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER);
        final AnimationAccelerationTarget animTarget =
                AnimationAccelerationTarget.forReviewedVersion(target.version()).orElse(null);
        if (animTarget != null) {
            final List<String> composedGroupForFa =
                    AnimationAccelerationTransformer.composedGroupForFaShape(groupRef, animTarget);
            if (composedGroupForFa != null) {
                composed.put(
                        new AnimationBakingTransformer.MethodKey(
                                AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER,
                                AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                                animTarget.updateTrackInstanceForFaDescriptor()),
                        composedGroupForFa);
            }
        }

        return Map.copyOf(composed);
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final AnimationBakingTransformer transformer = targets.get(0).transformer(AnimationBakingTransformer.class);
        final int actual = transformer.transformedSites();
        final int expected = transformer.expectedTotalSites();
        return actual == expected ? null : VerifiedInstall.SITES_PREFIX + actual + "/" + expected;
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
    }

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
    }

    @Override
    public synchronized void close() {
        handle.close();
    }
}

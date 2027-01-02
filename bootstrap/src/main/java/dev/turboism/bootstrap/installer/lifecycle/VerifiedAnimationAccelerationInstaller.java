package dev.turboism.bootstrap.installer.lifecycle;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationBridge;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTransformer;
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
 * Verified admission, dependency verification, bytecode weaving, and restoration for animation
 * timeline evaluation, formatting caches, and Graph Editor viewport culling.
 */
public final class VerifiedAnimationAccelerationInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = VerifiedWarpDeformEditAccelerationInstaller.HOOK_ID;

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    private static final String FEATURE_NAME = "animation acceleration";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("animation acceleration");
    private static final String BOOLEAN_RETURN_DESCRIPTOR = "()Z";

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    AnimationAccelerationTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(target.rewrittenOwners());
                        owners.add(target.trackContextOwner());
                        owners.add(target.timelineUtilsOwner());
                        return owners;
                    },
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.trackContextOwner(),
                                    AnimationAccelerationTarget.TRACK_CONTEXT_ENABLED_METHOD,
                                    BOOLEAN_RETURN_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                                    AnimationAccelerationTarget.updateTrackInstanceTestImplMethod(),
                                    target.updateTrackInstanceTestImplDescriptor()),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                                    AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                                    target.updateTrackInstanceForFaDescriptor())),
                    target -> List.of(target.trackContextOwner(), target.timelineUtilsOwner(), target.targetClasses()));

    private final InstallContext context;
    private AnimationAccelerationBridge bridge;
    private final VerifiedHookHandle<AnimationAccelerationTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedAnimationAccelerationInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedAnimationAccelerationInstaller(final InstallContext context) {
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
     * <p>The generation branch reaches the same resolution {@link #resolve} performs, so a
     * compatibility-bound host is admitted exactly when this installer could bind its contract. The
     * shared gate runs first, so a refused launch never opens the artifact.</p>
     *
     * @param context the launch facts for this attempt
     * @return whether the installer's reviewed contract admits the host
     */
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedAnimationAccelerationInstaller::resolve);
    }

    private static Optional<AnimationAccelerationTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, AnimationAccelerationTarget::forReviewedVersion);
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<AnimationAccelerationTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedAnimationAccelerationInstaller::targets, VerifiedAnimationAccelerationInstaller::sitesProven);

    private WeaveSpec<AnimationAccelerationTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedAnimationAccelerationInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    bridge = new AnimationAccelerationBridge(launch.hostLoader(), target);
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final AnimationAccelerationTarget target, final WeaveSource source)
            throws Exception {
        verifyDependencies(target, source);
        final List<String> owners = target.rewrittenOwners();
        final Map<String, byte[]> references = new LinkedHashMap<>(owners.size());
        for (final String internalName : owners) {
            references.put(internalName, source.referenceBytes(internalName));
        }
        final AnimationAccelerationTransformer transformer =
                new AnimationAccelerationTransformer(source.loader(), source.artifact(), references, target);
        final List<WeaveTarget> weaveTargets = new ArrayList<>(owners.size());
        for (final String internalName : owners) {
            weaveTargets.add(source.targetVerifiedEntry(
                    internalName,
                    transformer,
                    transformer.expectedMatchesFor(internalName),
                    () -> transformer.matchesFor(internalName),
                    transformer::failure));
        }
        return weaveTargets;
    }

    private static void verifyDependencies(final AnimationAccelerationTarget target, final WeaveSource source)
            throws Exception {
        source.verifyClass(AnimationAccelerationTarget.FRAME_TIME_OWNER);
        source.verifyMethod(
                target.trackContextOwner(), AnimationAccelerationTarget.TRACK_CONTEXT_ENABLED_METHOD, "()Z");

        source.verifyField(
                AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                "trackChildren",
                "L" + AnimationAccelerationTarget.ARRAY_LIST_OWNER + ";");

        final String movieInfoOwner = AnimationAccelerationTarget.MOVIE_INFO_OWNER;
        source.verifyMethod(movieInfoOwner, "getDisplayTimeSubFrame", "(I)I");
        source.verifyMethod(movieInfoOwner, "getFpsInt", "()I");
        source.verifyMethod(movieInfoOwner, "getDisplayTimeSec", "(I)I");
        source.verifyMethod(movieInfoOwner, "getDisplayFrame", "(I)I");

        final String graphOwner = AnimationAccelerationTarget.GRAPH_EDITOR_OWNER;
        source.verifyField(graphOwner, "paintComp", "L" + AnimationAccelerationTarget.CUSTOM_PAINT_COMP_OWNER + ";");
        source.verifyField(
                graphOwner, AnimationAccelerationTarget.GRAPH_DECIMAL_FORMAT_FIELD, "Ljava/text/DecimalFormat;");
        source.verifyField(graphOwner, "color_BezierHandle", "L" + AnimationAccelerationTarget.CCOLOR_OWNER + ";");
        source.verifyField(graphOwner, "color_selectedDot", "L" + AnimationAccelerationTarget.CCOLOR_OWNER + ";");
        source.verifyField(graphOwner, "enableShowKeyframesValue", "Z");
        source.verifyField(graphOwner, "enableDisplayAttributeName", "Z");
        source.verifyMethod(graphOwner, "getTimelineX", "(I)F");
        source.verifyMethod(graphOwner, "getTimelineY", "(D)F");
        source.verifyMethod(
                graphOwner,
                "calcBezierController",
                "([FL" + AnimationAccelerationTarget.BEZIER_PT_OWNER + ";L"
                        + AnimationAccelerationTarget.BEZIER_PT_OWNER + ";)V");
        source.verifyMethod(
                graphOwner,
                "overlappingPointsGuard",
                "(L" + AnimationAccelerationTarget.GRAPH_HANDLE_OWNER + ";)L"
                        + AnimationAccelerationTarget.GRAPH_HANDLE_OWNER + ";");

        source.verifyMethod(
                AnimationAccelerationTarget.MUTABLE_SEQUENCE_OWNER,
                "getCurveTypes",
                "()L" + AnimationAccelerationTarget.ARRAY_LIST_OWNER + ";");
        final String bezierPtOwner = AnimationAccelerationTarget.BEZIER_PT_OWNER;
        source.verifyMethod(bezierPtOwner, "getPos", "()I");
        source.verifyMethod(bezierPtOwner, "getAnchor$cubism", "()L" + AnimationAccelerationTarget.SEQ_PT_OWNER + ";");
        source.verifyMethod(AnimationAccelerationTarget.SEQ_PT_OWNER, "getDoubleValue", "()D");
        source.verifyField(
                AnimationAccelerationTarget.GRAPH_SWITCH_MAP_OWNER,
                AnimationAccelerationTarget.GRAPH_SWITCH_MAP_FIELD,
                "[I");

        final String handleOwner = AnimationAccelerationTarget.GRAPH_HANDLE_OWNER;
        source.verifyMethod(handleOwner, AnimationAccelerationTarget.GRAPH_HANDLE_ANCHOR_X_METHOD, "()F");
        source.verifyMethod(handleOwner, AnimationAccelerationTarget.GRAPH_HANDLE_ANCHOR_Y_METHOD, "()F");
        source.verifyMethod(handleOwner, AnimationAccelerationTarget.GRAPH_HANDLE_POSITION_X_METHOD, "()F");
        source.verifyMethod(handleOwner, AnimationAccelerationTarget.GRAPH_HANDLE_POSITION_Y_METHOD, "()F");

        final String arrayListOwner = AnimationAccelerationTarget.ARRAY_LIST_OWNER;
        source.verifyMethod(arrayListOwner, "size", "()I");
        source.verifyMethod(arrayListOwner, "get", "(I)Ljava/lang/Object;");
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final AnimationAccelerationTransformer transformer =
                targets.get(0).transformer(AnimationAccelerationTransformer.class);
        final int actual = transformer.sites();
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

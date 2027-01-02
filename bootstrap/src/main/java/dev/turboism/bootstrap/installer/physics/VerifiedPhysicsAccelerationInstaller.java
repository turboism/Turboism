package dev.turboism.bootstrap.installer.physics;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationBridge;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationTransformer;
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
import java.util.List;
import java.util.Optional;

/**
 * Verified admission, dependency verification, bytecode weaving, and restoration for Cubism physics
 * simulation inner-loop acceleration.
 */
public final class VerifiedPhysicsAccelerationInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = VerifiedWarpDeformEditAccelerationInstaller.HOOK_ID;

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = PhysicsAccelerationTarget.EXPECTED_MATCHES;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = PhysicsAccelerationTarget.EXPECTED_OWNERS;

    private static final String FEATURE_NAME = "physics acceleration";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("physics acceleration");
    private static final String FLOAT_RETURN_DESCRIPTOR = "()F";
    private static final String FLOAT_BINARY_OP_DESCRIPTOR = "(FF)F";

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    PhysicsAccelerationTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(target.targetClasses());
                        owners.add(target.evaluatorOwner());
                        owners.add(target.mathUtilsOwner());
                        return owners;
                    },
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.evaluatorOwner(),
                                    PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                                    PhysicsAccelerationTarget.APPLY_INPUT_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.evaluatorOwner(),
                                    PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                                    PhysicsAccelerationTarget.APPLY_OUTPUT_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.mathUtilsOwner(),
                                    PhysicsAccelerationTarget.MATH_WRAP_ANGLE_METHOD,
                                    FLOAT_BINARY_OP_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.mathUtilsOwner(),
                                    PhysicsAccelerationTarget.MATH_SINGLETON_ANGLE_METHOD,
                                    FLOAT_RETURN_DESCRIPTOR)),
                    target -> List.of(target.evaluatorOwner(), target.mathUtilsOwner(), target.targetClasses()));

    private final InstallContext context;
    private PhysicsAccelerationBridge bridge;
    private final VerifiedHookHandle<PhysicsAccelerationTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedPhysicsAccelerationInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedPhysicsAccelerationInstaller(final InstallContext context) {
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedPhysicsAccelerationInstaller::resolve);
    }

    private static Optional<PhysicsAccelerationTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, PhysicsAccelerationTarget::forReviewedVersion);
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<PhysicsAccelerationTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedPhysicsAccelerationInstaller::targets, VerifiedPhysicsAccelerationInstaller::sitesProven);

    private WeaveSpec<PhysicsAccelerationTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedPhysicsAccelerationInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    bridge = new PhysicsAccelerationBridge();
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final PhysicsAccelerationTarget target, final WeaveSource source)
            throws Exception {
        verifyDependencies(target, source);
        final String evaluatorOwner = target.evaluatorOwner();
        final byte[] reference = source.referenceBytes(evaluatorOwner);
        final PhysicsAccelerationTransformer transformer =
                new PhysicsAccelerationTransformer(source.loader(), source.artifact(), reference, target);
        return List.of(source.target(
                evaluatorOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static void verifyDependencies(final PhysicsAccelerationTarget target, final WeaveSource source)
            throws Exception {
        final String vecDesc = "()L" + PhysicsAccelerationTarget.VECTOR2_OWNER + ";";
        final String setVecDesc = "(L" + PhysicsAccelerationTarget.VECTOR2_OWNER + ";)V";
        final String arrayListDesc = "()L" + PhysicsAccelerationTarget.ARRAY_LIST_OWNER + ";";
        final String srcTypeDesc = "L" + PhysicsAccelerationTarget.SOURCE_TYPE_OWNER + ";";

        final String evalOwner = target.evaluatorOwner();
        source.verifyField(
                evalOwner,
                PhysicsAccelerationTarget.GRAVITY_DEFAULT_FIELD,
                "L" + PhysicsAccelerationTarget.VECTOR2_OWNER + ";");
        source.verifyField(evalOwner, PhysicsAccelerationTarget.STIFFNESS_DIVISOR_FIELD, "F");
        source.verifyField(evalOwner, PhysicsAccelerationTarget.FPS_SCALE_FIELD, "F");
        source.verifyField(evalOwner, PhysicsAccelerationTarget.THRESHOLD_SCALE_FIELD, "F");
        source.verifyField(evalOwner, PhysicsAccelerationTarget.CHAIN_ANGLE_BIAS_FIELD, "Z");
        source.verifyMethod(
                evalOwner,
                PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                PhysicsAccelerationTarget.APPLY_INPUT_DESCRIPTOR);
        source.verifyMethod(
                evalOwner,
                PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                PhysicsAccelerationTarget.APPLY_OUTPUT_DESCRIPTOR);

        final String mathOwner = target.mathUtilsOwner();
        source.verifyField(
                mathOwner, PhysicsAccelerationTarget.MATH_SINGLETON_FIELD, "L" + target.mathUtilsOwner() + ";");
        source.verifyMethod(mathOwner, PhysicsAccelerationTarget.MATH_WRAP_ANGLE_METHOD, "(FF)F");
        source.verifyMethod(mathOwner, PhysicsAccelerationTarget.MATH_SINGLETON_ANGLE_METHOD, "()F");

        final String settingsOwner = PhysicsAccelerationTarget.SETTINGS_SOURCE_OWNER;
        source.verifyMethod(settingsOwner, "getInputs", arrayListDesc);
        source.verifyMethod(settingsOwner, "getVertices", arrayListDesc);
        source.verifyMethod(settingsOwner, "getOutputs", arrayListDesc);
        source.verifyMethod(settingsOwner, "getNormalizedPositionValueMax", "()F");
        source.verifyMethod(settingsOwner, "getNormalizedPositionValueMin", "()F");
        source.verifyMethod(settingsOwner, "getNormalizedPositionDefaultValue", "()F");
        source.verifyMethod(settingsOwner, "getNormalizedAngleValueMax", "()F");
        source.verifyMethod(settingsOwner, "getNormalizedAngleValueMin", "()F");
        source.verifyMethod(settingsOwner, "getNormalizedAngleDefaultValue", "()F");
        source.verifyMethod(settingsOwner, "setTotalAngle", "(F)V");

        final String vertexOwner = PhysicsAccelerationTarget.VERTEX_OWNER;
        source.verifyMethod(vertexOwner, "getPosition", vecDesc);
        source.verifyMethod(vertexOwner, "setPosition", setVecDesc);
        source.verifyMethod(vertexOwner, "getLocalPosition", vecDesc);
        source.verifyMethod(vertexOwner, "setLocalPosition", setVecDesc);
        source.verifyMethod(vertexOwner, "getOldPosition", vecDesc);
        source.verifyMethod(vertexOwner, "setOldPosition", setVecDesc);
        source.verifyMethod(vertexOwner, "getOldGravity", vecDesc);
        source.verifyMethod(vertexOwner, "setOldGravity", setVecDesc);
        source.verifyMethod(vertexOwner, "getVelocity", vecDesc);
        source.verifyMethod(vertexOwner, "setVelocity", setVecDesc);
        source.verifyMethod(vertexOwner, "getForce", vecDesc);
        source.verifyMethod(vertexOwner, "setForce", setVecDesc);
        source.verifyMethod(vertexOwner, "getRadius", "()F");
        source.verifyMethod(vertexOwner, "getAcceleration", "()F");
        source.verifyMethod(vertexOwner, "getDelay", "()F");
        source.verifyMethod(vertexOwner, "getMobility", "()F");

        final String inputOwner = PhysicsAccelerationTarget.INPUT_OWNER;
        source.verifyMethod(inputOwner, "getSource", "()L" + PhysicsAccelerationTarget.PARAM_GUID_OWNER + ";");
        source.verifyMethod(inputOwner, "getWeight", "()F");
        source.verifyMethod(inputOwner, "getType", "()" + srcTypeDesc);
        source.verifyMethod(inputOwner, "isReverse", "()Z");

        final String outputOwner = PhysicsAccelerationTarget.OUTPUT_OWNER;
        source.verifyMethod(outputOwner, "getVertexIndex", "()I");
        source.verifyMethod(outputOwner, "getDestination", "()L" + PhysicsAccelerationTarget.PARAM_GUID_OWNER + ";");
        source.verifyMethod(outputOwner, "getGuid", "()L" + PhysicsAccelerationTarget.PHYSICS_DATA_GUID_OWNER + ";");
        source.verifyMethod(outputOwner, "getType", "()" + srcTypeDesc);
        source.verifyMethod(outputOwner, "isReverse", "()Z");

        source.verifyMethod(
                PhysicsAccelerationTarget.CONTROLLER_COMPANION_OWNER,
                PhysicsAccelerationTarget.WEIGHT_MAX_METHOD,
                "()F");
        source.verifyMethod(PhysicsAccelerationTarget.SOURCE_TYPE_OWNER, "ordinal", "()I");
        source.verifyMethod(
                PhysicsAccelerationTarget.PARAMETER_SET_OWNER,
                "get",
                "(L" + PhysicsAccelerationTarget.PARAM_GUID_OWNER + ";)L" + PhysicsAccelerationTarget.PARAMETER_OWNER
                        + ";");
        final String paramOwner = PhysicsAccelerationTarget.PARAMETER_OWNER;
        source.verifyMethod(paramOwner, "getId", "()L" + PhysicsAccelerationTarget.PARAMETER_ID_OWNER + ";");
        source.verifyMethod(paramOwner, "getValue", "()F");

        final String viewerOwner = PhysicsAccelerationTarget.VIEWER_MASK_OWNER;
        source.verifyMethod(
                viewerOwner,
                PhysicsAccelerationTarget.VIEWER_SECONDARY_MASK_METHOD,
                "(L" + PhysicsAccelerationTarget.PARAMETER_ID_OWNER + ";)Z");
        source.verifyMethod(
                viewerOwner,
                PhysicsAccelerationTarget.VIEWER_PRIMARY_MASK_METHOD,
                "(L" + PhysicsAccelerationTarget.PARAMETER_ID_OWNER + ";)Z");

        final String vecOwner = PhysicsAccelerationTarget.VECTOR2_OWNER;
        source.verifyMethod(vecOwner, "getX", "()F");
        source.verifyMethod(vecOwner, "getY", "()F");
        source.verifyMethod(vecOwner, "setX", "(F)V");
        source.verifyMethod(vecOwner, "setY", "(F)V");

        final String listOwner = PhysicsAccelerationTarget.ARRAY_LIST_OWNER;
        source.verifyMethod(listOwner, "size", "()I");
        source.verifyMethod(listOwner, "get", "(I)Ljava/lang/Object;");
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final PhysicsAccelerationTransformer transformer =
                targets.get(0).transformer(PhysicsAccelerationTransformer.class);
        final int actual = transformer.sites();
        final int expected = PhysicsAccelerationTarget.EXPECTED_TOTAL_SITES;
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

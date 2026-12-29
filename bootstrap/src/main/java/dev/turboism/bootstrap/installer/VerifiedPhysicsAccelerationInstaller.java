package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationBridge;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationTransformer;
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

    static final WeavePlan<PhysicsAccelerationTarget> PLAN = WeavePlan.parallelPrepare(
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
        final Class<?> evaluatorClass = source.load(target.evaluatorOwner());
        final byte[] reference = source.referenceBytes(evaluatorClass);
        final PhysicsAccelerationTransformer transformer =
                new PhysicsAccelerationTransformer(source.loader(), source.artifact(), reference, target);
        return List.of(WeaveTarget.single(
                evaluatorClass, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static void verifyDependencies(final PhysicsAccelerationTarget target, final WeaveSource source)
            throws Exception {
        final String vecDesc = "()L" + PhysicsAccelerationTarget.VECTOR2_OWNER + ";";
        final String setVecDesc = "(L" + PhysicsAccelerationTarget.VECTOR2_OWNER + ";)V";
        final String arrayListDesc = "()L" + PhysicsAccelerationTarget.ARRAY_LIST_OWNER + ";";
        final String srcTypeDesc = "L" + PhysicsAccelerationTarget.SOURCE_TYPE_OWNER + ";";

        final Class<?> evalClass = source.load(target.evaluatorOwner());
        HostMemberVerifier.requireField(
                evalClass,
                PhysicsAccelerationTarget.GRAVITY_DEFAULT_FIELD,
                "L" + PhysicsAccelerationTarget.VECTOR2_OWNER + ";");
        HostMemberVerifier.requireField(evalClass, PhysicsAccelerationTarget.STIFFNESS_DIVISOR_FIELD, "F");
        HostMemberVerifier.requireField(evalClass, PhysicsAccelerationTarget.FPS_SCALE_FIELD, "F");
        HostMemberVerifier.requireField(evalClass, PhysicsAccelerationTarget.THRESHOLD_SCALE_FIELD, "F");
        HostMemberVerifier.requireField(evalClass, PhysicsAccelerationTarget.CHAIN_ANGLE_BIAS_FIELD, "Z");
        HostMemberVerifier.requireMethod(
                evalClass,
                PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                PhysicsAccelerationTarget.APPLY_INPUT_DESCRIPTOR);
        HostMemberVerifier.requireMethod(
                evalClass,
                PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                PhysicsAccelerationTarget.APPLY_OUTPUT_DESCRIPTOR);

        final Class<?> mathClass = source.load(target.mathUtilsOwner());
        HostMemberVerifier.requireField(
                mathClass, PhysicsAccelerationTarget.MATH_SINGLETON_FIELD, "L" + target.mathUtilsOwner() + ";");
        HostMemberVerifier.requireMethod(mathClass, PhysicsAccelerationTarget.MATH_WRAP_ANGLE_METHOD, "(FF)F");
        HostMemberVerifier.requireMethod(mathClass, PhysicsAccelerationTarget.MATH_SINGLETON_ANGLE_METHOD, "()F");

        final Class<?> settingsClass = source.load(PhysicsAccelerationTarget.SETTINGS_SOURCE_OWNER);
        HostMemberVerifier.requireMethod(settingsClass, "getInputs", arrayListDesc);
        HostMemberVerifier.requireMethod(settingsClass, "getVertices", arrayListDesc);
        HostMemberVerifier.requireMethod(settingsClass, "getOutputs", arrayListDesc);
        HostMemberVerifier.requireMethod(settingsClass, "getNormalizedPositionValueMax", "()F");
        HostMemberVerifier.requireMethod(settingsClass, "getNormalizedPositionValueMin", "()F");
        HostMemberVerifier.requireMethod(settingsClass, "getNormalizedPositionDefaultValue", "()F");
        HostMemberVerifier.requireMethod(settingsClass, "getNormalizedAngleValueMax", "()F");
        HostMemberVerifier.requireMethod(settingsClass, "getNormalizedAngleValueMin", "()F");
        HostMemberVerifier.requireMethod(settingsClass, "getNormalizedAngleDefaultValue", "()F");
        HostMemberVerifier.requireMethod(settingsClass, "setTotalAngle", "(F)V");

        final Class<?> vertexClass = source.load(PhysicsAccelerationTarget.VERTEX_OWNER);
        HostMemberVerifier.requireMethod(vertexClass, "getPosition", vecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "setPosition", setVecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "getLocalPosition", vecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "setLocalPosition", setVecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "getOldPosition", vecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "setOldPosition", setVecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "getOldGravity", vecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "setOldGravity", setVecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "getVelocity", vecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "setVelocity", setVecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "getForce", vecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "setForce", setVecDesc);
        HostMemberVerifier.requireMethod(vertexClass, "getRadius", "()F");
        HostMemberVerifier.requireMethod(vertexClass, "getAcceleration", "()F");
        HostMemberVerifier.requireMethod(vertexClass, "getDelay", "()F");
        HostMemberVerifier.requireMethod(vertexClass, "getMobility", "()F");

        final Class<?> inputClass = source.load(PhysicsAccelerationTarget.INPUT_OWNER);
        HostMemberVerifier.requireMethod(
                inputClass, "getSource", "()L" + PhysicsAccelerationTarget.PARAM_GUID_OWNER + ";");
        HostMemberVerifier.requireMethod(inputClass, "getWeight", "()F");
        HostMemberVerifier.requireMethod(inputClass, "getType", "()" + srcTypeDesc);
        HostMemberVerifier.requireMethod(inputClass, "isReverse", "()Z");

        final Class<?> outputClass = source.load(PhysicsAccelerationTarget.OUTPUT_OWNER);
        HostMemberVerifier.requireMethod(outputClass, "getVertexIndex", "()I");
        HostMemberVerifier.requireMethod(
                outputClass, "getDestination", "()L" + PhysicsAccelerationTarget.PARAM_GUID_OWNER + ";");
        HostMemberVerifier.requireMethod(
                outputClass, "getGuid", "()L" + PhysicsAccelerationTarget.PHYSICS_DATA_GUID_OWNER + ";");
        HostMemberVerifier.requireMethod(outputClass, "getType", "()" + srcTypeDesc);
        HostMemberVerifier.requireMethod(outputClass, "isReverse", "()Z");

        HostMemberVerifier.requireMethod(
                source.load(PhysicsAccelerationTarget.CONTROLLER_COMPANION_OWNER),
                PhysicsAccelerationTarget.WEIGHT_MAX_METHOD,
                "()F");
        HostMemberVerifier.requireMethod(source.load(PhysicsAccelerationTarget.SOURCE_TYPE_OWNER), "ordinal", "()I");
        HostMemberVerifier.requireMethod(
                source.load(PhysicsAccelerationTarget.PARAMETER_SET_OWNER),
                "get",
                "(L" + PhysicsAccelerationTarget.PARAM_GUID_OWNER + ";)L" + PhysicsAccelerationTarget.PARAMETER_OWNER
                        + ";");
        final Class<?> paramClass = source.load(PhysicsAccelerationTarget.PARAMETER_OWNER);
        HostMemberVerifier.requireMethod(
                paramClass, "getId", "()L" + PhysicsAccelerationTarget.PARAMETER_ID_OWNER + ";");
        HostMemberVerifier.requireMethod(paramClass, "getValue", "()F");

        final Class<?> viewerClass = source.load(PhysicsAccelerationTarget.VIEWER_MASK_OWNER);
        HostMemberVerifier.requireMethod(
                viewerClass,
                PhysicsAccelerationTarget.VIEWER_SECONDARY_MASK_METHOD,
                "(L" + PhysicsAccelerationTarget.PARAMETER_ID_OWNER + ";)Z");
        HostMemberVerifier.requireMethod(
                viewerClass,
                PhysicsAccelerationTarget.VIEWER_PRIMARY_MASK_METHOD,
                "(L" + PhysicsAccelerationTarget.PARAMETER_ID_OWNER + ";)Z");

        final Class<?> vecClass = source.load(PhysicsAccelerationTarget.VECTOR2_OWNER);
        HostMemberVerifier.requireMethod(vecClass, "getX", "()F");
        HostMemberVerifier.requireMethod(vecClass, "getY", "()F");
        HostMemberVerifier.requireMethod(vecClass, "setX", "(F)V");
        HostMemberVerifier.requireMethod(vecClass, "setY", "(F)V");

        final Class<?> listClass = source.load(PhysicsAccelerationTarget.ARRAY_LIST_OWNER);
        HostMemberVerifier.requireMethod(listClass, "size", "()I");
        HostMemberVerifier.requireMethod(listClass, "get", "(I)Ljava/lang/Object;");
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

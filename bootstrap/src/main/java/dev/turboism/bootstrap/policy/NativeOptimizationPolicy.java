package dev.turboism.bootstrap.policy;

import dev.turboism.adapter.cubism.integration.NativeEditToggleInjector;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchTransformer;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateBridge;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationHookBridge;
import dev.turboism.adapter.cubism.performance.ClipMaskProbeMethodTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Resolves the launch gate of every native optimization hook from one launch snapshot.
 *
 * <p>A hook gate has three inputs. All three resolve here, so no contributor and no declarative
 * entry reads a preference of its own. The persisted preference comes from {@link OptimizationPlan}.
 * That plan folds the {@code -D} override and the declared relations. The second input is the
 * validation switch a harness forces for one exercise leg. The third input is the carrier a
 * diagnostic probe is started from. Invalid configuration must not accidentally enable an opt-in
 * native optimization, so every input fails closed.</p>
 *
 * <p>Each resolver keeps the evaluation order the hand-written contributors used. That order decides
 * whether an adapter bridge is armed before the weave runs. A gate therefore always evaluates its
 * persisted preference, even when the validation switch already forces the hook on.</p>
 */
public final class NativeOptimizationPolicy {

    /** Policy kill-switch id for the verified mesh-interpolation hook. */
    public static final String MESH_INTERPOLATION_POLICY_ID = "cubism.mesh.interpolation";

    /** Policy kill-switch id for the verified model-serialization hook. */
    public static final String MODEL_SERIALIZATION_POLICY_ID = "cubism.model.serialization";

    /** Policy kill-switch id for the verified shader-uniform hook. */
    public static final String SHADER_UNIFORM_POLICY_ID = "cubism.shader.uniform";

    /** JVM switch that opts in to model serialization acceleration. */
    public static final String MODEL_SERIALIZATION_PROPERTY = "turboism.modelSerialization.enabled";

    /** Startup-log prefix for a hook that the kill-switch list names. */
    static final String DISABLED_HOOK_REFUSAL_PREFIX = "hooks.disabledIds contains ";

    /** Startup-log reason for a hook that safe mode withholds. */
    static final String SAFE_MODE_REFUSAL = "safe mode";

    /** Home-relative marker file that starts the clipping-mask probe without a JVM property. */
    public static final String CLIP_MASK_PROBE_FLAG = "state/dev.turboism.validation.clip-mask-probe/enabled.flag";

    /** Carrier name the probe reports when a JVM property started it. */
    public static final String PROBE_CHANNEL_PROPERTY = "property";

    /** Carrier name the probe reports when the operator staged the home marker file. */
    public static final String PROBE_CHANNEL_HOME_FLAG = "home-flag";

    /**
     * Validation switch of the mesh-setup elision. No adapter owns this name because the switch only
     * reaches the contributor's gate.
     */
    public static final String MESH_SETUP_ELISION_OVERRIDE = "turboism.validation.meshSetupElision";

    /**
     * Validation switch of the line-renderer upload split. No adapter owns this name because the
     * switch only reaches the contributor's gate.
     */
    public static final String LINE_RENDERER_UPLOAD_SPLIT_OVERRIDE = "turboism.validation.lineRendererUploadSplit";

    /** Why a requested {@code mesaGlThread} without deferred checks can still hurt Mesa-only hosts. */
    public static final String MESA_ONLY_RISK =
            "; requested mesaGlThread lacks deferred checks; Mesa-only performance may regress";

    /**
     * Root-package refusal exception thrown when a composed hook observes a missing or unready
     * upstream seam.
     */
    public static class SeamRefusalException extends IllegalStateException {

        /** @serial Structured refusal reason code explaining why the seam was refused. */
        private final String reason;

        /**
         * Creates a seam refusal exception with a diagnostic message and structured reason code.
         *
         * @param message exception detail message
         * @param reason structured refusal reason code
         */
        protected SeamRefusalException(final String message, final String reason) {
            super(message);
            this.reason = reason;
        }

        /**
         * Returns the structured refusal reason code.
         *
         * @return the refusal reason code
         */
        public String reason() {
            return reason;
        }
    }

    /** Refusal code of a published uniform seam that lacks a slot or carries the wrong type. */
    static final String SEAM_UNAVAILABLE = "uniform-seam-unavailable";

    /** Refusal code of a published uniform seam whose counters are not deferred-ready. */
    static final String SEAM_NOT_READY = "uniform-seam-not-ready";

    /**
     * The uniform-lifecycle slots the shader-uniform and uniform-location hooks publish before the
     * deferred error check binds. A requested {@code mesaGlThread} that lacks a ready seam would
     * report nothing, so the deferred check reads its mode from them.
     */
    private static final Map<String, MethodType> UNIFORM_SEAM = Map.of(
            UniformLocationHookBridge.BEGIN_PROPERTY, MethodType.methodType(long.class, Object.class),
            UniformLocationHookBridge.END_PROPERTY, MethodType.methodType(void.class, long.class),
            UniformLocationHookBridge.ERROR_PROPERTY, MethodType.methodType(void.class, Object.class, int.class),
            UniformLocationHookBridge.DEFER_QUERY_PROPERTY,
                    MethodType.methodType(int.class, Object.class, String.class, boolean.class),
            UniformLocationHookBridge.DEFER_REPORT_PROPERTY, MethodType.methodType(Object.class));

    /** Counter value that proves the uniform lifecycle publishes a deferred-ready seam. */
    private static final long DEFERRED_READY = 1L;

    private NativeOptimizationPolicy() {}

    /**
     * Resolves from immutable launch inputs whether the uniform-location cache is admitted to
     * publish the uniform seam for this launch, so {@code @verified-deferred-gl-error-check} can
     * select composed mode during concurrent bind before bridge publication runs.
     *
     * @param environment the phase environment carrying the launch plan and startup policy
     * @param context the resolved launch context for host admission
     * @param uniformHookId the policy kill-switch id of the uniform-location hook
     * @param uniformAdmitted predicate verifying whether the uniform-location installer admits the context
     * @return {@code true} when {@code UNIFORM_LOCATION_CACHE} is admitted for this launch
     */
    public static boolean uniformSeamExpected(
            final HookEnvironment environment,
            final InstallContext context,
            final String uniformHookId,
            final Predicate<InstallContext> uniformAdmitted) {
        if (!environment.plan().admitted(OptimizationCatalog.UNIFORM_LOCATION_CACHE)) {
            return false;
        }
        final RuntimeStartupConfig startupPolicy = environment.startupPolicy();
        if (environment.safeMode()
                || (startupPolicy != null
                        && (startupPolicy.safeMode()
                                || startupPolicy.disabledHookIds().contains(uniformHookId)))) {
            return false;
        }
        return uniformAdmitted.test(context);
    }

    /**
     * Verifies the published uniform seam during sequential prepare after
     * {@code @verified-uniform-location} has published its bridge in declaration order.
     *
     * @return {@link #SEAM_UNAVAILABLE} when the seam was not published or lacks a typed slot,
     *     {@link #SEAM_NOT_READY} when the seam counters are not deferred-ready, or {@code null}
     *     when the seam is ready for composed deferred error checks
     */
    public static String uniformSeamPrepareFailure() {
        return uniformSeamPublished() ? uniformSeamFailure() : SEAM_UNAVAILABLE;
    }

    /**
     * @return whether the uniform lifecycle of this launch published any seam slot, which decides
     *     whether the deferred error check composes with it or runs standalone
     */
    public static boolean uniformSeamPublished() {
        if (HostSlotRegistry.containsKey(UniformLocationHookBridge.STATS_PROPERTY)) return true;
        for (final String key : UNIFORM_SEAM.keySet()) {
            if (HostSlotRegistry.containsKey(key)) return true;
        }
        return false;
    }

    /**
     * @return the refusal code a published but unusable uniform seam causes, or {@code null} when
     *     every slot carries its reviewed type and the counters are deferred-ready
     */
    public static String uniformSeamFailure() {
        for (final var slot : UNIFORM_SEAM.entrySet()) {
            final Object published = HostSlotRegistry.get(slot.getKey());
            if (!(published instanceof MethodHandle handle) || !handle.type().equals(slot.getValue())) {
                return SEAM_UNAVAILABLE;
            }
        }
        try {
            final Object statistics = HostSlotRegistry.get(UniformLocationHookBridge.STATS_PROPERTY);
            if (statistics instanceof Supplier<?> supplier
                    && supplier.get() instanceof Map<?, ?> values
                    && Long.valueOf(DEFERRED_READY).equals(values.get("active"))
                    && Long.valueOf(DEFERRED_READY).equals(values.get("deferredReady"))
                    && Long.valueOf(DEFERRED_READY).equals(values.get("mutationCoverage"))) {
                return null;
            }
        } catch (final RuntimeException | Error unavailable) {
            FatalErrors.rethrowIfFatal(unavailable);
            // A broken observer must not turn an unknown seam into a ready one.
        }
        return SEAM_NOT_READY;
    }

    /**
     * A gate whose validation switch overrides the persisted preference in both directions. A set
     * switch starts or stops the hook. An unset switch leaves the persisted decision.
     *
     * @param validationProperty the switch that overrides the persisted decision
     * @param persisted the persisted decision of this launch
     * @return the gate every hook of that preference reads
     */
    public static Predicate<HookEnvironment> overridden(
            final String validationProperty, final Predicate<HookEnvironment> persisted) {
        return environment -> {
            final boolean production = persisted.test(environment);
            final String override = System.getProperty(validationProperty);
            return override == null ? production : Boolean.parseBoolean(override);
        };
    }

    /**
     * A gate a validation switch can only force on. An exercise leg therefore runs the hook on a host
     * whose persisted preference is off.
     *
     * @param validationProperty the switch that forces the hook on for one leg
     * @param persisted the persisted decision of this launch
     * @return the gate every hook of that preference reads
     */
    public static Predicate<HookEnvironment> validated(
            final String validationProperty, final Predicate<HookEnvironment> persisted) {
        return environment -> {
            final boolean validation = validationMode(validationProperty);
            final boolean production = persisted.test(environment);
            return validation || production;
        };
    }

    /**
     * Publishes the switch the woven matrix-scratch site reads as its own gate. The weave therefore
     * takes effect only while the hook of this launch is installed.
     *
     * @return whether this launch owns the switch, i.e. whether it must withdraw it on close
     */
    public static boolean publishMatrixScratchSwitch() {
        if (System.getProperty(MatrixScratchTransformer.ENABLE_PROPERTY) != null) return false;
        System.setProperty(MatrixScratchTransformer.ENABLE_PROPERTY, "true");
        return true;
    }

    /** Withdraws the matrix-scratch switch this launch published. */
    public static void withdrawMatrixScratchSwitch() {
        System.clearProperty(MatrixScratchTransformer.ENABLE_PROPERTY);
    }

    /**
     * @param validationProperty the switch a harness sets for one exercise leg
     * @return whether that leg forces the hook on
     */
    public static boolean validationMode(final String validationProperty) {
        return Boolean.parseBoolean(System.getProperty(validationProperty));
    }

    /**
     * Resolves the carrier that starts the measurement-only clipping-mask probe. The native-Windows
     * harness cannot forward inherited Java options through its managed launcher. The operator can
     * therefore stage a marker inside the isolated home instead of setting a property.
     *
     * @param home the isolated Turboism home of this launch, or {@code null} when unknown
     * @return the carrier that started the probe, or {@code null} when neither did
     */
    public static String clipMaskProbeChannel(final Path home) {
        if (validationMode(ClipMaskProbeMethodTransformer.ENABLE_PROPERTY)) return PROBE_CHANNEL_PROPERTY;
        if (home != null && Files.isRegularFile(home.resolve(CLIP_MASK_PROBE_FLAG))) return PROBE_CHANNEL_HOME_FLAG;
        return null;
    }

    /**
     * Reads the fail-closed startup subset of one launch. Called once, by
     * {@link HookEnvironment} when it builds the launch {@link OptimizationPlan}; hooks read the
     * result through {@link OptimizationPlan#policy()} instead of re-reading the file.
     *
     * @param home Turboism home directory containing {@code config.json}
     * @return the startup subset, with every rejection collapsed onto safe mode
     */
    public static RuntimeStartupConfig load(Path home) {
        AtomicBoolean rejected = new AtomicBoolean();
        RuntimeStartupConfig config = RuntimeStartupConfig.load(home, ignored -> rejected.set(true));
        // The general startup loader's fallback disables splash/update switches,
        // not arbitrary hook IDs. Fail closed here without changing its global API.
        return rejected.get() ? new RuntimeStartupConfig(true, false, false, false) : config;
    }

    /**
     * The launch's resolved preference for one entry, read from the plan instead of the
     * configuration file: every hook of a launch sees the same snapshot, and the relations the
     * contributors used to spell out themselves are decided once in {@link OptimizationPlan}.
     */
    private static boolean requested(final HookEnvironment environment, final Optimization option) {
        final var choice = environment.plan().choice(option);
        dev.turboism.config.NativeOptimizationDiagnostics.requested(option, choice);
        NativeOptimizationHookContributor.debug(
                environment,
                "NATIVE_OPTIMIZATION preference=" + option.key()
                        + " requested=" + choice.enabled() + " source=" + choice.source()
                        + " config="
                        + (environment.options() == null
                                ? "unavailable"
                                : environment.options().home().resolve("config.json")));
        return choice.enabled();
    }

    /**
     * Resolves whether the model-update-skip optimization is requested and propagates its configured
     * default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if model-update-skip is requested
     */
    public static boolean modelUpdateSkipEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.MODEL_UPDATE_SKIP);
        ModelUpdateSkipBridge.setConfiguredDefault(enabled);
        return enabled;
    }

    /**
     * Resolves whether the incremental-update optimization is requested and propagates its
     * configured defaults to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if incremental-update is requested
     */
    public static boolean incrementalUpdateEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.INCREMENTAL_UPDATE);
        IncrementalUpdateBridge.setConfiguredDefault(enabled);
        if (enabled) {
            IncrementalUpdateBridge.setAffecterConfiguredDefault(
                    requested(environment, OptimizationCatalog.INCREMENTAL_UPDATE_AFFECTERS));
        }
        return enabled;
    }

    /**
     * Resolves whether the uniform-location-cache optimization is requested and propagates its
     * configured default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if uniform-location-cache is requested
     */
    public static boolean uniformLocationCacheEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.UNIFORM_LOCATION_CACHE);
        UniformLocationHookBridge.setConfiguredDefault(enabled);
        return enabled;
    }

    /**
     * Resolves whether the upload-elision optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if upload-elision is requested
     */
    public static boolean uploadElisionEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.UPLOAD_ELISION);
    }

    /**
     * Resolves whether the mesh-setup-elision optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if mesh-setup-elision is requested
     */
    public static boolean meshSetupElisionEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.MESH_SETUP_ELISION);
    }

    /**
     * Resolves whether the input-path-elision optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if input-path-elision is requested
     */
    public static boolean inputPathElisionEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.INPUT_PATH_ELISION);
    }

    /**
     * Resolves whether the Mesa GL thread optimization is requested and propagates its configured
     * default to the deferred GL error-check transformer.
     *
     * @param environment the launch hook environment
     * @return {@code true} if {@code mesaGlThread} is requested
     */
    public static boolean mesaGlThreadEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.MESA_GL_THREAD);
        dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTransformer.setConfiguredDefault(enabled);
        return enabled;
    }

    /**
     * Resolves whether the async-readback optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if async-readback is requested
     */
    public static boolean asyncReadbackEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.ASYNC_READBACK);
    }

    /**
     * Executes {@code meshInterpolationEnabled}.
     *
     * @param environment the environment
     * @return the result
     */
    public static boolean meshInterpolationEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.MESH_INTERPOLATION);
    }

    /**
     * Executes {@code shaderUniformEnabled}.
     *
     * @param environment the environment
     * @return the result
     */
    public static boolean shaderUniformEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.SHADER_UNIFORM);
    }

    /**
     * Names the startup-policy rule that refuses a hook before any of its own gates run.
     *
     * <p>The kill-switch list and safe mode apply to every contributor, so this gate stays separate
     * from the per-hook preference resolvers. A {@code null} result admits the hook.</p>
     *
     * @param contributor the hook under admission
     * @param environment the phase environment that carries the launch startup policy
     * @return the refusal reason for the startup log, or {@code null} when the policy admits the hook
     */
    public static String startupPolicyRefusal(final HookContributor contributor, final HookEnvironment environment) {
        final RuntimeStartupConfig policy = environment.startupPolicy();
        if (policy != null && policy.disabledHookIds().contains(contributor.policyId())) {
            return DISABLED_HOOK_REFUSAL_PREFIX + contributor.policyId();
        }
        final boolean safeMode = environment.safeMode() || (policy != null && policy.safeMode());
        if (safeMode && !contributor.requiredInSafeMode()) {
            return SAFE_MODE_REFUSAL;
        }
        return null;
    }

    /**
     * Combines the mesh-interpolation request with its startup-policy row.
     *
     * @param policy the launch startup policy; {@code null} refuses
     * @param requested whether the persisted preference requests the hook
     * @return whether the interpolation half of the hook may install
     */
    public static boolean meshInterpolationAdmitted(final RuntimeStartupConfig policy, final boolean requested) {
        return policyAdmits(policy, requested, MESH_INTERPOLATION_POLICY_ID);
    }

    /**
     * Combines the model-serialization request with its own startup-policy row.
     *
     * <p>Serialization shares the mesh-interpolation contributor but keeps an independent kill
     * switch, so either half can install alone.</p>
     *
     * @param policy the launch startup policy; {@code null} refuses
     * @param requested whether {@link #modelSerializationRequested()} requests the hook
     * @return whether the serialization half of the hook may install
     */
    public static boolean modelSerializationAdmitted(final RuntimeStartupConfig policy, final boolean requested) {
        return policyAdmits(policy, requested, MODEL_SERIALIZATION_POLICY_ID);
    }

    /**
     * Reads the opt-in JVM switch for model serialization; the switch defaults off.
     *
     * @return whether the launch requests model serialization
     */
    public static boolean modelSerializationRequested() {
        return Boolean.parseBoolean(System.getProperty(MODEL_SERIALIZATION_PROPERTY, Boolean.FALSE.toString()));
    }

    /**
     * Combines the shader-uniform request with its startup-policy row.
     *
     * @param policy the launch startup policy; {@code null} refuses
     * @param requested whether the persisted preference requests the hook
     * @return whether the shader-uniform hook may install
     */
    public static boolean shaderUniformAdmitted(final RuntimeStartupConfig policy, final boolean requested) {
        return policyAdmits(policy, requested, SHADER_UNIFORM_POLICY_ID);
    }

    /**
     * Reads the kill switch of the native edit toggle; only an explicit {@code false} disables it.
     *
     * @return whether the launch withdraws the native edit toggle
     */
    public static boolean nativeEditToggleWithdrawn() {
        return Boolean.FALSE.toString().equalsIgnoreCase(System.getProperty(NativeEditToggleInjector.ENABLED_PROPERTY));
    }

    private static boolean policyAdmits(
            final RuntimeStartupConfig policy, final boolean requested, final String policyId) {
        return requested && policy != null && policy.hookEnabled(policyId);
    }

    /**
     * Resolves whether the matrix-scratch optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if matrix-scratch is requested
     */
    public static boolean matrixScratchEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.MATRIX_SCRATCH);
    }

    /**
     * Resolves whether the image-archive-reuse optimization is requested and propagates its
     * relation-admitted default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if image-archive-reuse is requested
     */
    public static boolean imageArchiveReuseEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.IMAGE_ARCHIVE_REUSE);
        final boolean admitted = enabled
                && environment
                        .plan()
                        .relationRefusal(OptimizationCatalog.IMAGE_ARCHIVE_REUSE)
                        .isEmpty();
        dev.turboism.adapter.cubism.optimization.image.ImageArchiveReuseBridge.setConfiguredDefault(admitted);
        return enabled;
    }

    /**
     * Resolves whether the float-array-parse-cache optimization is requested and propagates its
     * relation-admitted default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if float-array-parse-cache is requested
     */
    public static boolean floatArrayParseCacheEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE);
        final boolean admitted = enabled
                && environment
                        .plan()
                        .relationRefusal(OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE)
                        .isEmpty();
        dev.turboism.adapter.cubism.optimization.serialization.FloatArrayParseBridge.setConfiguredDefault(admitted);
        return enabled;
    }

    /**
     * Resolves whether the texture-upload-preparation optimization is requested and propagates its
     * relation-admitted default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if texture-upload-preparation is requested
     */
    public static boolean textureUploadPreparationEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.TEXTURE_UPLOAD_PREPARATION);
        final boolean admitted = enabled
                && environment
                        .plan()
                        .relationRefusal(OptimizationCatalog.TEXTURE_UPLOAD_PREPARATION)
                        .isEmpty();
        dev.turboism.adapter.cubism.optimization.image.TextureUploadPreparationBridge.setConfiguredDefault(admitted);
        return enabled;
    }

    /**
     * Resolves whether the warp-position-projection optimization is requested and propagates its
     * configured default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if warp-position-projection is requested
     */
    public static boolean warpPositionProjectionEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.WARP_POSITION_PROJECTION);
        dev.turboism.adapter.cubism.optimization.geometry.WarpPositionProjectionBridge.setConfiguredDefault(enabled);
        return enabled;
    }

    /**
     * Resolves whether the reinit-pair-elision optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if reinit-pair-elision is requested
     */
    public static boolean reinitPairElisionEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.REINIT_PAIR_ELISION);
    }

    /**
     * Resolves whether the clip-mask-deduplication optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if clip-mask-deduplication is requested
     */
    public static boolean clipMaskDeduplicationEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.CLIP_MASK_DEDUPLICATION);
    }

    /**
     * Resolves whether the clip-mask-scissor-clear optimization is requested and propagates its
     * configured default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if clip-mask-scissor-clear is requested
     */
    public static boolean clipMaskScissorClearEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.CLIP_MASK_SCISSOR_CLEAR);
        dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskScissorBridge.setConfiguredDefault(enabled);
        return enabled;
    }

    /**
     * Resolves whether the extended-interpolation incremental-setup optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if extended-interpolation incremental-setup is requested
     */
    public static boolean extendedInterpolationIncrementalSetupEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.EXTENDED_INTERPOLATION_INCREMENTAL_SETUP);
    }

    /**
     * Resolves whether the model-instance-coalesce optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if model-instance-coalesce is requested
     */
    public static boolean modelInstanceCoalesceEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.MODEL_INSTANCE_COALESCE);
    }

    /**
     * Resolves whether the inspector-property-bypass optimization is requested and propagates its
     * configured default to the runtime bridge.
     *
     * @param environment the launch hook environment
     * @return {@code true} if inspector-property-bypass is requested
     */
    public static boolean inspectorPropertyBypassEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.INSPECTOR_PROPERTY_BYPASS);
        dev.turboism.adapter.cubism.optimization.inspector.InspectorPropertyBypassBridge.setConfiguredDefault(enabled);
        return enabled;
    }

    /**
     * Executes {@code warpDeformEditAccelerationEnabled}.
     *
     * @param environment the environment
     * @return the result
     */
    public static boolean warpDeformEditAccelerationEnabled(final HookEnvironment environment) {
        final boolean enabled = requested(environment, OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION);
        dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessBridge.setConfiguredDefault(enabled);
        dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationBridge.setConfiguredDefault(enabled);
        dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationBridge.setConfiguredDefault(enabled);
        dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerBridge.setConfiguredDefault(enabled);
        return enabled;
    }

    /**
     * Resolves whether the animation-baking optimization is requested.
     *
     * @param environment the launch hook environment
     * @return {@code true} if animation-baking is requested
     */
    public static boolean animationBakingEnabled(final HookEnvironment environment) {
        return requested(environment, OptimizationCatalog.ANIMATION_BAKING);
    }
}

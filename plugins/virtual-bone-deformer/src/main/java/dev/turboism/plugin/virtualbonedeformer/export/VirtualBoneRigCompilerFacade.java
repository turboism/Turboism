package dev.turboism.plugin.virtualbonedeformer.export;

import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompilationPlan;
import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompiler;
import dev.turboism.plugin.virtualbonedeformer.baking.SdkWarpDeformerBakeExecutor;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Executes virtual bone rig baking to native {@link WarpDeformer}s and native rig compilation
 * inside undoable {@link AuthoringTransactionService} transactions.
 */
public final class VirtualBoneRigCompilerFacade {

    private final PluginContext context;
    private final PluginLogger logger;
    private final PluginLocalization i18n;
    private final BiConsumer<String, String> statusNotifier;
    private volatile boolean lastCompilationSucceeded;

    /**
     * Creates a new compiler and baking facade.
     *
     * @param context plugin context
     * @param logger plugin logger
     * @param i18n plugin localization
     * @param statusNotifier callback for reporting status notifications ({@code severity, message})
     */
    public VirtualBoneRigCompilerFacade(
            final PluginContext context,
            final PluginLogger logger,
            final PluginLocalization i18n,
            final BiConsumer<String, String> statusNotifier) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.statusNotifier = Objects.requireNonNull(statusNotifier, "statusNotifier");
    }

    /**
     * Returns whether the most recent {@link #compileRigToNativeObjects} call succeeded.
     *
     * @return {@code true} if the last native compilation committed cleanly
     */
    public boolean lastCompilationSucceeded() {
        return lastCompilationSucceeded;
    }

    /** Resets compilation status during plugin disable. */
    public void reset() {
        lastCompilationSucceeded = false;
    }

    /**
     * Bakes a rig's bound {@code WarpDeformer}s at real keyforms inside a single undoable
     * {@link AuthoringTransactionService} transaction.
     *
     * @param rig target virtual bone rig
     * @param liveParams current live parameter values for the model
     * @return list of executed bake plans
     */
    public List<WarpDeformerBaker.WarpBakePlan> bakeRigToWarpDeformers(
            final VirtualBoneRig rig, final Map<String, Double> liveParams) {
        Objects.requireNonNull(rig, "rig");
        final List<WarpBindingDefinition> bindings = VirtualBoneExportOrchestrator.effectiveWarpBindings(rig);
        if (bindings.isEmpty()) {
            statusNotifier.accept("WARNING", i18n.text("status.bake_no_bindings"));
            return List.of();
        }
        final Optional<CubismModel> activeModelOpt = activeModel();
        if (activeModelOpt.isEmpty()) {
            statusNotifier.accept("WARNING", i18n.text("status.bake_no_active_model"));
            return List.of();
        }
        final CubismModel model = activeModelOpt.get();
        final AuthoringTransactionService tx = authoringTransactions();
        if (tx == null || tx == AuthoringTransactionService.Unavailable.INSTANCE) {
            statusNotifier.accept(
                    "WARNING", i18n.format("status.bake_failed", "AuthoringTransactionService unavailable"));
            return List.of();
        }
        final List<String> missingDeformers = new ArrayList<>();
        final AuthoringTransactionResult<List<WarpDeformerBaker.WarpBakePlan>> txResult;
        try {
            txResult = tx.execute(AuthoringTransactionOptions.of("Bake Virtual Bone Deformer"), () -> {
                final List<WarpDeformerBaker.WarpBakePlan> executedPlans = new ArrayList<>();
                for (final WarpBindingDefinition binding : bindings) {
                    final Optional<WarpDeformer> warpOpt = SdkWarpDeformerBakeExecutor.findWarpDeformer(model, binding);
                    if (warpOpt.isEmpty()) {
                        missingDeformers.add(binding.warpDeformerId());
                        continue;
                    }
                    executedPlans.addAll(SdkWarpDeformerBakeExecutor.bakeBindingOnWarp(
                            model, rig, binding, warpOpt.get(), liveParams));
                }
                if (executedPlans.isEmpty()) {
                    throw new IllegalStateException(
                            "No bound WarpDeformer found in active model: " + String.join(", ", missingDeformers));
                }
                return List.copyOf(executedPlans);
            });
        } catch (final RuntimeException failure) {
            final String reason =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            logger.warn("Virtual bone WarpDeformer bake failed: " + reason);
            statusNotifier.accept("WARNING", i18n.format("status.bake_failed", reason));
            return List.of();
        }

        if (txResult == null || !txResult.successful()) {
            final String diagnostic = txResult == null
                    ? "transaction unavailable"
                    : txResult.outcome() + ": " + txResult.diagnosticId().orElse("unknown");
            logger.warn("Virtual bone WarpDeformer bake did not commit: " + diagnostic);
            statusNotifier.accept("WARNING", i18n.format("status.bake_failed", diagnostic));
            return List.of();
        }

        final List<WarpDeformerBaker.WarpBakePlan> plans = txResult.value().orElse(List.of());
        if (plans.isEmpty()) {
            statusNotifier.accept("WARNING", i18n.text("status.bake_no_bindings"));
            return List.of();
        }
        if (!missingDeformers.isEmpty()) {
            logger.warn("Skipped missing bound WarpDeformer(s) during bake: " + String.join(", ", missingDeformers));
        }
        final int totalKeyforms =
                plans.stream().mapToInt(p -> p.samples().size()).sum();
        statusNotifier.accept("INFO", i18n.format("status.baked", String.valueOf(totalKeyforms)));
        return plans;
    }

    /**
     * Compiles a rig into a native Cubism {@link NativeRigCompilationPlan} and executes it against
     * the active {@link CubismModel} inside a single undoable {@link AuthoringTransactionService}
     * transaction.
     *
     * @param rig target virtual bone rig
     * @param targetArtMeshIds optional native ArtMesh IDs for Glue Skinning
     * @return immutable native compilation plan
     */
    public NativeRigCompilationPlan compileRigToNativeObjects(
            final VirtualBoneRig rig, final List<String> targetArtMeshIds) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(targetArtMeshIds, "targetArtMeshIds");
        lastCompilationSucceeded = false;
        final NativeRigCompilationPlan plan = NativeRigCompiler.compile(rig, targetArtMeshIds);

        final Optional<CubismModel> activeModelOpt = activeModel();
        if (activeModelOpt.isEmpty()) {
            statusNotifier.accept("WARNING", i18n.format("status.compile_failed", "No active Cubism model"));
            return plan;
        }
        final CubismModel model = activeModelOpt.get();
        final AuthoringTransactionService tx = authoringTransactions();
        if (tx == null || tx == AuthoringTransactionService.Unavailable.INSTANCE) {
            statusNotifier.accept(
                    "WARNING", i18n.format("status.compile_failed", "AuthoringTransactionService unavailable"));
            return plan;
        }
        final SkinningService skinning = resolveSkinningService();
        if (!plan.skinningRequests().isEmpty()
                && (skinning == null
                        || skinning.inspect() == null
                        || !skinning.inspect().available())) {
            statusNotifier.accept("WARNING", i18n.format("status.compile_failed", "SkinningService unavailable"));
            return plan;
        }

        final AuthoringTransactionResult<NativeRigCompilationPlan> txResult;
        try {
            txResult = tx.execute(AuthoringTransactionOptions.of("Compile Virtual Bone Rig"), () -> {
                final Part parentPart = resolveParentPart(model, rig.parentPartId());
                final Map<String, RotationDeformer> createdById = new LinkedHashMap<>();
                for (final NativeRigCompilationPlan.RotationDeformerSpec spec : plan.rotationDeformers()) {
                    final RotationDeformer rotation = model.deformers().createRotation(spec.name(), parentPart, -1);
                    if (rotation == null) {
                        throw new IllegalStateException("Host createRotation returned null for " + spec.deformerId());
                    }
                    rotation.setId(new DeformerId(spec.deformerId()));
                    rotation.setBaseAngle(spec.baseAngleDeg());
                    rotation.replaceForm(
                            new RotationDeformerForm(0.0f, spec.originX(), spec.originY(), 1.0f, false, false));
                    if (spec.parentDeformerId().isPresent()) {
                        final RotationDeformer parentRot =
                                createdById.get(spec.parentDeformerId().get());
                        if (parentRot != null) {
                            rotation.setParent(parentRot, -1);
                        }
                    }
                    rotation.addRotationParameter(
                            spec.name() + " Rot",
                            new ParameterId(spec.rotationParameterId()),
                            spec.maxRotationAngleDeg());
                    createdById.put(spec.deformerId(), rotation);
                }
                for (final SkinningService.ApplyRequest request : plan.skinningRequests()) {
                    skinning.apply(request);
                }
                if (plan.physicsDocument().isPresent()) {
                    PhysicsSettings existingPhysics = null;
                    try {
                        existingPhysics = model.physicsSettings();
                    } catch (final RuntimeException ignored) {
                        // Fall back to generated physics defaults if reading existing settings is unsupported.
                    }
                    final PhysicsSettings.DocumentSpec mergedPhysics = NativeRigCompiler.mergePhysicsSettings(
                            existingPhysics, plan.physicsDocument().get());
                    model.replacePhysicsSettings(mergedPhysics);
                }
                return plan;
            });
        } catch (final RuntimeException failure) {
            final String reason =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            logger.warn("Virtual bone native compilation failed: " + reason);
            statusNotifier.accept("WARNING", i18n.format("status.compile_failed", reason));
            return plan;
        }

        if (txResult == null || !txResult.successful()) {
            final String diagnostic = txResult == null
                    ? "transaction unavailable"
                    : txResult.outcome() + ": " + txResult.diagnosticId().orElse("unknown");
            logger.warn("Virtual bone native compilation did not commit: " + diagnostic);
            statusNotifier.accept("WARNING", i18n.format("status.compile_failed", diagnostic));
            return plan;
        }

        lastCompilationSucceeded = true;
        if (!plan.skinningRequests().isEmpty()) {
            statusNotifier.accept("INFO", i18n.text("status.compiled"));
        } else if (plan.rotationDeformers().size() < 2) {
            statusNotifier.accept("INFO", i18n.text("status.compiled_skinning_skipped_short_chain"));
        } else {
            statusNotifier.accept("INFO", i18n.text("status.compiled_skinning_skipped_no_mesh"));
        }
        return plan;
    }

    /**
     * Creates a backing native {@link WarpDeformer} in the active model when supported by the host.
     *
     * @param displayName display name for the warp deformer
     * @param backingDeformerId backing deformer identifier
     */
    public void createBackingWarpDeformerIfSupported(final String displayName, final String backingDeformerId) {
        try {
            final CubismModel model = context.cubism().model().active();
            if (model == null || model.deformers() == null) {
                return;
            }
            final WarpDeformer warp = model.deformers().createWarp(displayName, null, -1, 2, 2);
            if (warp != null) {
                warp.setId(new DeformerId(backingDeformerId));
            }
        } catch (final RuntimeException unavailable) {
            // Host environment or headless test stub does not expose native WarpDeformer creation.
        }
    }

    private Optional<CubismModel> activeModel() {
        try {
            return Optional.ofNullable(context.cubism().model().active());
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private AuthoringTransactionService authoringTransactions() {
        try {
            return context.cubism().authoringTransactions();
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    private SkinningService resolveSkinningService() {
        final Optional<SkinningService> fromServices = context.services().find(SkinningService.class);
        if (fromServices.isPresent()) {
            return fromServices.get();
        }
        try {
            return context.cubism().skinning();
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    private static Part resolveParentPart(final CubismModel model, final Optional<PartId> parentPartId) {
        if (parentPartId.isEmpty()) {
            return null;
        }
        try {
            final var parts = model.parts();
            return parts == null ? null : parts.find(parentPartId.get());
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }
}

package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.core.CoreVersion;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocData;
import dev.turboism.sdk.cubism.core.MocInfo;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Unified, zero-side-effect, multi-stage Cubism runtime export preflight engine shared by MCP tools,
 * Python SDK clients, and Editor UI workflows.
 *
 * <p>Preflight evaluation is strictly read-only: it never mutates model state, never registers Undo
 * entries, never writes files to disk, and never consumes file grants. Optional in-memory MOC3 trial
 * export uses {@link CubismModel#exportMoc(CubismMocExportSettings)} and
 * {@link CoreRuntimeInfo#mocInspector()} entirely in memory.</p>
 */
@CubismEditor
public final class RuntimeExportPreflightEngine {

    private static final int MAX_RUNTIME_ID_LENGTH = 64;
    private static final Pattern RUNTIME_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_]+$");
    private static final Set<String> VALID_EXP3_BLENDS = Set.of("Add", "Multiply", "Overwrite");
    private static final int MAX_SCENES_PER_RUN = 64;
    private static final int MIN_V5_3_MAJOR = 5;
    private static final int MIN_V5_3_MINOR = 3;
    private static final int MIN_CDI_ARTMESH_PATCH = 5;
    private static final float COLOR_EPSILON = 1.0e-4F;

    private RuntimeExportPreflightEngine() {}

    /**
     * Executes a zero-side-effect cross-version MOC3 capability matrix scan against {@code model}
     * for {@code targetFormat} inside a {@link CubismModel.ReadScope}.
     *
     * @param model target Cubism model
     * @param targetFormat target MOC3 format to evaluate against
     * @param cancelled optional cooperative cancellation signal
     * @return deterministic, untruncated fidelity report for package persistence and policy assertions
     * @throws CancellationException when {@code cancelled} returns {@code true}
     */
    public static RuntimeExportFidelityReport scanFidelity(
            final CubismModel model, final CubismMocFormat targetFormat, final BooleanSupplier cancelled) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(targetFormat, "targetFormat");
        final BooleanSupplier checkCancelled = cancelled == null ? () -> false : cancelled;
        throwIfCancelled(checkCancelled);
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final ModelIndex index = ModelIndex.capture(model, checkCancelled);
            final FidelityCollector fidelityCollector = new FidelityCollector(Integer.MAX_VALUE);
            scanMoc3Capabilities(model, index, targetFormat, null, fidelityCollector, checkCancelled);
            return new RuntimeExportFidelityReport(
                    targetFormat, fidelityCollector.summary(), fidelityCollector.losses());
        }
    }

    /**
     * Evaluates the active Cubism model and associated runtime export assets from {@code cubism}.
     *
     * @param cubism Cubism host facade
     * @param options preflight configuration (null uses {@link RuntimeExportPreflightOptions#defaults()})
     * @return structured preflight report
     */
    public static RuntimeExportPreflightReport evaluate(
            final CubismFacade cubism, final RuntimeExportPreflightOptions options) {
        return evaluate(cubism, options, () -> false);
    }

    /**
     * Evaluates the active Cubism model and associated runtime export assets from {@code cubism},
     * supporting immediate cooperative cancellation.
     *
     * @param cubism Cubism host facade
     * @param options preflight configuration (null uses {@link RuntimeExportPreflightOptions#defaults()})
     * @param cancelled cancellation signal checked between stages and inside loops
     * @return structured preflight report
     * @throws CancellationException when {@code cancelled} returns {@code true}
     */
    public static RuntimeExportPreflightReport evaluate(
            final CubismFacade cubism, final RuntimeExportPreflightOptions options, final BooleanSupplier cancelled) {
        Objects.requireNonNull(cubism, "cubism");
        final RuntimeExportPreflightOptions effectiveOptions =
                options == null ? RuntimeExportPreflightOptions.defaults() : options;
        final BooleanSupplier checkCancelled = cancelled == null ? () -> false : cancelled;
        throwIfCancelled(checkCancelled);

        final CubismModel model = cubism.model().active();
        if (model == null) {
            throw new IllegalStateException("No active Cubism model is available for export preflight.");
        }
        final String hostVersion = resolveHostVersion(cubism);
        final String documentId =
                cubism.activeDocument().map(DocumentSnapshot::documentId).orElse("");
        final List<AnimationScene> scenes = collectModelScenes(model, effectiveOptions.sceneGuid());
        final String snapshotId = computeSnapshotId(documentId, model, scenes);

        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            return evaluate(
                    model,
                    scenes,
                    cubism.coreRuntime(),
                    cubism.physicsSimulator(),
                    cubism.expressionPose(),
                    cubism.owHitAreas(),
                    hostVersion,
                    snapshotId,
                    effectiveOptions,
                    checkCancelled);
        }
    }

    /**
     * Evaluates an explicit model and companion services in deterministic stage order without any
     * side effects.
     *
     * @param model target Cubism model
     * @param scenes optional animation scenes to validate (may be empty)
     * @param coreRuntime optional Core runtime metadata and MOC inspector
     * @param physicsSimulator optional native physics simulator service
     * @param expressionPose optional native Original Workflow expression/pose service
     * @param owHitAreas optional native Original Workflow HitArea service
     * @param hostVersion optional Cubism Editor host version string (e.g. {@code "5.3.05"})
     * @param sourceSnapshotId optional source snapshot identifier (computed automatically when blank)
     * @param options preflight configuration (null uses {@link RuntimeExportPreflightOptions#defaults()})
     * @param cancelled cancellation signal checked between stages and inside loops
     * @return structured preflight report
     * @throws CancellationException when {@code cancelled} returns {@code true}
     */
    public static RuntimeExportPreflightReport evaluate(
            final CubismModel model,
            final List<AnimationScene> scenes,
            final CoreRuntimeInfo coreRuntime,
            final PhysicsSimulatorService physicsSimulator,
            final NativeExpressionPoseService expressionPose,
            final OwHitAreaService owHitAreas,
            final String hostVersion,
            final String sourceSnapshotId,
            final RuntimeExportPreflightOptions options,
            final BooleanSupplier cancelled) {
        Objects.requireNonNull(model, "model");
        final RuntimeExportPreflightOptions opts = options == null ? RuntimeExportPreflightOptions.defaults() : options;
        final BooleanSupplier checkCancelled = cancelled == null ? () -> false : cancelled;
        throwIfCancelled(checkCancelled);

        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final List<AnimationScene> boundedScenes = selectScenes(scenes, opts.sceneGuid());
            final CubismMocFormat targetFormat = resolveTargetFormat(model, hostVersion, opts);
            final String snapshotId = (sourceSnapshotId == null || sourceSnapshotId.isBlank())
                    ? computeSnapshotId("", model, boundedScenes)
                    : sourceSnapshotId;

            final ModelIndex index = ModelIndex.capture(model, checkCancelled);
            final RuntimeAnimationExportSettings animSettings = effectiveAnimationSettings(opts);
            final List<SceneIndex> sceneIndices =
                    captureSceneIndices(boundedScenes, index, opts, animSettings, checkCancelled);
            final IssueCollector collector = new IssueCollector(opts.maxFindings());
            final FidelityCollector fidelityCollector = new FidelityCollector(opts.maxFindings());
            final List<RuntimeExportPreflightStageSummary> stageSummaries = new ArrayList<>();

            for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
                throwIfCancelled(checkCancelled);
                if (!opts.includesStage(stage)) {
                    stageSummaries.add(new RuntimeExportPreflightStageSummary(
                            stage,
                            RuntimeExportPreflightStageStatus.SKIPPED,
                            0,
                            0,
                            0,
                            "Excluded by preflight options."));
                    continue;
                }
                final StageOutcome outcome =
                        switch (stage) {
                            case MOC3 ->
                                runMoc3Stage(
                                        model,
                                        index,
                                        targetFormat,
                                        hostVersion,
                                        coreRuntime,
                                        opts,
                                        collector,
                                        fidelityCollector,
                                        checkCancelled);
                            case TEXTURES -> runTexturesStage(model, opts, collector, checkCancelled);
                            case MOTION3 ->
                                runMotion3Stage(sceneIndices, opts, animSettings, collector, checkCancelled);
                            case EXP3 ->
                                runExp3Stage(
                                        model,
                                        index,
                                        boundedScenes,
                                        sceneIndices,
                                        expressionPose,
                                        opts,
                                        animSettings,
                                        collector,
                                        checkCancelled);
                            case POSE3 ->
                                runPose3Stage(
                                        model, index, expressionPose, opts, animSettings, collector, checkCancelled);
                            case USERDATA3 ->
                                runUserData3Stage(
                                        model, index, boundedScenes, opts, animSettings, collector, checkCancelled);
                            case FADE -> runFadeStage(index, sceneIndices, animSettings, collector, checkCancelled);
                            case CDI3 -> runCdi3Stage(model, index, hostVersion, opts, collector, checkCancelled);
                            case MODEL3 -> runModel3Stage(model, index, owHitAreas, opts, collector, checkCancelled);
                            case PHYSICS3 ->
                                runPhysics3Stage(model, index, physicsSimulator, opts, collector, checkCancelled);
                        };
                stageSummaries.add(collector.summarizeStage(stage, outcome.skipped(), outcome.summary()));
            }

            final RuntimeExportPreflightDecision decision = collector.totalErrors() > 0
                    ? RuntimeExportPreflightDecision.BLOCKED
                    : RuntimeExportPreflightDecision.READY;

            return new RuntimeExportPreflightReport(
                    decision,
                    targetFormat,
                    snapshotId,
                    stageSummaries,
                    collector.issues(),
                    collector.totalIssues(),
                    collector.totalErrors(),
                    collector.totalWarnings(),
                    collector.truncated(),
                    opts.maxFindings(),
                    fidelityCollector.losses(),
                    fidelityCollector.summary());
        }
    }

    // ---- Stage 1: moc3 ------------------------------------------------------

    private static StageOutcome runMoc3Stage(
            final CubismModel model,
            final ModelIndex index,
            final CubismMocFormat targetFormat,
            final String hostVersion,
            final CoreRuntimeInfo coreRuntime,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final FidelityCollector fidelityCollector,
            final BooleanSupplier cancelled) {
        validateRuntimeIds(RuntimeExportPreflightStage.MOC3, "parameter", index.parameterEntries, collector, cancelled);
        validateRuntimeIds(RuntimeExportPreflightStage.MOC3, "part", index.partEntries, collector, cancelled);
        validateRuntimeIds(RuntimeExportPreflightStage.MOC3, "art_mesh", index.drawableEntries, collector, cancelled);
        validateRuntimeIds(RuntimeExportPreflightStage.MOC3, "deformer", index.deformerEntries, collector, cancelled);
        validateRuntimeIds(RuntimeExportPreflightStage.MOC3, "glue", index.glueEntries, collector, cancelled);

        // Parameter range & default checks
        for (final Parameter param : index.parameters) {
            throwIfCancelled(cancelled);
            final String id = param.id().value();
            final String name = param.name().orElse(id);
            try {
                final float min = param.getMinimumValue();
                final float max = param.getMaximumValue();
                final float def = param.getDefaultValue();
                if (!Float.isFinite(min) || !Float.isFinite(max) || !Float.isFinite(def)) {
                    collector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "parameter",
                            name,
                            "MOC3_PARAMETER_NON_FINITE_RANGE",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Parameter '" + id + "' has non-finite min/default/max values.",
                            "Set finite minimum, default, and maximum values on parameter '" + id + "'.",
                            List.of(id));
                } else if (min > max || def < min || def > max) {
                    collector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "parameter",
                            name,
                            "MOC3_PARAMETER_INVALID_RANGE",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Parameter '" + id + "' has invalid range [" + min + ", " + max + "] with default " + def
                                    + ".",
                            "Ensure minimum <= default <= maximum for parameter '" + id + "'.",
                            List.of(id));
                }
            } catch (UnsupportedOperationException ignored) {
                // Backend does not expose parameter range metadata.
            }
        }

        // Unresolved parameter bindings on drawables and deformers
        for (final Drawable drawable : index.drawables) {
            throwIfCancelled(cancelled);
            final String id = drawable.id().value();
            final String name = safeName(drawable);
            final List<ParameterId> bound = safeList(drawable::parameterIds);
            for (final ParameterId paramId : bound) {
                if (paramId == null || !index.parameterIds.contains(paramId.value())) {
                    final String missing = paramId == null ? "" : paramId.value();
                    collector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "art_mesh",
                            name,
                            "MOC3_UNRESOLVED_PARAMETER_BINDING",
                            RuntimeExportPreflightSeverity.ERROR,
                            "ArtMesh '" + id + "' binds unknown parameter '" + missing + "'.",
                            "Remove or rebind the missing parameter '" + missing + "' on ArtMesh '" + id + "'.",
                            missing.isEmpty() ? List.of(id) : List.of(id, missing));
                }
            }
        }
        for (final Deformer deformer : index.deformers) {
            throwIfCancelled(cancelled);
            final String id = deformer.id().value();
            final String name = safeName(deformer);
            final List<ParameterId> bound = safeList(deformer::parameterIds);
            for (final ParameterId paramId : bound) {
                if (paramId == null || !index.parameterIds.contains(paramId.value())) {
                    final String missing = paramId == null ? "" : paramId.value();
                    collector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "deformer",
                            name,
                            "MOC3_UNRESOLVED_PARAMETER_BINDING",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Deformer '" + id + "' binds unknown parameter '" + missing + "'.",
                            "Remove or rebind the missing parameter '" + missing + "' on Deformer '" + id + "'.",
                            missing.isEmpty() ? List.of(id) : List.of(id, missing));
                }
            }
        }

        // Target format version compatibility checks
        if (targetFormat == CubismMocFormat.V5_03_00
                && hostVersion != null
                && !hostVersion.isBlank()
                && !isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, 0)) {
            collector.add(
                    RuntimeExportPreflightStage.MOC3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "MOC3_TARGET_FORMAT_UNSUPPORTED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Target format V5_03_00 requires Cubism Editor 5.3.00 or later (host is " + hostVersion + ").",
                    "Select V5_00_00 or upgrade Cubism Editor to 5.3.00+.",
                    List.of(model.id().value()));
        }

        scanMoc3Capabilities(model, index, targetFormat, collector, fidelityCollector, cancelled);

        // Core runtime availability & optional in-memory MOC3 export + Core inspection trial
        final boolean coreAvailable = coreRuntime != null
                && coreRuntime.isAvailable()
                && coreRuntime.capabilities() != null
                && coreRuntime.capabilities().mocInspection();
        if (!coreAvailable) {
            final RuntimeExportPreflightSeverity sev = opts.runInMemoryMocTrial()
                    ? RuntimeExportPreflightSeverity.ERROR
                    : RuntimeExportPreflightSeverity.WARNING;
            collector.add(
                    RuntimeExportPreflightStage.MOC3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "MOC3_CORE_UNAVAILABLE",
                    sev,
                    "Cubism Core MOC inspection runtime is unavailable.",
                    "Ensure Cubism Core native library is loaded before running MOC3 binary verification.",
                    List.of(model.id().value()));
        } else if (opts.runInMemoryMocTrial()) {
            runInMemoryMocTrial(model, targetFormat, coreRuntime, opts, collector);
        }

        return StageOutcome.ran("Checked "
                + index.parameters.size() + " parameters, "
                + index.parts.size() + " parts, "
                + index.drawables.size() + " ArtMeshes, "
                + index.deformers.size() + " deformers for " + targetFormat.name() + ".");
    }

    private static void scanMoc3Capabilities(
            final CubismModel model,
            final ModelIndex index,
            final CubismMocFormat targetFormat,
            final IssueCollector collector,
            final FidelityCollector fidelityCollector,
            final BooleanSupplier cancelled) {
        final MocTargetCapabilityMatrix matrix = MocTargetCapabilityMatrix.standard();

        // 1. Model Aliases (V5_03_00)
        if (!matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_MODEL_ALIAS)) {
            final MocTargetCapabilityMatrix.FeatureRule rule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_MODEL_ALIAS);
            final List<Alias> aliases = safeList(() -> model.aliases().all());
            for (final Alias alias : aliases) {
                throwIfCancelled(cancelled);
                final String aliasId = alias.id().value();
                final String aliasName = alias.name() == null || alias.name().isBlank() ? aliasId : alias.name();
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        aliasId,
                        "alias",
                        aliasName,
                        rule,
                        targetFormat,
                        rule.note());
                if (collector != null) {
                    collector.add(
                            RuntimeExportPreflightStage.MOC3,
                            aliasId,
                            "alias",
                            alias.name(),
                            "MOC3_FEATURE_REQUIRES_V5_03_00",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Model Alias '" + aliasId + "' requires target format V5_03_00, but target is "
                                    + targetFormat.name() + ".",
                            "Switch targetFormat to V5_03_00 or remove Model Aliases before exporting to "
                                    + targetFormat.name() + ".",
                            List.of(aliasId));
                }
            }
        }

        // 2. Part Clipping Masks (V5_03_00)
        if (!matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_PART_CLIPPING_MASK)) {
            final MocTargetCapabilityMatrix.FeatureRule rule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_PART_CLIPPING_MASK);
            for (final Part part : index.parts) {
                throwIfCancelled(cancelled);
                final List<ArtMeshId> masks = safeList(part::maskIds);
                if (!masks.isEmpty()) {
                    final String partId = part.id().value();
                    final String partName = part.name() == null || part.name().isBlank() ? partId : part.name();
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            partId,
                            "part",
                            partName,
                            rule,
                            targetFormat,
                            rule.note());
                    if (collector != null) {
                        collector.add(
                                RuntimeExportPreflightStage.MOC3,
                                partId,
                                "part",
                                part.name(),
                                "MOC3_FEATURE_REQUIRES_V5_03_00",
                                RuntimeExportPreflightSeverity.ERROR,
                                "Part '" + partId + "' uses Part Clipping Masks which require V5_03_00, but target is "
                                        + targetFormat.name() + ".",
                                "Switch targetFormat to V5_03_00 or move clipping masks to individual ArtMeshes.",
                                List.of(partId));
                    }
                }
            }
        }

        // 3. Parameters: BlendShape (V5_00_00) and Repeat (V4_00_00)
        final boolean supportsBlendShape = matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_BLEND_SHAPE);
        final boolean supportsRepeat =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_PARAMETER_REPEAT);
        if (!supportsBlendShape || !supportsRepeat) {
            final MocTargetCapabilityMatrix.FeatureRule blendShapeRule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_BLEND_SHAPE);
            final MocTargetCapabilityMatrix.FeatureRule repeatRule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_PARAMETER_REPEAT);
            for (final Parameter param : index.parameters) {
                throwIfCancelled(cancelled);
                final String paramId = param.id().value();
                final String paramName = param.name().orElse(paramId);
                if (!supportsBlendShape) {
                    final ParameterType type = safeCall(param::type, ParameterType.UNKNOWN);
                    if (type == ParameterType.BLEND_SHAPE) {
                        fidelityCollector.add(
                                RuntimeExportPreflightStage.MOC3,
                                paramId,
                                "parameter",
                                paramName,
                                blendShapeRule,
                                targetFormat,
                                blendShapeRule.note());
                    }
                }
                if (!supportsRepeat) {
                    final Optional<Boolean> repeat = safeCall(param::repeat, Optional.empty());
                    if (repeat != null && repeat.orElse(false)) {
                        fidelityCollector.add(
                                RuntimeExportPreflightStage.MOC3,
                                paramId,
                                "parameter",
                                paramName,
                                repeatRule,
                                targetFormat,
                                repeatRule.note());
                    }
                }
            }
        }

        // 4. ArtPaths (V5_00_00)
        if (!matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_ART_PATH)) {
            final MocTargetCapabilityMatrix.FeatureRule artPathRule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_ART_PATH);
            final List<ArtPath> artPaths = safeList(() -> model.artPaths().all());
            for (final ArtPath artPath : artPaths) {
                throwIfCancelled(cancelled);
                final String artPathId = artPath.id().value();
                final String artPathName = safeName(artPath);
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        artPathId,
                        "art_path",
                        artPathName,
                        artPathRule,
                        targetFormat,
                        artPathRule.note());
            }
        }

        // 5. Drawables: BlendMode.ADVANCED (V5_03_00), MultiplyColor/ScreenColor (V4_02_00),
        //    InvertedMask (V4_00_00), Excess parameter bindings (V3_03_00)
        final boolean supportsAdvancedBlend =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_ADVANCED_BLEND_MODE);
        final boolean supportsMultiplyColor =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_MULTIPLY_COLOR);
        final boolean supportsScreenColor =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_SCREEN_COLOR);
        final boolean supportsInvertedMask =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_INVERTED_MASK);
        final int maxBindings = matrix.maxParameterBindingsPerObject(targetFormat);
        final MocTargetCapabilityMatrix.FeatureRule advancedBlendRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_ADVANCED_BLEND_MODE);
        final MocTargetCapabilityMatrix.FeatureRule multiplyColorRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_MULTIPLY_COLOR);
        final MocTargetCapabilityMatrix.FeatureRule screenColorRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_SCREEN_COLOR);
        final MocTargetCapabilityMatrix.FeatureRule invertedMaskRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_INVERTED_MASK);
        final MocTargetCapabilityMatrix.FeatureRule excessBindingsRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_EXCESS_PARAMETER_BINDINGS);

        for (final Drawable drawable : index.drawables) {
            throwIfCancelled(cancelled);
            final String id = drawable.id().value();
            final String name = safeName(drawable);
            if (!supportsAdvancedBlend) {
                final BlendMode mode = safeCall(drawable::blendMode, BlendMode.UNKNOWN);
                if (mode == BlendMode.ADVANCED) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "art_mesh",
                            name,
                            advancedBlendRule,
                            targetFormat,
                            advancedBlendRule.note());
                }
            }
            if (!supportsMultiplyColor) {
                final Color multiply = safeCall(drawable::multiplyColor, null);
                if (multiply != null && !isDefaultMultiplyColor(multiply)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "art_mesh",
                            name,
                            multiplyColorRule,
                            targetFormat,
                            multiplyColorRule.note());
                }
            }
            if (!supportsScreenColor) {
                final Color screen = safeCall(drawable::screenColor, null);
                if (screen != null && !isDefaultScreenColor(screen)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "art_mesh",
                            name,
                            screenColorRule,
                            targetFormat,
                            screenColorRule.note());
                }
            }
            if (!supportsInvertedMask && safeBoolean(drawable::invertedMask)) {
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        id,
                        "art_mesh",
                        name,
                        invertedMaskRule,
                        targetFormat,
                        invertedMaskRule.note());
            }
            final List<ParameterId> bound = safeList(drawable::parameterIds);
            if (bound.size() > maxBindings) {
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        id,
                        "art_mesh",
                        name,
                        excessBindingsRule,
                        targetFormat,
                        "ArtMesh '" + id + "' binds " + bound.size() + " parameters, exceeding " + targetFormat.name()
                                + " limit of " + maxBindings + ". " + excessBindingsRule.note());
            }
        }

        // 6. Deformers: MultiplyColor/ScreenColor (V4_02_00), Excess parameter bindings (V3_03_00)
        for (final Deformer deformer : index.deformers) {
            throwIfCancelled(cancelled);
            final String id = deformer.id().value();
            final String name = safeName(deformer);
            if (!supportsMultiplyColor) {
                final Color multiply = safeCall(deformer::multiplyColor, null);
                if (multiply != null && !isDefaultMultiplyColor(multiply)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "deformer",
                            name,
                            multiplyColorRule,
                            targetFormat,
                            multiplyColorRule.note());
                }
            }
            if (!supportsScreenColor) {
                final Color screen = safeCall(deformer::screenColor, null);
                if (screen != null && !isDefaultScreenColor(screen)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "deformer",
                            name,
                            screenColorRule,
                            targetFormat,
                            screenColorRule.note());
                }
            }
            final List<ParameterId> bound = safeList(deformer::parameterIds);
            if (bound.size() > maxBindings) {
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        id,
                        "deformer",
                        name,
                        excessBindingsRule,
                        targetFormat,
                        "Deformer '" + id + "' binds " + bound.size() + " parameters, exceeding " + targetFormat.name()
                                + " limit of " + maxBindings + ". " + excessBindingsRule.note());
            }
        }
    }

    private static boolean isDefaultMultiplyColor(final Color color) {
        return Math.abs(color.red() - 1.0F) <= COLOR_EPSILON
                && Math.abs(color.green() - 1.0F) <= COLOR_EPSILON
                && Math.abs(color.blue() - 1.0F) <= COLOR_EPSILON;
    }

    private static boolean isDefaultScreenColor(final Color color) {
        return Math.abs(color.red()) <= COLOR_EPSILON
                && Math.abs(color.green()) <= COLOR_EPSILON
                && Math.abs(color.blue()) <= COLOR_EPSILON;
    }

    private static <T> T safeCall(final java.util.function.Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value == null ? fallback : value;
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static boolean safeBoolean(final BooleanSupplier supplier) {
        try {
            return supplier.getAsBoolean();
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private static String safeName(final ArtPath artPath) {
        try {
            final String name = artPath.name();
            return name == null || name.isBlank() ? artPath.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return artPath.id().value();
        }
    }

    private static void runInMemoryMocTrial(
            final CubismModel model,
            final CubismMocFormat targetFormat,
            final CoreRuntimeInfo coreRuntime,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector) {
        final CubismMocExportSettings settings = opts.mocExportSettings()
                .orElseGet(() -> new CubismMocExportSettings(
                        0.0F,
                        0.0F,
                        1000.0F,
                        false,
                        false,
                        false,
                        false,
                        true,
                        false,
                        Optional.of(targetFormat),
                        false,
                        false));
        try {
            final CubismMocExport exported = model.exportMoc(settings);
            final byte[] mocBytes = exported == null ? null : exported.moc3();
            if (mocBytes == null || mocBytes.length == 0) {
                collector.add(
                        RuntimeExportPreflightStage.MOC3,
                        model.id().value(),
                        "model",
                        safeModelName(model),
                        "MOC3_TRIAL_EXPORT_FAILED",
                        RuntimeExportPreflightSeverity.ERROR,
                        "In-memory MOC3 trial export returned empty bytes.",
                        "Verify model structure and atlas state before exporting.",
                        List.of(model.id().value()));
                return;
            }
            final MocInfo info = coreRuntime.mocInspector().inspect(MocData.copyOf(mocBytes));
            if (info == null || info.consistency() != MocConsistency.CONSISTENT) {
                final String status = info == null ? "NULL" : info.consistency().name();
                collector.add(
                        RuntimeExportPreflightStage.MOC3,
                        model.id().value(),
                        "model",
                        safeModelName(model),
                        "MOC3_CORE_INCONSISTENT",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Cubism Core reported MOC3 consistency " + status + " for in-memory trial export.",
                        "Inspect corrupted geometry, masks, or deformer bindings and retry export preflight.",
                        List.of(model.id().value()));
            }
        } catch (RuntimeException failure) {
            collector.add(
                    RuntimeExportPreflightStage.MOC3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "MOC3_TRIAL_EXPORT_FAILED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "In-memory MOC3 trial export failed: " + safeMessage(failure),
                    "Resolve blocking model/atlas issues reported in preflight and re-run.",
                    List.of(model.id().value()));
        }
    }

    // ---- Stage 2: textures --------------------------------------------------

    private static StageOutcome runTexturesStage(
            final CubismModel model,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        final ModelTextures textures;
        try {
            textures = model.textures();
        } catch (UnsupportedOperationException unavailable) {
            return StageOutcome.skipped("Texture library access is unavailable on this backend.");
        }
        final List<AtlasTexture> atlases = textures == null ? List.of() : safeList(textures::textureAtlases);
        if (atlases.isEmpty()) {
            collector.add(
                    RuntimeExportPreflightStage.TEXTURES,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "TEXTURES_ATLAS_MISSING",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Model has no texture atlas pages configured.",
                    "Generate and pack at least one texture atlas before exporting MOC3.",
                    List.of(model.id().value()));
            return StageOutcome.ran("No texture atlases found.");
        }

        long totalPixels = 0L;
        for (final AtlasTexture atlas : atlases) {
            throwIfCancelled(cancelled);
            final String atlasId = atlas.id().value();
            final String atlasName = atlas.name() == null ? atlasId : atlas.name();
            final int width = atlas.width();
            final int height = atlas.height();
            if (width <= 0 || height <= 0) {
                collector.add(
                        RuntimeExportPreflightStage.TEXTURES,
                        atlasId,
                        "texture_atlas",
                        atlasName,
                        "TEXTURES_ATLAS_INVALID_DIMENSIONS",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Texture atlas '" + atlasName + "' has invalid dimensions " + width + "x" + height + ".",
                        "Resize texture atlas '" + atlasName + "' to valid positive power-of-two dimensions.",
                        List.of(atlasId));
                continue;
            }
            if (width > opts.maxTextureDimension() || height > opts.maxTextureDimension()) {
                collector.add(
                        RuntimeExportPreflightStage.TEXTURES,
                        atlasId,
                        "texture_atlas",
                        atlasName,
                        "TEXTURES_ATLAS_DIMENSION_EXCEEDED",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Texture atlas '" + atlasName + "' (" + width + "x" + height + ") exceeds per-page limit of "
                                + opts.maxTextureDimension() + "px.",
                        "Reduce atlas size or split across multiple texture atlas pages.",
                        List.of(atlasId));
            }
            if (atlas.modelImageCount() <= 0) {
                collector.add(
                        RuntimeExportPreflightStage.TEXTURES,
                        atlasId,
                        "texture_atlas",
                        atlasName,
                        "TEXTURES_ATLAS_EMPTY",
                        RuntimeExportPreflightSeverity.WARNING,
                        "Texture atlas '" + atlasName + "' has 0 placed model images.",
                        "Remove the unused atlas page or place model images on it.",
                        List.of(atlasId));
            }
            totalPixels = Math.addExact(totalPixels, (long) width * height);
        }

        if (totalPixels > opts.maxTotalTexturePixels()) {
            collector.add(
                    RuntimeExportPreflightStage.TEXTURES,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "TEXTURES_PIXEL_BUDGET_EXCEEDED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Total texture atlas pixel count (" + totalPixels + ") exceeds budget ("
                            + opts.maxTotalTexturePixels() + ").",
                    "Downscale texture atlas pages or increase textureScale divisor.",
                    atlases.stream().map(a -> a.id().value()).toList());
        }

        return StageOutcome.ran(
                "Checked " + atlases.size() + " texture atlas page(s), " + totalPixels + " total pixels.");
    }

    // ---- Stage 3: motion3 ---------------------------------------------------

    private static StageOutcome runMotion3Stage(
            final List<SceneIndex> sceneIndices,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (sceneIndices.isEmpty()) {
            return StageOutcome.skipped("No animation scenes available for motion3 validation.");
        }
        for (final SceneIndex sceneIndex : sceneIndices) {
            throwIfCancelled(cancelled);
            final AnimationScene scene = sceneIndex.scene;
            final String sceneId = scene.guid() == null ? "" : scene.guid();
            final String sceneName = scene.name() == null ? sceneId : scene.name();
            final double fps = scene.framesPerSecond();
            boolean sceneHasFatalTiming = false;
            if (!Double.isFinite(fps) || fps <= 0.0) {
                sceneHasFatalTiming = true;
                collector.add(
                        RuntimeExportPreflightStage.MOTION3,
                        sceneId,
                        "animation_scene",
                        sceneName,
                        "MOTION3_INVALID_FPS",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Animation scene '" + sceneName + "' has invalid FPS (" + fps + ").",
                        "Set a finite positive frame rate (e.g. 30 or 60 FPS) on scene '" + sceneName + "'.",
                        List.of(sceneId));
            }
            if (scene.durationFrames() < 0) {
                sceneHasFatalTiming = true;
                collector.add(
                        RuntimeExportPreflightStage.MOTION3,
                        sceneId,
                        "animation_scene",
                        sceneName,
                        "MOTION3_INVALID_DURATION",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Animation scene '" + sceneName + "' has negative duration (" + scene.durationFrames()
                                + " frames).",
                        "Set a non-negative duration on scene '" + sceneName + "'.",
                        List.of(sceneId));
            }

            for (final RuntimeExportPreflightIssue finding : sceneIndex.motion3Findings) {
                throwIfCancelled(cancelled);
                collector.add(finding);
            }

            if (!sceneHasFatalTiming) {
                try {
                    RuntimeAnimationExporter.validateMotion3Preflight(
                            scene, sceneIndex.exportableAttributes, sceneIndex.trackUserDataEvents, animSettings);
                } catch (RuntimeException failure) {
                    collector.add(
                            RuntimeExportPreflightStage.MOTION3,
                            sceneId,
                            "animation_scene",
                            sceneName,
                            "MOTION3_SCHEMA_VALIDATION_FAILED",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Motion3 serialization/schema check failed for scene '" + sceneName + "': "
                                    + safeMessage(failure),
                            "Fix invalid animation curves, timestamps, or metadata in scene '" + sceneName + "'.",
                            List.of(sceneId));
                }
                if (scene.durationFrames() > 0 && (scene.loopMotion() || opts.checkLoopContinuity())) {
                    checkSceneLoopSeamContinuity(sceneIndex, sceneId, sceneName, collector, cancelled);
                }
            }
        }
        return StageOutcome.ran("Checked " + sceneIndices.size() + " animation scene(s) for motion3.");
    }

    private static void checkSceneLoopSeamContinuity(
            final SceneIndex sceneIndex,
            final String sceneId,
            final String sceneName,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        final AnimationScene scene = sceneIndex.scene;
        final int loopStartFrame = scene.startFrame();
        final int loopEndFrame = loopStartFrame + scene.durationFrames();
        for (final RuntimeAnimationExporter.ExportableAttribute ea : sceneIndex.exportableAttributes) {
            throwIfCancelled(cancelled);
            final AnimationAttribute attr = ea.attribute();
            if (attr.kind() != AnimationAttributeKind.FLOAT && attr.kind() != AnimationAttributeKind.INTEGER) {
                continue;
            }
            final List<AnimationKeyframe> keys = ea.keyframes() != null ? ea.keyframes() : safeList(attr::keyframes);
            if (keys.isEmpty()) {
                continue;
            }
            final int localStart = loopStartFrame - ea.trackStartFrame();
            final int localEnd = loopEndFrame - ea.trackStartFrame();
            final AnimationCurveTools.LoopSeamContinuity continuity;
            try {
                continuity = AnimationCurveTools.assessLoopSeamContinuity(keys, localStart, localEnd);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            final String targetId = attr.parameterId()
                    .map(ParameterId::value)
                    .orElseGet(() -> attr.partId().map(p -> p.value()).orElse(attr.id()));
            final String objectKind = attr.parameterId().isPresent()
                    ? "parameter"
                    : (attr.partId().isPresent() ? "part" : "animation_attribute");
            final String attrName = attr.name() == null || attr.name().isBlank() ? targetId : attr.name();
            if (!continuity.valueContinuous()) {
                collector.add(
                        RuntimeExportPreflightStage.MOTION3,
                        targetId,
                        objectKind,
                        attrName,
                        "MOTION3_LOOP_VALUE_DISCONTINUITY",
                        RuntimeExportPreflightSeverity.WARNING,
                        String.format(
                                Locale.ROOT,
                                "Looping scene '%s' curve '%s' has boundary value discontinuity %.6f (start=%.6f at frame %d, end=%.6f at frame %d).",
                                sceneName,
                                targetId,
                                continuity.valueDiscontinuity(),
                                continuity.startValue(),
                                loopStartFrame,
                                continuity.endValue(),
                                loopEndFrame),
                        "Run closeLoop on attribute '" + attr.guid() + "' (or align keyframes at frames "
                                + loopStartFrame + " and " + loopEndFrame + ") to eliminate loop seam pop.",
                        List.of(sceneId, targetId));
            }
            if (!continuity.tangentContinuous()
                    && continuity.tangentDiscontinuity().isPresent()) {
                collector.add(
                        RuntimeExportPreflightStage.MOTION3,
                        targetId,
                        objectKind,
                        attrName,
                        "MOTION3_LOOP_TANGENT_DISCONTINUITY",
                        RuntimeExportPreflightSeverity.WARNING,
                        String.format(
                                Locale.ROOT,
                                "Looping scene '%s' curve '%s' has boundary tangent slope discontinuity %.6f (startSlope=%.6f, endSlope=%.6f across [%d, %d]).",
                                sceneName,
                                targetId,
                                continuity.tangentDiscontinuity().getAsDouble(),
                                continuity.startOutSlope().orElse(0.0),
                                continuity.endInSlope().orElse(0.0),
                                loopStartFrame,
                                loopEndFrame),
                        "Run closeLoop with alignTangents=true on attribute '" + attr.guid()
                                + "' to align C1 Bezier handles across the loop seam.",
                        List.of(sceneId, targetId));
            }
        }
    }

    // ---- Stage 4: exp3 ------------------------------------------------------

    private static StageOutcome runExp3Stage(
            final CubismModel model,
            final ModelIndex index,
            final List<AnimationScene> scenes,
            final List<SceneIndex> sceneIndices,
            final NativeExpressionPoseService expressionPose,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeExpressions()) {
            return StageOutcome.skipped("Expression checks disabled by options.");
        }
        int checkedCount = 0;

        // 1. Explicit expression parameters in options
        for (final RuntimeAnimationExportSettings.ExpressionParameter ep : animSettings.expressionParameters()) {
            throwIfCancelled(cancelled);
            checkedCount++;
            validateExpressionParam("expression", ep.id(), ep.value(), ep.blend(), index, collector);
        }

        // 2. Native OW expressions if OWViewer project is loaded
        if (expressionPose != null) {
            try {
                final NativeExpressionPoseService.ViewerWindowState ws = expressionPose.windowState();
                if (ws != null && ws.projectLoaded()) {
                    for (final NativeExpressionPoseService.ExpressionSnapshot expr : expressionPose.listExpressions()) {
                        throwIfCancelled(cancelled);
                        checkedCount++;
                        for (final NativeExpressionPoseService.ExpressionParameterSnapshot p : expr.parameters()) {
                            if (!p.enabled()) {
                                continue;
                            }
                            validateExpressionParam(
                                    expr.name(),
                                    p.parameterId(),
                                    p.value(),
                                    p.blendMode().exp3Name(),
                                    index,
                                    collector);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // OWViewer closed or unavailable; do not fabricate errors.
            }
        }

        // 3. Structured schema check via RuntimeAnimationExporter when explicit expression params or scenes exist
        if (!animSettings.expressionParameters().isEmpty() || !scenes.isEmpty()) {
            try {
                if (!animSettings.expressionParameters().isEmpty()) {
                    RuntimeAnimationExporter.validateExp3Preflight(index.parameters, animSettings);
                } else {
                    final SceneIndex firstScene = sceneIndices.get(0);
                    RuntimeAnimationExporter.validateExp3Preflight(
                            firstScene.scene, firstScene.exportableAttributes, animSettings);
                }
            } catch (RuntimeException failure) {
                collector.add(
                        RuntimeExportPreflightStage.EXP3,
                        model.id().value(),
                        "expression",
                        animSettings.baseName(),
                        "EXP3_SCHEMA_VALIDATION_FAILED",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Expression3 serialization/schema check failed: " + safeMessage(failure),
                        "Verify expression parameter IDs, finite values, blend modes, and fade timings.",
                        List.of(model.id().value()));
            }
        }

        if (checkedCount == 0 && scenes.isEmpty()) {
            return StageOutcome.skipped("No explicit or Original Workflow expressions configured.");
        }
        return StageOutcome.ran("Checked " + checkedCount + " expression entry/entries.");
    }

    private static void validateExpressionParam(
            final String exprName,
            final String paramId,
            final double value,
            final String blend,
            final ModelIndex index,
            final IssueCollector collector) {
        if (paramId == null || paramId.isBlank() || !index.parameterIds.contains(paramId)) {
            collector.add(
                    RuntimeExportPreflightStage.EXP3,
                    paramId == null ? "" : paramId,
                    "expression",
                    exprName,
                    "EXP3_UNRESOLVED_PARAMETER_REF",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Expression '" + exprName + "' references unknown parameter '" + paramId + "'.",
                    "Bind expression '" + exprName + "' to an existing model parameter or remove '" + paramId + "'.",
                    paramId == null || paramId.isBlank() ? List.of() : List.of(paramId));
        }
        if (!Double.isFinite(value)) {
            collector.add(
                    RuntimeExportPreflightStage.EXP3,
                    paramId == null ? "" : paramId,
                    "expression",
                    exprName,
                    "EXP3_INVALID_VALUE",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Expression '" + exprName + "' has non-finite value for parameter '" + paramId + "'.",
                    "Set a finite numeric value on parameter '" + paramId + "' in expression '" + exprName + "'.",
                    paramId == null ? List.of() : List.of(paramId));
        }
        if (blend == null || !VALID_EXP3_BLENDS.contains(blend)) {
            collector.add(
                    RuntimeExportPreflightStage.EXP3,
                    paramId == null ? "" : paramId,
                    "expression",
                    exprName,
                    "EXP3_INVALID_BLEND_MODE",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Expression '" + exprName + "' uses unsupported blend mode '" + blend + "' for parameter '"
                            + paramId + "'.",
                    "Use one of Add, Multiply, or Overwrite.",
                    paramId == null ? List.of() : List.of(paramId));
        }
    }

    // ---- Stage 5: pose3 -----------------------------------------------------

    private static StageOutcome runPose3Stage(
            final CubismModel model,
            final ModelIndex index,
            final NativeExpressionPoseService expressionPose,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includePose()) {
            return StageOutcome.skipped("Pose checks disabled by options.");
        }
        final List<List<RuntimeAnimationExportSettings.PosePart>> groupsToCheck = new ArrayList<>();
        groupsToCheck.addAll(animSettings.poseGroups());

        if (groupsToCheck.isEmpty() && expressionPose != null) {
            try {
                final NativeExpressionPoseService.ViewerWindowState ws = expressionPose.windowState();
                if (ws != null && ws.projectLoaded()) {
                    final NativeExpressionPoseService.PoseSnapshot pose = expressionPose.pose();
                    if (pose != null && pose.groups() != null) {
                        for (final NativeExpressionPoseService.PoseGroupSnapshot group : pose.groups()) {
                            final List<RuntimeAnimationExportSettings.PosePart> converted = new ArrayList<>();
                            for (final NativeExpressionPoseService.PosePartRowSnapshot row : group.parts()) {
                                final List<String> links = (row.linkPartId() == null
                                                || row.linkPartId().isBlank())
                                        ? List.of()
                                        : List.of(row.linkPartId());
                                converted.add(new RuntimeAnimationExportSettings.PosePart(row.partId(), links));
                            }
                            if (!converted.isEmpty()) {
                                groupsToCheck.add(converted);
                            }
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // OWViewer closed or unavailable.
            }
        }

        if (groupsToCheck.isEmpty()) {
            return StageOutcome.skipped("No explicit or Original Workflow pose groups configured.");
        }

        final Set<String> seenAcrossGroups = new HashSet<>();
        for (int g = 0; g < groupsToCheck.size(); g++) {
            throwIfCancelled(cancelled);
            final String groupLabel = "PoseGroup[" + g + "]";
            for (final RuntimeAnimationExportSettings.PosePart part : groupsToCheck.get(g)) {
                throwIfCancelled(cancelled);
                final String partId = part.id();
                if (!index.partIds.contains(partId)) {
                    collector.add(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_UNRESOLVED_PART_REF",
                            RuntimeExportPreflightSeverity.ERROR,
                            groupLabel + " references unknown part '" + partId + "'.",
                            "Replace or remove missing part '" + partId + "' in " + groupLabel + ".",
                            List.of(partId));
                }
                if (!seenAcrossGroups.add(partId)) {
                    collector.add(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_DUPLICATE_PART_IN_GROUPS",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Part '" + partId + "' appears in multiple pose groups.",
                            "Keep each mutually exclusive part in at most one pose group.",
                            List.of(partId));
                }
                for (final String linkId : part.link()) {
                    if (!index.partIds.contains(linkId)) {
                        collector.add(
                                RuntimeExportPreflightStage.POSE3,
                                linkId,
                                "part",
                                groupLabel,
                                "POSE3_UNRESOLVED_LINK_PART_REF",
                                RuntimeExportPreflightSeverity.ERROR,
                                "Pose part '" + partId + "' links unknown part '" + linkId + "'.",
                                "Update or remove missing linked part '" + linkId + "' on '" + partId + "'.",
                                List.of(partId, linkId));
                    }
                }
            }
        }

        try {
            final RuntimeAnimationExportSettings poseSettings = new RuntimeAnimationExportSettings(
                    animSettings.baseName(),
                    Set.of(RuntimeAnimationAssetKind.POSE3),
                    animSettings.fadeInTime(),
                    animSettings.fadeOutTime(),
                    List.of(),
                    groupsToCheck,
                    List.of());
            RuntimeAnimationExporter.validatePose3Preflight(index.parts, poseSettings);
        } catch (RuntimeException failure) {
            collector.add(
                    RuntimeExportPreflightStage.POSE3,
                    model.id().value(),
                    "pose_group",
                    animSettings.baseName(),
                    "POSE3_SCHEMA_VALIDATION_FAILED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Pose3 serialization/schema check failed: " + safeMessage(failure),
                    "Verify pose group part IDs and fade timings.",
                    List.of(model.id().value()));
        }

        return StageOutcome.ran("Checked " + groupsToCheck.size() + " pose group(s).");
    }

    // ---- Stage 6: userdata3 -------------------------------------------------

    private static StageOutcome runUserData3Stage(
            final CubismModel model,
            final ModelIndex index,
            final List<AnimationScene> scenes,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeUserData()) {
            return StageOutcome.skipped("UserData checks disabled by options.");
        }
        int checked = 0;

        for (final RuntimeAnimationExportSettings.UserDataEntry entry : animSettings.userData()) {
            throwIfCancelled(cancelled);
            checked++;
            if ("ArtMesh".equals(entry.target()) && !index.drawableIds.contains(entry.id())) {
                collector.add(
                        RuntimeExportPreflightStage.USERDATA3,
                        entry.id(),
                        "art_mesh",
                        entry.id(),
                        "USERDATA3_UNRESOLVED_TARGET_REF",
                        RuntimeExportPreflightSeverity.ERROR,
                        "UserData3 entry targets unknown ArtMesh '" + entry.id() + "'.",
                        "Remove the stale UserData3 entry or target an existing ArtMesh ID.",
                        List.of(entry.id()));
            }
        }

        for (final RuntimeAnimationExportSettings.MotionUserDataEvent event : animSettings.motionUserData()) {
            throwIfCancelled(cancelled);
            checked++;
            if (!Double.isFinite(event.time()) || event.time() < 0.0) {
                collector.add(
                        RuntimeExportPreflightStage.USERDATA3,
                        model.id().value(),
                        "userdata",
                        animSettings.baseName(),
                        "USERDATA3_INVALID_MOTION_EVENT",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Motion user-data event has invalid time (" + event.time() + ").",
                        "Use finite non-negative event timestamps.",
                        List.of(model.id().value()));
            }
        }

        final AnimationScene firstScene = scenes.isEmpty() ? null : scenes.get(0);
        if (checked > 0 || firstScene != null) {
            try {
                RuntimeAnimationExporter.validateUserData3Preflight(firstScene, index.drawables, animSettings);
            } catch (RuntimeException failure) {
                collector.add(
                        RuntimeExportPreflightStage.USERDATA3,
                        model.id().value(),
                        "userdata",
                        animSettings.baseName(),
                        "USERDATA3_SCHEMA_VALIDATION_FAILED",
                        RuntimeExportPreflightSeverity.ERROR,
                        "UserData3 serialization/schema check failed: " + safeMessage(failure),
                        "Verify ArtMesh user data entries and scene markers.",
                        List.of(model.id().value()));
            }
            return StageOutcome.ran("Checked " + checked + " explicit user-data entry/entries.");
        }
        return StageOutcome.skipped("No user-data entries or animation scenes configured.");
    }

    // ---- Stage 7: fade ------------------------------------------------------

    private static StageOutcome runFadeStage(
            final ModelIndex index,
            final List<SceneIndex> sceneIndices,
            final RuntimeAnimationExportSettings animSettings,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        int checked = 0;

        for (final Map.Entry<String, Double> entry :
                animSettings.parameterFadeInTimes().entrySet()) {
            throwIfCancelled(cancelled);
            checked++;
            validateFadeParam(entry.getKey(), entry.getValue(), "fadeInTime", index, collector);
        }
        for (final Map.Entry<String, Double> entry :
                animSettings.parameterFadeOutTimes().entrySet()) {
            throwIfCancelled(cancelled);
            checked++;
            validateFadeParam(entry.getKey(), entry.getValue(), "fadeOutTime", index, collector);
        }

        if (!sceneIndices.isEmpty()) {
            for (final SceneIndex sceneIndex : sceneIndices) {
                throwIfCancelled(cancelled);
                final AnimationScene scene = sceneIndex.scene;
                if (!Double.isFinite(scene.framesPerSecond()) || scene.framesPerSecond() <= 0.0) {
                    continue;
                }
                try {
                    RuntimeAnimationExporter.validateFadePreflight(sceneIndex.exportableAttributes, animSettings);
                } catch (RuntimeException failure) {
                    collector.add(
                            RuntimeExportPreflightStage.FADE,
                            scene.guid() == null ? "" : scene.guid(),
                            "animation_scene",
                            scene.name(),
                            "FADE_SCHEMA_VALIDATION_FAILED",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Fade serialization/schema check failed for scene '" + scene.name() + "': "
                                    + safeMessage(failure),
                            "Verify parameter fade times are finite and non-negative.",
                            List.of(scene.guid() == null ? "" : scene.guid()));
                }
            }
            return StageOutcome.ran("Checked fade settings across " + sceneIndices.size() + " scene(s).");
        }
        if (checked == 0) {
            return StageOutcome.skipped("No animation scenes or parameter fade overrides configured.");
        }
        return StageOutcome.ran("Checked " + checked + " parameter fade override(s).");
    }

    private static void validateFadeParam(
            final String paramId,
            final Double time,
            final String field,
            final ModelIndex index,
            final IssueCollector collector) {
        if (paramId == null || !index.parameterIds.contains(paramId)) {
            collector.add(
                    RuntimeExportPreflightStage.FADE,
                    paramId == null ? "" : paramId,
                    "parameter",
                    paramId == null ? "" : paramId,
                    "FADE_UNRESOLVED_PARAMETER_REF",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Fade override '" + field + "' references unknown parameter '" + paramId + "'.",
                    "Remove or update the fade override for missing parameter '" + paramId + "'.",
                    paramId == null ? List.of() : List.of(paramId));
        }
        if (time == null || !Double.isFinite(time) || time < 0.0) {
            collector.add(
                    RuntimeExportPreflightStage.FADE,
                    paramId == null ? "" : paramId,
                    "parameter",
                    paramId == null ? "" : paramId,
                    "FADE_INVALID_TIME",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Parameter '" + paramId + "' has invalid " + field + " (" + time + ").",
                    "Set a finite non-negative duration in seconds.",
                    paramId == null ? List.of() : List.of(paramId));
        }
    }

    // ---- Stage 8: cdi3 ------------------------------------------------------

    private static StageOutcome runCdi3Stage(
            final CubismModel model,
            final ModelIndex index,
            final String hostVersion,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includeDisplayInfo()) {
            return StageOutcome.skipped("Display info (cdi3) checks disabled by options.");
        }
        final List<ParameterGroup> groups =
                safeList(() -> model.parameterGroups().all());
        for (final ParameterGroup group : groups) {
            throwIfCancelled(cancelled);
            final String groupId = group.id().value();
            final String groupName = group.name().orElse(groupId);
            for (final ParameterId paramId : safeList(group::parameterIds)) {
                if (paramId == null || !index.parameterIds.contains(paramId.value())) {
                    final String missing = paramId == null ? "" : paramId.value();
                    collector.add(
                            RuntimeExportPreflightStage.CDI3,
                            groupId,
                            "parameter_group",
                            groupName,
                            "CDI3_UNRESOLVED_GROUP_PARAMETER",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Parameter group '" + groupName + "' references unknown parameter '" + missing + "'.",
                            "Remove stale parameter '" + missing + "' from parameter group '" + groupName + "'.",
                            missing.isEmpty() ? List.of(groupId) : List.of(groupId, missing));
                }
            }
        }

        final boolean requestsArtMeshDisplayInfo = opts.mocExportSettings()
                .map(CubismMocExportSettings::includeArtMeshDisplayInfo)
                .orElse(false);
        if (requestsArtMeshDisplayInfo
                && hostVersion != null
                && !hostVersion.isBlank()
                && !isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, MIN_CDI_ARTMESH_PATCH)) {
            collector.add(
                    RuntimeExportPreflightStage.CDI3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "CDI3_ARTMESH_DISPLAY_INFO_UNSUPPORTED",
                    RuntimeExportPreflightSeverity.ERROR,
                    "ArtMesh display info in .cdi3.json requires Cubism Editor 5.3.05+ (host is " + hostVersion + ").",
                    "Disable includeArtMeshDisplayInfo or upgrade Cubism Editor to 5.3.05+.",
                    List.of(model.id().value()));
        }

        return StageOutcome.ran("Checked " + groups.size() + " parameter group(s) and display info settings.");
    }

    // ---- Stage 9: model3 ----------------------------------------------------

    private static StageOutcome runModel3Stage(
            final CubismModel model,
            final ModelIndex index,
            final OwHitAreaService owHitAreas,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        int hitAreaCount = 0;
        if (opts.includeHitAreas() && owHitAreas != null) {
            try {
                final List<OwHitAreaService.HitAreaSnapshot> hitAreas = owHitAreas.listHitAreas();
                hitAreaCount = hitAreas.size();
                for (final OwHitAreaService.HitAreaSnapshot hitArea : hitAreas) {
                    throwIfCancelled(cancelled);
                    if (hitArea.name().isBlank()) {
                        collector.add(
                                RuntimeExportPreflightStage.MODEL3,
                                hitArea.id(),
                                "hit_area",
                                hitArea.id(),
                                "MODEL3_INVALID_HIT_AREA_NAME",
                                RuntimeExportPreflightSeverity.ERROR,
                                "HitArea '" + hitArea.id() + "' has a blank display name.",
                                "Assign a non-blank name (e.g. 'Head' or 'Body') to the HitArea.",
                                List.of(hitArea.id()));
                    }
                    if (!index.drawableIds.contains(hitArea.drawableId())) {
                        collector.add(
                                RuntimeExportPreflightStage.MODEL3,
                                hitArea.drawableId(),
                                "hit_area",
                                hitArea.name(),
                                "MODEL3_UNRESOLVED_HIT_AREA_DRAWABLE",
                                RuntimeExportPreflightSeverity.ERROR,
                                "HitArea '" + hitArea.name() + "' references unknown ArtMesh '" + hitArea.drawableId()
                                        + "'.",
                                "Rebind HitArea '" + hitArea.name() + "' to an existing ArtMesh or delete it.",
                                List.of(hitArea.id(), hitArea.drawableId()));
                    }
                }
            } catch (RuntimeException ignored) {
                // OWViewer closed or unavailable.
            }
        }

        // EffectParameterGroups (EyeBlink / LipSync)
        try {
            final EffectParameterGroups effectGroups = model.effectParameterGroups();
            if (effectGroups != null) {
                checkEffectGroup(effectGroups.eyeBlinkParameterIds(), "EyeBlink", index, collector, cancelled);
                checkEffectGroup(effectGroups.lipSyncParameterIds(), "LipSync", index, collector, cancelled);
            }
        } catch (UnsupportedOperationException ignored) {
            // Backend does not expose effect parameter groups.
        }

        // Clipping mask attachment references on drawables
        for (final Drawable drawable : index.drawables) {
            throwIfCancelled(cancelled);
            final String drawableId = drawable.id().value();
            final String drawableName = safeName(drawable);
            for (final ArtMeshId maskId : safeList(drawable::maskIds)) {
                if (maskId == null || !index.drawableIds.contains(maskId.value())) {
                    final String missing = maskId == null ? "" : maskId.value();
                    collector.add(
                            RuntimeExportPreflightStage.MODEL3,
                            drawableId,
                            "art_mesh",
                            drawableName,
                            "MODEL3_UNRESOLVED_CLIP_MASK_REF",
                            RuntimeExportPreflightSeverity.ERROR,
                            "ArtMesh '" + drawableId + "' references unknown clipping mask ArtMesh '" + missing + "'.",
                            "Remove missing clipping mask '" + missing + "' from ArtMesh '" + drawableId + "'.",
                            missing.isEmpty() ? List.of(drawableId) : List.of(drawableId, missing));
                }
            }
        }

        return StageOutcome.ran("Checked " + hitAreaCount + " HitArea(s), effect groups, and " + index.drawables.size()
                + " drawable attachment(s).");
    }

    private static void checkEffectGroup(
            final List<ParameterId> ids,
            final String groupName,
            final ModelIndex index,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (ids == null) {
            return;
        }
        for (final ParameterId paramId : ids) {
            throwIfCancelled(cancelled);
            if (paramId == null || !index.parameterIds.contains(paramId.value())) {
                final String missing = paramId == null ? "" : paramId.value();
                collector.add(
                        RuntimeExportPreflightStage.MODEL3,
                        missing,
                        "parameter",
                        groupName,
                        "MODEL3_UNRESOLVED_EFFECT_GROUP_PARAMETER",
                        RuntimeExportPreflightSeverity.ERROR,
                        groupName + " group references unknown parameter '" + missing + "'.",
                        "Remove missing parameter '" + missing + "' from the " + groupName + " group.",
                        missing.isEmpty() ? List.of(groupName) : List.of(groupName, missing));
            }
        }
    }

    // ---- Stage 10: physics3 -------------------------------------------------

    private static StageOutcome runPhysics3Stage(
            final CubismModel model,
            final ModelIndex index,
            final PhysicsSimulatorService physicsSimulator,
            final RuntimeExportPreflightOptions opts,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        if (!opts.includePhysics()) {
            return StageOutcome.skipped("Physics checks disabled by options.");
        }
        final PhysicsSettings physics;
        try {
            physics = model.physicsSettings();
        } catch (UnsupportedOperationException unavailable) {
            return StageOutcome.skipped("Physics settings access is unavailable on this backend.");
        }
        if (physics == null) {
            return StageOutcome.skipped("No physics settings configured.");
        }

        final Integer fps = physics.settingFps();
        if (fps != null && fps <= 0) {
            collector.add(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "PHYSICS3_INVALID_FPS",
                    RuntimeExportPreflightSeverity.ERROR,
                    "Physics settings FPS (" + fps + ") must be positive.",
                    "Set a positive physics FPS (e.g. 30 or 60) in Physics Settings.",
                    List.of(model.id().value()));
        }

        final List<PhysicsSettingsSource> sources = safeList(physics::sources);
        for (final PhysicsSettingsSource source : sources) {
            throwIfCancelled(cancelled);
            final String groupId = source.id() == null ? "" : source.id();
            final String groupName = source.name() == null ? groupId : source.name();
            for (final PhysicsSettings.InputBinding input : safeList(source::inputs)) {
                throwIfCancelled(cancelled);
                final String paramId = input.parameterId().value();
                if (!index.parameterIds.contains(paramId)) {
                    collector.add(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_INPUT_PARAMETER",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Physics group '" + groupName + "' reads unknown input parameter '" + paramId + "'.",
                            "Rebind or remove input parameter '" + paramId + "' in physics group '" + groupName + "'.",
                            List.of(groupId, paramId));
                }
            }
            final int vertexCount = source.vertexCount();
            final List<PhysicsSettings.OutputBinding> outputs = safeList(source::outputs);
            for (final PhysicsSettings.OutputBinding output : outputs) {
                throwIfCancelled(cancelled);
                final String paramId = output.parameterId().value();
                if (!index.parameterIds.contains(paramId)) {
                    collector.add(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_OUTPUT_PARAMETER",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Physics group '" + groupName + "' drives unknown output parameter '" + paramId + "'.",
                            "Rebind or remove output parameter '" + paramId + "' in physics group '" + groupName + "'.",
                            List.of(groupId, paramId));
                }
                if (vertexCount > 0 && output.vertexIndex() >= vertexCount) {
                    collector.add(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_OUTPUT_VERTEX_OUT_OF_RANGE",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Physics group '" + groupName + "' output '" + paramId + "' references vertex index "
                                    + output.vertexIndex() + " (vertex count is " + vertexCount + ").",
                            "Set output vertex index within [0, " + (vertexCount - 1) + "] or add pendulum vertices.",
                            List.of(groupId, paramId));
                }
            }
            if (source.enabled() && !outputs.isEmpty() && vertexCount < 2) {
                collector.add(
                        RuntimeExportPreflightStage.PHYSICS3,
                        groupId,
                        "physics_group",
                        groupName,
                        "PHYSICS3_INSUFFICIENT_VERTICES",
                        RuntimeExportPreflightSeverity.WARNING,
                        "Enabled physics group '" + groupName + "' has outputs but fewer than 2 pendulum vertices.",
                        "Add at least 2 pendulum vertices to physics group '" + groupName + "'.",
                        List.of(groupId));
            }
        }

        if (!sources.isEmpty()
                && (physicsSimulator == null || physicsSimulator == PhysicsSimulatorService.unavailable())) {
            collector.add(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "PHYSICS3_SIMULATOR_UNAVAILABLE",
                    RuntimeExportPreflightSeverity.WARNING,
                    "Native physics simulator service is unavailable; runtime physics3 export will rely on static settings.",
                    "Open Physics Settings in Cubism Editor if FPS-baked physics export is required.",
                    List.of(model.id().value()));
        }

        return StageOutcome.ran("Checked " + sources.size() + " physics group(s).");
    }

    // ---- Shared helpers -----------------------------------------------------

    private static void validateRuntimeIds(
            final RuntimeExportPreflightStage stage,
            final String objectKind,
            final List<IdName> entries,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        final Set<String> seen = new HashSet<>();
        for (final IdName entry : entries) {
            throwIfCancelled(cancelled);
            final String id = entry.id();
            final String name = entry.name();
            if (id == null
                    || id.isBlank()
                    || id.length() > MAX_RUNTIME_ID_LENGTH
                    || !RUNTIME_ID_PATTERN.matcher(id).matches()) {
                collector.add(
                        stage,
                        id == null ? "" : id,
                        objectKind,
                        name,
                        "MOC3_INVALID_RUNTIME_ID",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Invalid Cubism runtime ID '" + id + "' on " + objectKind + " '" + name + "'.",
                        "Use 1-" + MAX_RUNTIME_ID_LENGTH + " ASCII letters, digits, or underscores ([A-Za-z0-9_]+).",
                        id == null || id.isBlank() ? List.of() : List.of(id));
            } else if (!seen.add(id)) {
                collector.add(
                        stage,
                        id,
                        objectKind,
                        name,
                        "MOC3_DUPLICATE_RUNTIME_ID",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Duplicate " + objectKind + " runtime ID '" + id + "'.",
                        "Rename duplicate " + objectKind + " IDs so every runtime ID is unique.",
                        List.of(id));
            }
        }
    }

    private static CubismMocFormat resolveTargetFormat(
            final CubismModel model, final String hostVersion, final RuntimeExportPreflightOptions opts) {
        if (opts.targetFormat().isPresent()) {
            return opts.targetFormat().orElseThrow();
        }
        try {
            final Optional<ModelTargetVersion> configured = model.targetVersion();
            if (configured != null && configured.isPresent()) {
                return mapTargetVersion(configured.orElseThrow(), hostVersion);
            }
        } catch (UnsupportedOperationException ignored) {
            // Fall through to host version default.
        }
        if (hostVersion != null && isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, 0)) {
            return CubismMocFormat.V5_03_00;
        }
        return CubismMocFormat.V5_00_00;
    }

    private static CubismMocFormat mapTargetVersion(final ModelTargetVersion version, final String hostVersion) {
        return switch (version) {
            case CUBISM_3_0 -> CubismMocFormat.V3_00_00;
            case CUBISM_3_3 -> CubismMocFormat.V3_03_00;
            case CUBISM_4_0 -> CubismMocFormat.V4_00_00;
            case CUBISM_4_2 -> CubismMocFormat.V4_02_00;
            case CUBISM_5_0 -> CubismMocFormat.V5_00_00;
            case CUBISM_5_3 -> CubismMocFormat.V5_03_00;
            case LATEST_NO_SDK ->
                (hostVersion != null && isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, 0))
                        ? CubismMocFormat.V5_03_00
                        : CubismMocFormat.V5_00_00;
        };
    }

    private static String resolveHostVersion(final CubismFacade cubism) {
        try {
            final CoreRuntimeInfo core = cubism.coreRuntime();
            if (core != null && core.isAvailable()) {
                final CoreVersion version = core.version();
                if (version != null) {
                    return version.toString();
                }
            }
            return "";
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static List<AnimationScene> collectModelScenes(final CubismModel model, final Optional<String> sceneGuid) {
        final List<AnimationScene> all = new ArrayList<>();
        try {
            for (final AnimationDocument doc : safeList(model::animationDocuments)) {
                if (doc != null) {
                    all.addAll(safeList(doc::scenes));
                }
            }
        } catch (UnsupportedOperationException ignored) {
            // Animation documents not exposed on this backend.
        }
        return selectScenes(all, sceneGuid);
    }

    private static List<AnimationScene> selectScenes(
            final List<AnimationScene> scenes, final Optional<String> sceneGuid) {
        if (scenes == null || scenes.isEmpty()) {
            return List.of();
        }
        final List<AnimationScene> filtered = new ArrayList<>();
        for (final AnimationScene scene : scenes) {
            if (scene == null) {
                continue;
            }
            if (sceneGuid.isPresent() && !sceneGuid.orElseThrow().equals(scene.guid())) {
                continue;
            }
            filtered.add(scene);
            if (filtered.size() >= MAX_SCENES_PER_RUN) {
                break;
            }
        }
        return List.copyOf(filtered);
    }

    private static RuntimeAnimationExportSettings effectiveAnimationSettings(final RuntimeExportPreflightOptions opts) {
        return opts.animationSettings()
                .orElseGet(() -> new RuntimeAnimationExportSettings(
                        "preflight",
                        Set.of(RuntimeAnimationAssetKind.values()),
                        0.0,
                        0.0,
                        List.of(),
                        List.of(),
                        List.of()));
    }

    private static boolean isVersionAtLeast(
            final String version, final int reqMajor, final int reqMinor, final int reqPatch) {
        if (version == null || version.isBlank()) {
            return false;
        }
        final String[] parts = version.trim().split("[^0-9]+");
        if (parts.length < 2) {
            return false;
        }
        try {
            final int major = Integer.parseInt(parts[0]);
            final int minor = Integer.parseInt(parts[1]);
            final int patch = parts.length >= 3 && !parts[2].isEmpty() ? Integer.parseInt(parts[2]) : 0;
            if (major != reqMajor) {
                return major > reqMajor;
            }
            if (minor != reqMinor) {
                return minor > reqMinor;
            }
            return patch >= reqPatch;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static String computeSnapshotId(
            final String documentId, final CubismModel model, final List<AnimationScene> scenes) {
        final StringBuilder payload = new StringBuilder();
        payload.append("doc=").append(documentId == null ? "" : documentId);
        payload.append("|model=").append(model.id().value());
        payload.append("|scenes=");
        for (final AnimationScene scene : scenes) {
            payload.append(scene.guid() == null ? scene.name() : scene.guid()).append(',');
        }
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] hash = digest.digest(payload.toString().getBytes(StandardCharsets.UTF_8));
            return "preflight-" + HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException never) {
            return "preflight-" + Integer.toHexString(payload.toString().hashCode());
        }
    }

    private static void throwIfCancelled(final BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("Runtime export preflight cancelled.");
        }
    }

    private static <T> List<T> safeList(final java.util.function.Supplier<List<T>> supplier) {
        try {
            final List<T> result = supplier.get();
            return result == null ? List.of() : result;
        } catch (UnsupportedOperationException ignored) {
            return List.of();
        }
    }

    private static <K, V> Map<K, V> safeMap(final java.util.function.Supplier<Map<K, V>> supplier) {
        try {
            final Map<K, V> result = supplier.get();
            return result == null ? Map.of() : result;
        } catch (UnsupportedOperationException ignored) {
            return Map.of();
        }
    }

    private static List<SceneIndex> captureSceneIndices(
            final List<AnimationScene> boundedScenes,
            final ModelIndex modelIndex,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final BooleanSupplier cancelled) {
        if (boundedScenes.isEmpty()) {
            return List.of();
        }
        final boolean needMotion3 = opts.includesStage(RuntimeExportPreflightStage.MOTION3);
        final boolean needFade = opts.includesStage(RuntimeExportPreflightStage.FADE);
        final boolean needExp3Scene = opts.includesStage(RuntimeExportPreflightStage.EXP3)
                && opts.includeExpressions()
                && animSettings.expressionParameters().isEmpty();
        if (!needMotion3 && !needFade && !needExp3Scene) {
            return List.of();
        }
        final List<AnimationScene> scenesToIndex =
                (needMotion3 || needFade) ? boundedScenes : List.of(boundedScenes.get(0));
        final boolean collectTrackUserData =
                needMotion3 && animSettings.motionUserData().isEmpty();
        final List<SceneIndex> result = new ArrayList<>(scenesToIndex.size());
        for (final AnimationScene scene : scenesToIndex) {
            throwIfCancelled(cancelled);
            result.add(SceneIndex.capture(scene, modelIndex, collectTrackUserData, needMotion3, cancelled));
        }
        return List.copyOf(result);
    }

    private static String safeModelName(final CubismModel model) {
        try {
            final String name = model.name();
            return name == null || name.isBlank() ? model.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return model.id().value();
        }
    }

    private static String safeName(final Drawable drawable) {
        try {
            final String name = drawable.name();
            return name == null || name.isBlank() ? drawable.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return drawable.id().value();
        }
    }

    private static String safeName(final Deformer deformer) {
        try {
            final String name = deformer.name();
            return name == null || name.isBlank() ? deformer.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return deformer.id().value();
        }
    }

    private static String safeMessage(final RuntimeException failure) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? failure.getClass().getSimpleName() : msg;
    }

    private record IdName(String id, String name) {}

    private record StageOutcome(boolean skipped, String summary) {
        static StageOutcome ran(final String summary) {
            return new StageOutcome(false, summary);
        }

        static StageOutcome skipped(final String summary) {
            return new StageOutcome(true, summary);
        }
    }

    private static final class ModelIndex {
        final List<Parameter> parameters;
        final List<Part> parts;
        final List<Drawable> drawables;
        final List<Deformer> deformers;
        final List<Glue> glues;
        final Set<String> parameterIds;
        final Set<String> partIds;
        final Set<String> drawableIds;
        final List<IdName> parameterEntries;
        final List<IdName> partEntries;
        final List<IdName> drawableEntries;
        final List<IdName> deformerEntries;
        final List<IdName> glueEntries;

        private ModelIndex(
                final List<Parameter> parameters,
                final List<Part> parts,
                final List<Drawable> drawables,
                final List<Deformer> deformers,
                final List<Glue> glues) {
            this.parameters = parameters;
            this.parts = parts;
            this.drawables = drawables;
            this.deformers = deformers;
            this.glues = glues;
            this.parameterIds = new LinkedHashSet<>();
            this.partIds = new LinkedHashSet<>();
            this.drawableIds = new LinkedHashSet<>();
            this.parameterEntries = new ArrayList<>(parameters.size());
            this.partEntries = new ArrayList<>(parts.size());
            this.drawableEntries = new ArrayList<>(drawables.size());
            this.deformerEntries = new ArrayList<>(deformers.size());
            this.glueEntries = new ArrayList<>(glues.size());

            for (final Parameter p : parameters) {
                final String id = p.id().value();
                parameterIds.add(id);
                parameterEntries.add(new IdName(id, p.name().orElse(id)));
            }
            for (final Part p : parts) {
                final String id = p.id().value();
                partIds.add(id);
                partEntries.add(new IdName(id, p.name()));
            }
            for (final Drawable d : drawables) {
                final String id = d.id().value();
                drawableIds.add(id);
                drawableEntries.add(new IdName(id, safeName(d)));
            }
            for (final Deformer d : deformers) {
                final String id = d.id().value();
                deformerEntries.add(new IdName(id, safeName(d)));
            }
            for (final Glue g : glues) {
                final String id = g.id().value();
                String gName = id;
                try {
                    if (g.name() != null && !g.name().isBlank()) {
                        gName = g.name();
                    }
                } catch (UnsupportedOperationException ignored) {
                    // Use ID fallback.
                }
                glueEntries.add(new IdName(id, gName));
            }
        }

        static ModelIndex capture(final CubismModel model, final BooleanSupplier cancelled) {
            throwIfCancelled(cancelled);
            final List<Parameter> params = safeList(() -> model.parameters().all());
            throwIfCancelled(cancelled);
            final List<Part> parts = safeList(() -> model.parts().all());
            throwIfCancelled(cancelled);
            final List<Drawable> drawables = safeList(() -> model.drawables().all());
            throwIfCancelled(cancelled);
            final List<Deformer> deformers = safeList(() -> model.deformers().all());
            throwIfCancelled(cancelled);
            final List<Glue> glues = safeList(() -> model.glues().all());
            return new ModelIndex(params, parts, drawables, deformers, glues);
        }
    }

    private static final class SceneIndex {
        final AnimationScene scene;
        final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes;
        final List<Map.Entry<Integer, String>> trackUserDataEvents;
        final List<RuntimeExportPreflightIssue> motion3Findings;

        private SceneIndex(
                final AnimationScene scene,
                final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes,
                final List<Map.Entry<Integer, String>> trackUserDataEvents,
                final List<RuntimeExportPreflightIssue> motion3Findings) {
            this.scene = scene;
            this.exportableAttributes = exportableAttributes;
            this.trackUserDataEvents = trackUserDataEvents;
            this.motion3Findings = motion3Findings;
        }

        static SceneIndex capture(
                final AnimationScene scene,
                final ModelIndex modelIndex,
                final boolean collectTrackUserData,
                final boolean collectMotion3Findings,
                final BooleanSupplier cancelled) {
            final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes = new ArrayList<>();
            final List<Map.Entry<Integer, String>> trackUserDataEvents =
                    collectTrackUserData ? new ArrayList<>() : List.of();
            final List<RuntimeExportPreflightIssue> motion3Findings =
                    collectMotion3Findings ? new ArrayList<>() : List.of();
            final String sceneId = scene.guid() == null ? "" : scene.guid();
            visitTracks(
                    scene,
                    sceneId,
                    safeList(scene::tracks),
                    true,
                    modelIndex,
                    collectTrackUserData ? trackUserDataEvents : null,
                    collectMotion3Findings ? motion3Findings : null,
                    exportableAttributes,
                    cancelled);
            if (collectTrackUserData && trackUserDataEvents.size() > 1) {
                trackUserDataEvents.sort(Map.Entry.comparingByKey());
            }
            return new SceneIndex(
                    scene,
                    List.copyOf(exportableAttributes),
                    collectTrackUserData ? List.copyOf(trackUserDataEvents) : List.of(),
                    collectMotion3Findings ? List.copyOf(motion3Findings) : List.of());
        }

        private static void visitTracks(
                final AnimationScene scene,
                final String sceneId,
                final List<AnimationTrack> tracks,
                final boolean ancestorExportable,
                final ModelIndex modelIndex,
                final List<Map.Entry<Integer, String>> trackUserDataEvents,
                final List<RuntimeExportPreflightIssue> motion3Findings,
                final List<RuntimeAnimationExporter.ExportableAttribute> exportableAttributes,
                final BooleanSupplier cancelled) {
            if (tracks == null) {
                return;
            }
            for (final AnimationTrack track : tracks) {
                throwIfCancelled(cancelled);
                if (track == null) {
                    continue;
                }
                final boolean trackExportable = ancestorExportable && track.visible() && !track.muted();
                final int trackStartFrame = trackExportable ? track.startFrame() : 0;
                if (trackExportable && trackUserDataEvents != null) {
                    for (final Map.Entry<Integer, String> entry :
                            safeMap(track::userDataEvents).entrySet()) {
                        trackUserDataEvents.add(Map.entry(entry.getKey() + trackStartFrame, entry.getValue()));
                    }
                }
                final List<AnimationAttribute> attributes = safeList(track::attributes);
                for (final AnimationAttribute attr : attributes) {
                    throwIfCancelled(cancelled);
                    if (attr == null) {
                        continue;
                    }
                    final boolean scalarKind = attr.kind() == AnimationAttributeKind.FLOAT
                            || attr.kind() == AnimationAttributeKind.INTEGER;
                    List<AnimationKeyframe> capturedKeyframes = null;
                    if (motion3Findings != null) {
                        if (attr.parameterId().isPresent()) {
                            final String paramId =
                                    attr.parameterId().orElseThrow().value();
                            if (!modelIndex.parameterIds.contains(paramId)) {
                                motion3Findings.add(new RuntimeExportPreflightIssue(
                                        RuntimeExportPreflightStage.MOTION3,
                                        paramId,
                                        "parameter",
                                        attr.name(),
                                        "MOTION3_UNRESOLVED_PARAMETER_REF",
                                        RuntimeExportPreflightSeverity.ERROR,
                                        "Animation scene '" + scene.name() + "' references unknown parameter '"
                                                + paramId + "'.",
                                        "Create parameter '" + paramId
                                                + "' on the model or remove its animation curve.",
                                        List.of(sceneId, paramId)));
                            }
                        }
                        if (attr.partId().isPresent()) {
                            final String partId = attr.partId().orElseThrow().value();
                            if (!modelIndex.partIds.contains(partId)) {
                                motion3Findings.add(new RuntimeExportPreflightIssue(
                                        RuntimeExportPreflightStage.MOTION3,
                                        partId,
                                        "part",
                                        attr.name(),
                                        "MOTION3_UNRESOLVED_PART_REF",
                                        RuntimeExportPreflightSeverity.ERROR,
                                        "Animation scene '" + scene.name() + "' references unknown part '" + partId
                                                + "'.",
                                        "Create part '" + partId + "' on the model or remove its PartOpacity curve.",
                                        List.of(sceneId, partId)));
                            }
                        }
                        if (scalarKind) {
                            capturedKeyframes = safeList(attr::keyframes);
                            validateAttributeCurve(scene, sceneId, attr, capturedKeyframes, motion3Findings, cancelled);
                        }
                    }
                    if (trackExportable && attr.active()) {
                        exportableAttributes.add(new RuntimeAnimationExporter.ExportableAttribute(
                                attr, trackStartFrame, capturedKeyframes));
                    }
                }
                visitTracks(
                        scene,
                        sceneId,
                        safeList(track::children),
                        trackExportable,
                        modelIndex,
                        trackUserDataEvents,
                        motion3Findings,
                        exportableAttributes,
                        cancelled);
            }
        }

        private static void validateAttributeCurve(
                final AnimationScene scene,
                final String sceneId,
                final AnimationAttribute attr,
                final List<AnimationKeyframe> keys,
                final List<RuntimeExportPreflightIssue> findings,
                final BooleanSupplier cancelled) {
            if (keys.isEmpty()) {
                return;
            }
            final String targetId = attr.parameterId()
                    .map(ParameterId::value)
                    .orElseGet(() -> attr.partId().map(p -> p.value()).orElse(attr.id()));
            final String objectKind = attr.parameterId().isPresent() ? "parameter" : "animation_attribute";
            Set<Integer> seenFrames = null;
            int prevFrame = Integer.MIN_VALUE;
            boolean hasPrev = false;
            for (int i = 0; i < keys.size(); i++) {
                throwIfCancelled(cancelled);
                final AnimationKeyframe key = keys.get(i);
                final int frame = key.frame();
                final boolean duplicate;
                if (seenFrames != null) {
                    duplicate = !seenFrames.add(frame);
                } else if (!hasPrev || frame > prevFrame) {
                    prevFrame = frame;
                    hasPrev = true;
                    duplicate = false;
                } else if (frame == prevFrame) {
                    duplicate = true;
                } else {
                    seenFrames = new HashSet<>(keys.size());
                    for (int j = 0; j < i; j++) {
                        seenFrames.add(keys.get(j).frame());
                    }
                    duplicate = !seenFrames.add(frame);
                }
                if (duplicate) {
                    findings.add(new RuntimeExportPreflightIssue(
                            RuntimeExportPreflightStage.MOTION3,
                            targetId,
                            objectKind,
                            attr.name(),
                            "MOTION3_CURVE_DUPLICATE_FRAME",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Curve '" + targetId + "' in scene '" + scene.name() + "' has duplicate keyframe at frame "
                                    + frame + ".",
                            "Deduplicate keyframes at frame " + frame + " on curve '" + targetId + "'.",
                            List.of(sceneId, targetId)));
                }
                if (key.value().isPresent() && !Double.isFinite(key.value().getAsDouble())) {
                    findings.add(new RuntimeExportPreflightIssue(
                            RuntimeExportPreflightStage.MOTION3,
                            targetId,
                            objectKind,
                            attr.name(),
                            "MOTION3_CURVE_UNEXPRESSIBLE",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Curve '" + targetId + "' in scene '" + scene.name()
                                    + "' has non-finite keyframe value at frame " + frame + ".",
                            "Replace the non-finite keyframe value on curve '" + targetId + "'.",
                            List.of(targetId)));
                }
                validateBezierHandle(scene, attr, targetId, objectKind, key.inHandle(), "in", findings);
                validateBezierHandle(scene, attr, targetId, objectKind, key.outHandle(), "out", findings);
            }
        }

        private static void validateBezierHandle(
                final AnimationScene scene,
                final AnimationAttribute attr,
                final String targetId,
                final String objectKind,
                final Optional<AnimationBezierHandle> handleOpt,
                final String side,
                final List<RuntimeExportPreflightIssue> findings) {
            if (handleOpt.isEmpty()) {
                return;
            }
            final AnimationBezierHandle handle = handleOpt.orElseThrow();
            if (!Double.isFinite(handle.frame()) || !Double.isFinite(handle.value())) {
                findings.add(new RuntimeExportPreflightIssue(
                        RuntimeExportPreflightStage.MOTION3,
                        targetId,
                        objectKind,
                        attr.name(),
                        "MOTION3_CURVE_UNEXPRESSIBLE",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Curve '" + targetId + "' in scene '" + scene.name() + "' has non-finite " + side
                                + " bezier handle.",
                        "Reset or adjust the bezier handle on curve '" + targetId + "'.",
                        List.of(targetId)));
            }
        }
    }

    private static final class IssueCollector {
        private final int maxFindings;
        private final List<RuntimeExportPreflightIssue> retained = new ArrayList<>();
        private final Map<RuntimeExportPreflightStage, int[]> stageCounts =
                new EnumMap<>(RuntimeExportPreflightStage.class);
        private int totalIssues;
        private int totalErrors;
        private int totalWarnings;
        private boolean truncated;

        IssueCollector(final int maxFindings) {
            this.maxFindings = maxFindings;
            for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
                stageCounts.put(stage, new int[3]);
            }
        }

        void add(final RuntimeExportPreflightIssue issue) {
            totalIssues++;
            final int[] counts = stageCounts.get(issue.stage());
            switch (issue.severity()) {
                case ERROR -> {
                    totalErrors++;
                    counts[0]++;
                }
                case WARNING -> {
                    totalWarnings++;
                    counts[1]++;
                }
                case INFO -> counts[2]++;
            }
            if (retained.size() < maxFindings) {
                retained.add(issue);
            } else {
                truncated = true;
            }
        }

        void add(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final RuntimeExportPreflightSeverity severity,
                final String message,
                final String suggestion,
                final List<String> relatedIds) {
            totalIssues++;
            final int[] counts = stageCounts.get(stage);
            switch (severity) {
                case ERROR -> {
                    totalErrors++;
                    counts[0]++;
                }
                case WARNING -> {
                    totalWarnings++;
                    counts[1]++;
                }
                case INFO -> counts[2]++;
            }
            if (retained.size() < maxFindings) {
                retained.add(new RuntimeExportPreflightIssue(
                        stage, objectId, objectKind, objectName, code, severity, message, suggestion, relatedIds));
            } else {
                truncated = true;
            }
        }

        RuntimeExportPreflightStageSummary summarizeStage(
                final RuntimeExportPreflightStage stage, final boolean skipped, final String summary) {
            final int[] counts = stageCounts.get(stage);
            final RuntimeExportPreflightStageStatus status = skipped
                    ? RuntimeExportPreflightStageStatus.SKIPPED
                    : counts[0] > 0
                            ? RuntimeExportPreflightStageStatus.BLOCKED
                            : RuntimeExportPreflightStageStatus.PASSED;
            return new RuntimeExportPreflightStageSummary(stage, status, counts[0], counts[1], counts[2], summary);
        }

        List<RuntimeExportPreflightIssue> issues() {
            return List.copyOf(retained);
        }

        int totalIssues() {
            return totalIssues;
        }

        int totalErrors() {
            return totalErrors;
        }

        int totalWarnings() {
            return totalWarnings;
        }

        boolean truncated() {
            return truncated;
        }
    }

    private static final class FidelityCollector {
        private final int maxFindings;
        private final List<RuntimeExportFidelityLoss> all = new ArrayList<>();
        private int bakedCount;
        private int approximatedCount;
        private int droppedCount;

        FidelityCollector(final int maxFindings) {
            this.maxFindings = maxFindings;
        }

        void add(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final MocTargetCapabilityMatrix.FeatureRule rule,
                final CubismMocFormat targetFormat,
                final String note) {
            final RuntimeExportFidelityLoss loss = new RuntimeExportFidelityLoss(
                    stage,
                    objectId,
                    objectKind,
                    objectName,
                    rule.id(),
                    rule.requiredFormat(),
                    targetFormat,
                    rule.handling(),
                    note,
                    rule.suggestion());
            all.add(loss);
            switch (rule.handling()) {
                case BAKED -> bakedCount++;
                case APPROXIMATED -> approximatedCount++;
                case DROPPED -> droppedCount++;
            }
        }

        List<RuntimeExportFidelityLoss> losses() {
            if (all.isEmpty()) {
                return List.of();
            }
            final List<RuntimeExportFidelityLoss> sorted = new ArrayList<>(all);
            sorted.sort(RuntimeExportFidelityLoss.CANONICAL_ORDER);
            if (sorted.size() <= maxFindings) {
                return List.copyOf(sorted);
            }
            return List.copyOf(sorted.subList(0, maxFindings));
        }

        RuntimeExportFidelitySummary summary() {
            return RuntimeExportFidelitySummary.fromCounts(
                    bakedCount, approximatedCount, droppedCount, all.size() > maxFindings);
        }
    }
}

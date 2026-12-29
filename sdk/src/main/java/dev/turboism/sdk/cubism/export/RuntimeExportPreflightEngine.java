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
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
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
    private static final int MAX_SCENES_PER_RUN = 64;
    private static final int MIN_V5_3_MAJOR = 5;
    private static final int MIN_V5_3_MINOR = 3;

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
        return RuntimeExportFidelityScanner.scanFidelity(model, targetFormat, cancelled);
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

            final PreflightModelIndex index = PreflightModelIndex.capture(model, checkCancelled);
            final RuntimeAnimationExportSettings animSettings = effectiveAnimationSettings(opts);
            final List<PreflightSceneIndex> sceneIndices =
                    captureSceneIndices(boundedScenes, index, opts, animSettings, checkCancelled);
            final PreflightIssueCollector collector = new PreflightIssueCollector(opts.maxFindings());
            final RuntimeExportFidelityScanner.FidelityCollector fidelityCollector =
                    new RuntimeExportFidelityScanner.FidelityCollector(opts.maxFindings());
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
                final PreflightIssueCollector.StageOutcome outcome =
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
                                RuntimeExportPreflightMetadataStages.runExp3Stage(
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
                                RuntimeExportPreflightMetadataStages.runPose3Stage(
                                        model, index, expressionPose, opts, animSettings, collector, checkCancelled);
                            case USERDATA3 ->
                                RuntimeExportPreflightMetadataStages.runUserData3Stage(
                                        model, index, boundedScenes, opts, animSettings, collector, checkCancelled);
                            case FADE ->
                                RuntimeExportPreflightMetadataStages.runFadeStage(
                                        index, sceneIndices, animSettings, collector, checkCancelled);
                            case CDI3 ->
                                RuntimeExportPreflightMetadataStages.runCdi3Stage(
                                        model, index, hostVersion, opts, collector, checkCancelled);
                            case MODEL3 ->
                                RuntimeExportPreflightMetadataStages.runModel3Stage(
                                        model, index, owHitAreas, opts, collector, checkCancelled);
                            case PHYSICS3 ->
                                RuntimeExportPreflightMetadataStages.runPhysics3Stage(
                                        model, index, physicsSimulator, opts, collector, checkCancelled);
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

    private static PreflightIssueCollector.StageOutcome runMoc3Stage(
            final CubismModel model,
            final PreflightModelIndex index,
            final CubismMocFormat targetFormat,
            final String hostVersion,
            final CoreRuntimeInfo coreRuntime,
            final RuntimeExportPreflightOptions opts,
            final PreflightIssueCollector collector,
            final RuntimeExportFidelityScanner.FidelityCollector fidelityCollector,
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

        RuntimeExportFidelityScanner.scanMoc3Capabilities(
                model,
                index.parts,
                index.parameters,
                index.drawables,
                index.deformers,
                targetFormat,
                collector::add,
                fidelityCollector,
                cancelled);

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

        return PreflightIssueCollector.StageOutcome.ran("Checked "
                + index.parameters.size() + " parameters, "
                + index.parts.size() + " parts, "
                + index.drawables.size() + " ArtMeshes, "
                + index.deformers.size() + " deformers for " + targetFormat.name() + ".");
    }

    private static void runInMemoryMocTrial(
            final CubismModel model,
            final CubismMocFormat targetFormat,
            final CoreRuntimeInfo coreRuntime,
            final RuntimeExportPreflightOptions opts,
            final PreflightIssueCollector collector) {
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

    private static PreflightIssueCollector.StageOutcome runTexturesStage(
            final CubismModel model,
            final RuntimeExportPreflightOptions opts,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        final ModelTextures textures;
        try {
            textures = model.textures();
        } catch (UnsupportedOperationException unavailable) {
            return PreflightIssueCollector.StageOutcome.skipped(
                    "Texture library access is unavailable on this backend.");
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
            return PreflightIssueCollector.StageOutcome.ran("No texture atlases found.");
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

        return PreflightIssueCollector.StageOutcome.ran(
                "Checked " + atlases.size() + " texture atlas page(s), " + totalPixels + " total pixels.");
    }

    // ---- Stage 3: motion3 ---------------------------------------------------

    private static PreflightIssueCollector.StageOutcome runMotion3Stage(
            final List<PreflightSceneIndex> sceneIndices,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        if (sceneIndices.isEmpty()) {
            return PreflightIssueCollector.StageOutcome.skipped(
                    "No animation scenes available for motion3 validation.");
        }
        for (final PreflightSceneIndex sceneIndex : sceneIndices) {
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
        return PreflightIssueCollector.StageOutcome.ran(
                "Checked " + sceneIndices.size() + " animation scene(s) for motion3.");
    }

    private static void checkSceneLoopSeamContinuity(
            final PreflightSceneIndex sceneIndex,
            final String sceneId,
            final String sceneName,
            final PreflightIssueCollector collector,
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

    // ---- Shared helpers -----------------------------------------------------

    private static void validateRuntimeIds(
            final RuntimeExportPreflightStage stage,
            final String objectKind,
            final List<PreflightModelIndex.IdName> entries,
            final PreflightIssueCollector collector,
            final BooleanSupplier cancelled) {
        final Set<String> seen = new HashSet<>();
        for (final PreflightModelIndex.IdName entry : entries) {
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

    static boolean isVersionAtLeast(final String version, final int reqMajor, final int reqMinor, final int reqPatch) {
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

    static void throwIfCancelled(final BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("Runtime export preflight cancelled.");
        }
    }

    static <T> List<T> safeList(final java.util.function.Supplier<List<T>> supplier) {
        try {
            final List<T> result = supplier.get();
            return result == null ? List.of() : result;
        } catch (UnsupportedOperationException ignored) {
            return List.of();
        }
    }

    static <K, V> Map<K, V> safeMap(final java.util.function.Supplier<Map<K, V>> supplier) {
        try {
            final Map<K, V> result = supplier.get();
            return result == null ? Map.of() : result;
        } catch (UnsupportedOperationException ignored) {
            return Map.of();
        }
    }

    private static List<PreflightSceneIndex> captureSceneIndices(
            final List<AnimationScene> boundedScenes,
            final PreflightModelIndex modelIndex,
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
        final List<PreflightSceneIndex> result = new ArrayList<>(scenesToIndex.size());
        for (final AnimationScene scene : scenesToIndex) {
            throwIfCancelled(cancelled);
            result.add(PreflightSceneIndex.capture(scene, modelIndex, collectTrackUserData, needMotion3, cancelled));
        }
        return List.copyOf(result);
    }

    static String safeModelName(final CubismModel model) {
        try {
            final String name = model.name();
            return name == null || name.isBlank() ? model.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return model.id().value();
        }
    }

    static String safeName(final Drawable drawable) {
        try {
            final String name = drawable.name();
            return name == null || name.isBlank() ? drawable.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return drawable.id().value();
        }
    }

    static String safeName(final Deformer deformer) {
        try {
            final String name = deformer.name();
            return name == null || name.isBlank() ? deformer.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return deformer.id().value();
        }
    }

    static String safeMessage(final RuntimeException failure) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? failure.getClass().getSimpleName() : msg;
    }
}

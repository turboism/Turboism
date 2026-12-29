package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.core.CoreVersion;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocData;
import dev.turboism.sdk.cubism.core.MocInfo;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.IdName;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.ModelIndex;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.SceneIndex;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.id.ArtMeshId;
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
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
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

            final ModelIndex index = ModelIndex.capture(model, checkCancelled);
            final RuntimeAnimationExportSettings animSettings = effectiveAnimationSettings(opts);
            final List<SceneIndex> sceneIndices =
                    captureSceneIndices(boundedScenes, index, opts, animSettings, checkCancelled);
            final IssueCollector collector = new IssueCollector(opts.maxFindings());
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
                    collector.error(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "parameter",
                            name,
                            "MOC3_PARAMETER_NON_FINITE_RANGE",
                            "Parameter '" + id + "' has non-finite min/default/max values.",
                            "Set finite minimum, default, and maximum values on parameter '" + id + "'.");
                } else if (min > max || def < min || def > max) {
                    collector.error(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "parameter",
                            name,
                            "MOC3_PARAMETER_INVALID_RANGE",
                            "Parameter '" + id + "' has invalid range [" + min + ", " + max + "] with default " + def
                                    + ".",
                            "Ensure minimum <= default <= maximum for parameter '" + id + "'.");
                }
            } catch (UnsupportedOperationException ignored) {
                // Backend does not expose parameter range metadata.
            }
        }

        // Unresolved parameter bindings on drawables and deformers
        validateParameterBindings(
                index.drawables,
                "art_mesh",
                "ArtMesh",
                d -> d.id().value(),
                d -> safeName(d.id().value(), d::name),
                d -> safeList(d::parameterIds),
                index.parameterIds,
                collector,
                cancelled);
        validateParameterBindings(
                index.deformers,
                "deformer",
                "Deformer",
                d -> d.id().value(),
                d -> safeName(d.id().value(), d::name),
                d -> safeList(d::parameterIds),
                index.parameterIds,
                collector,
                cancelled);

        // Target format version compatibility checks
        if (targetFormat == CubismMocFormat.V5_03_00
                && hostVersion != null
                && !hostVersion.isBlank()
                && !isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, 0)) {
            collector.modelError(
                    RuntimeExportPreflightStage.MOC3,
                    model,
                    "MOC3_TARGET_FORMAT_UNSUPPORTED",
                    "Target format V5_03_00 requires Cubism Editor 5.3.00 or later (host is " + hostVersion + ").",
                    "Select V5_00_00 or upgrade Cubism Editor to 5.3.00+.");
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

        return StageOutcome.ran("Checked "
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
                collector.modelError(
                        RuntimeExportPreflightStage.MOC3,
                        model,
                        "MOC3_TRIAL_EXPORT_FAILED",
                        "In-memory MOC3 trial export returned empty bytes.",
                        "Verify model structure and atlas state before exporting.");
                return;
            }
            final MocInfo info = coreRuntime.mocInspector().inspect(MocData.copyOf(mocBytes));
            if (info == null || info.consistency() != MocConsistency.CONSISTENT) {
                final String status = info == null ? "NULL" : info.consistency().name();
                collector.modelError(
                        RuntimeExportPreflightStage.MOC3,
                        model,
                        "MOC3_CORE_INCONSISTENT",
                        "Cubism Core reported MOC3 consistency " + status + " for in-memory trial export.",
                        "Inspect corrupted geometry, masks, or deformer bindings and retry export preflight.");
            }
        } catch (RuntimeException failure) {
            collector.modelError(
                    RuntimeExportPreflightStage.MOC3,
                    model,
                    "MOC3_TRIAL_EXPORT_FAILED",
                    "In-memory MOC3 trial export failed: " + safeMessage(failure),
                    "Resolve blocking model/atlas issues reported in preflight and re-run.");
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
            collector.modelError(
                    RuntimeExportPreflightStage.TEXTURES,
                    model,
                    "TEXTURES_ATLAS_MISSING",
                    "Model has no texture atlas pages configured.",
                    "Generate and pack at least one texture atlas before exporting MOC3.");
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
                collector.error(
                        RuntimeExportPreflightStage.TEXTURES,
                        atlasId,
                        "texture_atlas",
                        atlasName,
                        "TEXTURES_ATLAS_INVALID_DIMENSIONS",
                        "Texture atlas '" + atlasName + "' has invalid dimensions " + width + "x" + height + ".",
                        "Resize texture atlas '" + atlasName + "' to valid positive power-of-two dimensions.");
                continue;
            }
            if (width > opts.maxTextureDimension() || height > opts.maxTextureDimension()) {
                collector.error(
                        RuntimeExportPreflightStage.TEXTURES,
                        atlasId,
                        "texture_atlas",
                        atlasName,
                        "TEXTURES_ATLAS_DIMENSION_EXCEEDED",
                        "Texture atlas '" + atlasName + "' (" + width + "x" + height + ") exceeds per-page limit of "
                                + opts.maxTextureDimension() + "px.",
                        "Reduce atlas size or split across multiple texture atlas pages.");
            }
            if (atlas.modelImageCount() <= 0) {
                collector.warning(
                        RuntimeExportPreflightStage.TEXTURES,
                        atlasId,
                        "texture_atlas",
                        atlasName,
                        "TEXTURES_ATLAS_EMPTY",
                        "Texture atlas '" + atlasName + "' has 0 placed model images.",
                        "Remove the unused atlas page or place model images on it.",
                        List.of(atlasId));
            }
            totalPixels = Math.addExact(totalPixels, (long) width * height);
        }

        if (totalPixels > opts.maxTotalTexturePixels()) {
            collector.error(
                    RuntimeExportPreflightStage.TEXTURES,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "TEXTURES_PIXEL_BUDGET_EXCEEDED",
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
                collector.error(
                        RuntimeExportPreflightStage.MOTION3,
                        sceneId,
                        "animation_scene",
                        sceneName,
                        "MOTION3_INVALID_FPS",
                        "Animation scene '" + sceneName + "' has invalid FPS (" + fps + ").",
                        "Set a finite positive frame rate (e.g. 30 or 60 FPS) on scene '" + sceneName + "'.");
            }
            if (scene.durationFrames() < 0) {
                sceneHasFatalTiming = true;
                collector.error(
                        RuntimeExportPreflightStage.MOTION3,
                        sceneId,
                        "animation_scene",
                        sceneName,
                        "MOTION3_INVALID_DURATION",
                        "Animation scene '" + sceneName + "' has negative duration (" + scene.durationFrames()
                                + " frames).",
                        "Set a non-negative duration on scene '" + sceneName + "'.");
            }

            for (final RuntimeExportPreflightIssue finding : sceneIndex.motion3Findings) {
                throwIfCancelled(cancelled);
                collector.add(finding);
            }

            if (!sceneHasFatalTiming) {
                runSchemaCheck(
                        collector,
                        RuntimeExportPreflightStage.MOTION3,
                        sceneId,
                        "animation_scene",
                        sceneName,
                        "MOTION3_SCHEMA_VALIDATION_FAILED",
                        "Motion3 serialization/schema check failed for scene '" + sceneName + "': ",
                        "Fix invalid animation curves, timestamps, or metadata in scene '" + sceneName + "'.",
                        () -> RuntimeAnimationExporter.validateMotion3Preflight(
                                scene, sceneIndex.exportableAttributes, sceneIndex.trackUserDataEvents, animSettings));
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
            runSchemaCheck(
                    collector,
                    RuntimeExportPreflightStage.EXP3,
                    model.id().value(),
                    "expression",
                    animSettings.baseName(),
                    "EXP3_SCHEMA_VALIDATION_FAILED",
                    "Expression3 serialization/schema check failed: ",
                    "Verify expression parameter IDs, finite values, blend modes, and fade timings.",
                    () -> {
                        if (!animSettings.expressionParameters().isEmpty()) {
                            RuntimeAnimationExporter.validateExp3Preflight(index.parameters, animSettings);
                        } else {
                            final SceneIndex firstScene = sceneIndices.get(0);
                            RuntimeAnimationExporter.validateExp3Preflight(
                                    firstScene.scene, firstScene.exportableAttributes, animSettings);
                        }
                    });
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
        final String safeId = paramId == null ? "" : paramId;
        final List<String> related = paramId == null ? List.of() : List.of(paramId);
        if (paramId == null || paramId.isBlank() || !index.parameterIds.contains(paramId)) {
            collector.error(
                    RuntimeExportPreflightStage.EXP3,
                    safeId,
                    "expression",
                    exprName,
                    "EXP3_UNRESOLVED_PARAMETER_REF",
                    "Expression '" + exprName + "' references unknown parameter '" + paramId + "'.",
                    "Bind expression '" + exprName + "' to an existing model parameter or remove '" + paramId + "'.",
                    paramId == null || paramId.isBlank() ? List.of() : List.of(paramId));
        }
        if (!Double.isFinite(value)) {
            collector.error(
                    RuntimeExportPreflightStage.EXP3,
                    safeId,
                    "expression",
                    exprName,
                    "EXP3_INVALID_VALUE",
                    "Expression '" + exprName + "' has non-finite value for parameter '" + paramId + "'.",
                    "Set a finite numeric value on parameter '" + paramId + "' in expression '" + exprName + "'.",
                    related);
        }
        if (blend == null || !VALID_EXP3_BLENDS.contains(blend)) {
            collector.error(
                    RuntimeExportPreflightStage.EXP3,
                    safeId,
                    "expression",
                    exprName,
                    "EXP3_INVALID_BLEND_MODE",
                    "Expression '" + exprName + "' uses unsupported blend mode '" + blend + "' for parameter '"
                            + paramId + "'.",
                    "Use one of Add, Multiply, or Overwrite.",
                    related);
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
                    collector.error(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_UNRESOLVED_PART_REF",
                            groupLabel + " references unknown part '" + partId + "'.",
                            "Replace or remove missing part '" + partId + "' in " + groupLabel + ".");
                }
                if (!seenAcrossGroups.add(partId)) {
                    collector.error(
                            RuntimeExportPreflightStage.POSE3,
                            partId,
                            "part",
                            groupLabel,
                            "POSE3_DUPLICATE_PART_IN_GROUPS",
                            "Part '" + partId + "' appears in multiple pose groups.",
                            "Keep each mutually exclusive part in at most one pose group.");
                }
                for (final String linkId : part.link()) {
                    if (!index.partIds.contains(linkId)) {
                        collector.error(
                                RuntimeExportPreflightStage.POSE3,
                                linkId,
                                "part",
                                groupLabel,
                                "POSE3_UNRESOLVED_LINK_PART_REF",
                                "Pose part '" + partId + "' links unknown part '" + linkId + "'.",
                                "Update or remove missing linked part '" + linkId + "' on '" + partId + "'.",
                                List.of(partId, linkId));
                    }
                }
            }
        }

        runSchemaCheck(
                collector,
                RuntimeExportPreflightStage.POSE3,
                model.id().value(),
                "pose_group",
                animSettings.baseName(),
                "POSE3_SCHEMA_VALIDATION_FAILED",
                "Pose3 serialization/schema check failed: ",
                "Verify pose group part IDs and fade timings.",
                () -> {
                    final RuntimeAnimationExportSettings poseSettings = new RuntimeAnimationExportSettings(
                            animSettings.baseName(),
                            Set.of(RuntimeAnimationAssetKind.POSE3),
                            animSettings.fadeInTime(),
                            animSettings.fadeOutTime(),
                            List.of(),
                            groupsToCheck,
                            List.of());
                    RuntimeAnimationExporter.validatePose3Preflight(index.parts, poseSettings);
                });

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
                collector.error(
                        RuntimeExportPreflightStage.USERDATA3,
                        entry.id(),
                        "art_mesh",
                        entry.id(),
                        "USERDATA3_UNRESOLVED_TARGET_REF",
                        "UserData3 entry targets unknown ArtMesh '" + entry.id() + "'.",
                        "Remove the stale UserData3 entry or target an existing ArtMesh ID.");
            }
        }

        for (final RuntimeAnimationExportSettings.MotionUserDataEvent event : animSettings.motionUserData()) {
            throwIfCancelled(cancelled);
            checked++;
            if (!Double.isFinite(event.time()) || event.time() < 0.0) {
                collector.error(
                        RuntimeExportPreflightStage.USERDATA3,
                        model.id().value(),
                        "userdata",
                        animSettings.baseName(),
                        "USERDATA3_INVALID_MOTION_EVENT",
                        "Motion user-data event has invalid time (" + event.time() + ").",
                        "Use finite non-negative event timestamps.");
            }
        }

        final AnimationScene firstScene = scenes.isEmpty() ? null : scenes.get(0);
        if (checked > 0 || firstScene != null) {
            runSchemaCheck(
                    collector,
                    RuntimeExportPreflightStage.USERDATA3,
                    model.id().value(),
                    "userdata",
                    animSettings.baseName(),
                    "USERDATA3_SCHEMA_VALIDATION_FAILED",
                    "UserData3 serialization/schema check failed: ",
                    "Verify ArtMesh user data entries and scene markers.",
                    () -> RuntimeAnimationExporter.validateUserData3Preflight(
                            firstScene, index.drawables, animSettings));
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
                runSchemaCheck(
                        collector,
                        RuntimeExportPreflightStage.FADE,
                        scene.guid() == null ? "" : scene.guid(),
                        "animation_scene",
                        scene.name(),
                        "FADE_SCHEMA_VALIDATION_FAILED",
                        "Fade serialization/schema check failed for scene '" + scene.name() + "': ",
                        "Verify parameter fade times are finite and non-negative.",
                        () -> RuntimeAnimationExporter.validateFadePreflight(
                                sceneIndex.exportableAttributes, animSettings));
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
        final String safeId = paramId == null ? "" : paramId;
        final List<String> related = paramId == null ? List.of() : List.of(paramId);
        if (paramId == null || !index.parameterIds.contains(paramId)) {
            collector.error(
                    RuntimeExportPreflightStage.FADE,
                    safeId,
                    "parameter",
                    safeId,
                    "FADE_UNRESOLVED_PARAMETER_REF",
                    "Fade override '" + field + "' references unknown parameter '" + paramId + "'.",
                    "Remove or update the fade override for missing parameter '" + paramId + "'.",
                    related);
        }
        if (time == null || !Double.isFinite(time) || time < 0.0) {
            collector.error(
                    RuntimeExportPreflightStage.FADE,
                    safeId,
                    "parameter",
                    safeId,
                    "FADE_INVALID_TIME",
                    "Parameter '" + paramId + "' has invalid " + field + " (" + time + ").",
                    "Set a finite non-negative duration in seconds.",
                    related);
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
            collector.modelError(
                    RuntimeExportPreflightStage.CDI3,
                    model,
                    "CDI3_ARTMESH_DISPLAY_INFO_UNSUPPORTED",
                    "ArtMesh display info in .cdi3.json requires Cubism Editor 5.3.05+ (host is " + hostVersion + ").",
                    "Disable includeArtMeshDisplayInfo or upgrade Cubism Editor to 5.3.05+.");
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
            final String drawableName = safeName(drawableId, drawable::name);
            for (final ArtMeshId maskId : safeList(drawable::maskIds)) {
                if (maskId == null || !index.drawableIds.contains(maskId.value())) {
                    final String missing = maskId == null ? "" : maskId.value();
                    collector.error(
                            RuntimeExportPreflightStage.MODEL3,
                            drawableId,
                            "art_mesh",
                            drawableName,
                            "MODEL3_UNRESOLVED_CLIP_MASK_REF",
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
            collector.modelError(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model,
                    "PHYSICS3_INVALID_FPS",
                    "Physics settings FPS (" + fps + ") must be positive.",
                    "Set a positive physics FPS (e.g. 30 or 60) in Physics Settings.");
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
                    collector.error(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_INPUT_PARAMETER",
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
                    collector.error(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_UNRESOLVED_OUTPUT_PARAMETER",
                            "Physics group '" + groupName + "' drives unknown output parameter '" + paramId + "'.",
                            "Rebind or remove output parameter '" + paramId + "' in physics group '" + groupName + "'.",
                            List.of(groupId, paramId));
                }
                if (vertexCount > 0 && output.vertexIndex() >= vertexCount) {
                    collector.error(
                            RuntimeExportPreflightStage.PHYSICS3,
                            groupId,
                            "physics_group",
                            groupName,
                            "PHYSICS3_OUTPUT_VERTEX_OUT_OF_RANGE",
                            "Physics group '" + groupName + "' output '" + paramId + "' references vertex index "
                                    + output.vertexIndex() + " (vertex count is " + vertexCount + ").",
                            "Set output vertex index within [0, " + (vertexCount - 1) + "] or add pendulum vertices.",
                            List.of(groupId, paramId));
                }
            }
            if (source.enabled() && !outputs.isEmpty() && vertexCount < 2) {
                collector.warning(
                        RuntimeExportPreflightStage.PHYSICS3,
                        groupId,
                        "physics_group",
                        groupName,
                        "PHYSICS3_INSUFFICIENT_VERTICES",
                        "Enabled physics group '" + groupName + "' has outputs but fewer than 2 pendulum vertices.",
                        "Add at least 2 pendulum vertices to physics group '" + groupName + "'.",
                        List.of(groupId));
            }
        }

        if (!sources.isEmpty()
                && (physicsSimulator == null || physicsSimulator == PhysicsSimulatorService.unavailable())) {
            collector.warning(
                    RuntimeExportPreflightStage.PHYSICS3,
                    model.id().value(),
                    "model",
                    safeModelName(model),
                    "PHYSICS3_SIMULATOR_UNAVAILABLE",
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

    private static <T> void validateParameterBindings(
            final List<T> targets,
            final String objectKind,
            final String label,
            final Function<T, String> idFn,
            final Function<T, String> nameFn,
            final Function<T, List<ParameterId>> boundFn,
            final Set<String> validParameterIds,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        for (final T target : targets) {
            throwIfCancelled(cancelled);
            final String id = idFn.apply(target);
            final String name = nameFn.apply(target);
            for (final ParameterId paramId : boundFn.apply(target)) {
                if (paramId == null || !validParameterIds.contains(paramId.value())) {
                    final String missing = paramId == null ? "" : paramId.value();
                    collector.error(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            objectKind,
                            name,
                            "MOC3_UNRESOLVED_PARAMETER_BINDING",
                            label + " '" + id + "' binds unknown parameter '" + missing + "'.",
                            "Remove or rebind the missing parameter '" + missing + "' on " + label + " '" + id + "'.",
                            missing.isEmpty() ? List.of(id) : List.of(id, missing));
                }
            }
        }
    }

    private static void runSchemaCheck(
            final IssueCollector collector,
            final RuntimeExportPreflightStage stage,
            final String objectId,
            final String objectKind,
            final String objectName,
            final String code,
            final String messagePrefix,
            final String suggestion,
            final Runnable validation) {
        try {
            validation.run();
        } catch (RuntimeException failure) {
            collector.error(
                    stage, objectId, objectKind, objectName, code, messagePrefix + safeMessage(failure), suggestion);
        }
    }

    private static <T> List<T> safeList(final Supplier<List<T>> supplier) {
        try {
            final List<T> result = supplier.get();
            return result == null ? List.of() : result;
        } catch (UnsupportedOperationException ignored) {
            return List.of();
        }
    }

    private static <K, V> Map<K, V> safeMap(final Supplier<Map<K, V>> supplier) {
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
        return safeName(model.id().value(), model::name);
    }

    private static String safeName(final String fallbackId, final Supplier<String> nameSupplier) {
        return RuntimeExportFidelityScanner.safeName(fallbackId, nameSupplier);
    }

    private static String safeMessage(final RuntimeException failure) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? failure.getClass().getSimpleName() : msg;
    }

    private record StageOutcome(boolean skipped, String summary) {
        static StageOutcome ran(final String summary) {
            return new StageOutcome(false, summary);
        }

        static StageOutcome skipped(final String summary) {
            return new StageOutcome(true, summary);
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

        private void recordCount(
                final RuntimeExportPreflightStage stage, final RuntimeExportPreflightSeverity severity) {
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
        }

        void add(final RuntimeExportPreflightIssue issue) {
            recordCount(issue.stage(), issue.severity());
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
            recordCount(stage, severity);
            if (retained.size() < maxFindings) {
                retained.add(new RuntimeExportPreflightIssue(
                        stage, objectId, objectKind, objectName, code, severity, message, suggestion, relatedIds));
            } else {
                truncated = true;
            }
        }

        void error(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final String message,
                final String suggestion,
                final List<String> relatedIds) {
            add(
                    stage,
                    objectId,
                    objectKind,
                    objectName,
                    code,
                    RuntimeExportPreflightSeverity.ERROR,
                    message,
                    suggestion,
                    relatedIds);
        }

        void error(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final String message,
                final String suggestion) {
            error(stage, objectId, objectKind, objectName, code, message, suggestion, List.of(objectId));
        }

        void modelError(
                final RuntimeExportPreflightStage stage,
                final CubismModel model,
                final String code,
                final String message,
                final String suggestion) {
            error(stage, model.id().value(), "model", safeModelName(model), code, message, suggestion);
        }

        void warning(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final String message,
                final String suggestion,
                final List<String> relatedIds) {
            add(
                    stage,
                    objectId,
                    objectKind,
                    objectName,
                    code,
                    RuntimeExportPreflightSeverity.WARNING,
                    message,
                    suggestion,
                    relatedIds);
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
}

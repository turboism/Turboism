package dev.turboism.plugin.mcp.domain.validation;

import static dev.turboism.plugin.mcp.domain.validation.McpGeometryValidationDomain.fields;
import static dev.turboism.plugin.mcp.domain.validation.McpGeometryValidationDomain.text;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.LongSupplier;

/** Internal handler for {@link McpGeometryValidationDomain#INTERVAL_SCAN}. */
final class McpIntervalScanHandler {

    private static final int MAX_SCAN_ART_MESH_IDS = 256;
    private static final int MAX_SCAN_SCOPE_IDS = 128;
    private static final int MAX_SCAN_TRACKED_OBJECTS = 64;
    private static final int MAX_SCAN_TRACKED_VERTICES_TOTAL = 256;
    private static final int MAX_SCAN_PARAMETER_ENTRIES = 64;
    private static final int MAX_OUTPUT_POSE_PARAMETERS = 256;
    private static final int MAX_OUTPUT_PROBLEM_MESHES = 256;

    private final CubismFacade cubism;
    private final McpRenderGeometry.RenderContextSource render;
    private final LongSupplier clockNanos;

    McpIntervalScanHandler(
            final CubismFacade cubism,
            final McpRenderGeometry.RenderContextSource render,
            final LongSupplier clockNanos) {
        this.cubism = cubism;
        this.render = render;
        this.clockNanos = clockNanos;
    }

    // ---- interval_scan ------------------------------------------------------

    record IntervalScanRequest(
            String documentId,
            String modelId,
            Object expectedState,
            String mode,
            String parameterId,
            Double from,
            Double to,
            String secondParameterId,
            Double secondFrom,
            Double secondTo,
            Map<String, Float> startParameters,
            Map<String, Float> endParameters,
            Map<String, Float> fixedParameters,
            String animationName,
            String sceneGuid,
            String sceneName,
            String trackGuid,
            Double startFrame,
            Double endFrame,
            Set<String> artMeshIds,
            Set<String> deformerIds,
            Set<String> partIds,
            List<McpIntervalScanEngine.TrackedVertexSpec> trackedVertices,
            McpIntervalScanEngine.ScanThresholds thresholds,
            int initialSamples,
            int budget,
            Double minStep,
            long timeBudgetMs,
            int topK,
            int maxWorstTrianglesPerMesh) {}

    record IntervalScanSnapshot(
            IntervalScanRequest request,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot,
            McpIntervalScanEngine.ScanSource source,
            double resolvedMinStep,
            Map<String, Object> error) {
        static IntervalScanSnapshot failed(final Map<String, Object> error) {
            return new IntervalScanSnapshot(null, null, null, 0.0, error);
        }
    }

    McpRegisteredTool.PrepareResult<IntervalScanRequest> prepareIntervalScan(final Map<String, Object> args) {
        try {
            final Set<String> allowed = Set.of(
                    "documentId",
                    "modelId",
                    "expectedState",
                    "mode",
                    "parameterId",
                    "from",
                    "to",
                    "secondParameterId",
                    "secondFrom",
                    "secondTo",
                    "startParameters",
                    "endParameters",
                    "fixedParameters",
                    "animationName",
                    "sceneGuid",
                    "sceneName",
                    "trackGuid",
                    "startFrame",
                    "endFrame",
                    "artMeshIds",
                    "deformerIds",
                    "partIds",
                    "trackedVertices",
                    "thresholds",
                    "initialSamples",
                    "budget",
                    "minStep",
                    "timeBudgetMs",
                    "topK",
                    "maxWorstTrianglesPerMesh");
            if (!allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unexpected argument in interval_scan request");
            }
            final String documentId = optionalText(args.get("documentId"));
            final String modelId = optionalText(args.get("modelId"));
            if ((documentId == null) != (modelId == null)) {
                throw new IllegalArgumentException(
                        "documentId and modelId must either both be supplied or both omitted");
            }
            final Object expectedState = args.get("expectedState");
            final String rawMode = optionalText(args.get("mode"));
            final String mode = rawMode != null
                    ? rawMode
                    : (args.containsKey("animationName")
                                    || args.containsKey("sceneGuid")
                                    || args.containsKey("sceneName")
                                    || args.containsKey("trackGuid")
                                    || args.containsKey("startFrame")
                                    || args.containsKey("endFrame"))
                            ? "animation"
                            : "parameter_path";
            if (!"parameter_path".equals(mode) && !"animation".equals(mode)) {
                throw new IllegalArgumentException("mode must be 'parameter_path' or 'animation'");
            }

            final String parameterId = optionalText(args.get("parameterId"));
            final Double from = optionalFiniteDouble(args.get("from"));
            final Double to = optionalFiniteDouble(args.get("to"));
            final String secondParameterId = optionalText(args.get("secondParameterId"));
            final Double secondFrom = optionalFiniteDouble(args.get("secondFrom"));
            final Double secondTo = optionalFiniteDouble(args.get("secondTo"));
            final Map<String, Float> startParameters = optionalFloatMap(args.get("startParameters"));
            final Map<String, Float> endParameters = optionalFloatMap(args.get("endParameters"));
            final Map<String, Float> fixedParameters = optionalFloatMap(args.get("fixedParameters"));
            final String animationName = optionalText(args.get("animationName"));
            final String sceneGuid = optionalText(args.get("sceneGuid"));
            final String sceneName = optionalText(args.get("sceneName"));
            final String trackGuid = optionalText(args.get("trackGuid"));
            final Double startFrame = optionalFiniteDouble(args.get("startFrame"));
            final Double endFrame = optionalFiniteDouble(args.get("endFrame"));

            if ("parameter_path".equals(mode)) {
                if (animationName != null
                        || sceneGuid != null
                        || sceneName != null
                        || trackGuid != null
                        || startFrame != null
                        || endFrame != null) {
                    throw new IllegalArgumentException("Animation arguments are not permitted in parameter_path mode");
                }
                final boolean hasAxisForm = parameterId != null;
                final boolean hasVectorForm = !startParameters.isEmpty() || !endParameters.isEmpty();
                if (hasAxisForm == hasVectorForm) {
                    throw new IllegalArgumentException(
                            "parameter_path requires either parameterId (with optional secondParameterId) or startParameters/endParameters");
                }
                if (!hasAxisForm
                        && (from != null
                                || to != null
                                || secondParameterId != null
                                || secondFrom != null
                                || secondTo != null)) {
                    throw new IllegalArgumentException(
                            "from/to/secondParameterId cannot be combined with startParameters/endParameters");
                }
                if (secondParameterId == null && (secondFrom != null || secondTo != null)) {
                    throw new IllegalArgumentException("secondFrom/secondTo require secondParameterId");
                }
                if (parameterId != null && parameterId.equals(secondParameterId)) {
                    throw new IllegalArgumentException("parameterId and secondParameterId must be distinct");
                }
                if (hasVectorForm && (startParameters.isEmpty() || endParameters.isEmpty())) {
                    throw new IllegalArgumentException("Both startParameters and endParameters are required");
                }
            } else {
                if (parameterId != null
                        || from != null
                        || to != null
                        || secondParameterId != null
                        || secondFrom != null
                        || secondTo != null
                        || !startParameters.isEmpty()
                        || !endParameters.isEmpty()) {
                    throw new IllegalArgumentException("Parameter path arguments are not permitted in animation mode");
                }
                if (startFrame != null && endFrame != null && startFrame >= endFrame) {
                    throw new IllegalArgumentException("startFrame must be strictly less than endFrame");
                }
            }

            final Set<String> artMeshIds = optionalIdSet(args.get("artMeshIds"), MAX_SCAN_ART_MESH_IDS);
            final Set<String> deformerIds = optionalIdSet(args.get("deformerIds"), MAX_SCAN_SCOPE_IDS);
            final Set<String> partIds = optionalIdSet(args.get("partIds"), MAX_SCAN_SCOPE_IDS);
            final List<McpIntervalScanEngine.TrackedVertexSpec> trackedVertices =
                    parseTrackedVertices(args.get("trackedVertices"));
            final McpIntervalScanEngine.ScanThresholds thresholds = parseScanThresholds(args.get("thresholds"));
            final int budget = McpToolArgParsers.optionalInt(
                    args,
                    "budget",
                    McpIntervalScanEngine.DEFAULT_BUDGET,
                    McpIntervalScanEngine.MIN_BUDGET,
                    McpIntervalScanEngine.MAX_BUDGET);
            final int initialSamples = McpToolArgParsers.optionalInt(
                    args,
                    "initialSamples",
                    Math.min(McpIntervalScanEngine.DEFAULT_INITIAL_SAMPLES, budget),
                    2,
                    McpIntervalScanEngine.MAX_INITIAL_SAMPLES);
            final Double minStep = optionalFiniteDouble(args.get("minStep"));
            if (minStep != null && minStep <= 0.0) {
                throw new IllegalArgumentException("minStep must be positive");
            }
            final long timeBudgetMs = McpToolArgParsers.optionalInt(
                    args, "timeBudgetMs", (int) McpIntervalScanEngine.DEFAULT_TIME_BUDGET_MS, 1, (int)
                            McpIntervalScanEngine.MAX_TIME_BUDGET_MS);
            final int topK = McpToolArgParsers.optionalInt(
                    args, "topK", McpIntervalScanEngine.DEFAULT_TOP_K, 1, McpIntervalScanEngine.MAX_TOP_K);
            final int maxWorstTrianglesPerMesh = McpToolArgParsers.optionalInt(
                    args,
                    "maxWorstTrianglesPerMesh",
                    McpIntervalScanEngine.DEFAULT_MAX_WORST_TRIANGLES_PER_MESH,
                    1,
                    McpIntervalScanEngine.MAX_WORST_TRIANGLES_PER_MESH);

            return new McpRegisteredTool.PrepareResult.Ready<>(new IntervalScanRequest(
                    documentId,
                    modelId,
                    expectedState,
                    mode,
                    parameterId,
                    from,
                    to,
                    secondParameterId,
                    secondFrom,
                    secondTo,
                    startParameters,
                    endParameters,
                    fixedParameters,
                    animationName,
                    sceneGuid,
                    sceneName,
                    trackGuid,
                    startFrame,
                    endFrame,
                    artMeshIds,
                    deformerIds,
                    partIds,
                    trackedVertices,
                    thresholds,
                    initialSamples,
                    budget,
                    minStep,
                    timeBudgetMs,
                    topK,
                    maxWorstTrianglesPerMesh));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(intervalScanError(failure));
        }
    }

    IntervalScanSnapshot snapshotIntervalScan(final IntervalScanRequest request) {
        try {
            if (cubism == null || render == null) {
                throw new IllegalStateException("Interval scan requires pose evaluator runtime bindings");
            }
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot =
                    McpSoftwarePoseEvaluator.captureSnapshot(cubism, render, request.expectedState());
            if (request.documentId() != null) {
                if (!request.documentId().equals(poseSnapshot.state().get("documentId"))
                        || !request.modelId().equals(poseSnapshot.state().get("modelId"))) {
                    throw new McpDomainSupport.Stale();
                }
            }
            final McpIntervalScanEngine.ScanSource source;
            final double resolvedMinStep;
            if ("parameter_path".equals(request.mode())) {
                source = buildParameterPathSource(request, poseSnapshot);
                final double span = Math.abs(source.rangeEnd() - source.rangeStart());
                resolvedMinStep = request.minStep() != null
                        ? request.minStep()
                        : Math.max(McpIntervalScanEngine.DEFAULT_NORMALIZED_MIN_STEP, span * 1.0e-3);
            } else {
                final CubismModel activeModel = render.context().model();
                final McpIntervalScanEngine.AnimationTimelineSnapshot timeline =
                        captureAnimationTimelineSnapshot(activeModel, request, poseSnapshot);
                final double startFrame =
                        request.startFrame() != null ? request.startFrame() : timeline.sceneStartFrame();
                final double endFrame = request.endFrame() != null
                        ? request.endFrame()
                        : (double) timeline.sceneStartFrame() + timeline.sceneDurationFrames();
                source = new McpIntervalScanEngine.AnimationTimelineSource(
                        timeline, startFrame, endFrame, request.fixedParameters());
                resolvedMinStep = request.minStep() != null
                        ? request.minStep()
                        : McpIntervalScanEngine.DEFAULT_ANIMATION_MIN_STEP;
            }
            return new IntervalScanSnapshot(request, poseSnapshot, source, resolvedMinStep, null);
        } catch (RuntimeException failure) {
            return IntervalScanSnapshot.failed(intervalScanError(failure));
        }
    }

    Map<String, Object> computeIntervalScan(final IntervalScanSnapshot captured) {
        if (captured.error() != null) {
            return captured.error();
        }
        try {
            final IntervalScanRequest req = captured.request();
            final McpIntervalScanEngine.ScanConfig config = new McpIntervalScanEngine.ScanConfig(
                    captured.source(),
                    req.artMeshIds(),
                    req.deformerIds(),
                    req.partIds(),
                    req.trackedVertices(),
                    req.thresholds(),
                    req.initialSamples(),
                    req.budget(),
                    captured.resolvedMinStep(),
                    req.timeBudgetMs(),
                    req.topK(),
                    req.maxWorstTrianglesPerMesh());
            final McpRequestRegistry.Cancellation cancellation = McpRequestRegistry::cancelled;
            final McpIntervalScanEngine.ScanReport report =
                    McpIntervalScanEngine.scan(captured.poseSnapshot(), config, cancellation::cancelled, clockNanos);
            return buildBoundedIntervalScanEnvelope(captured.poseSnapshot().state(), report);
        } catch (RuntimeException failure) {
            return intervalScanError(failure);
        }
    }

    private static McpIntervalScanEngine.ParameterPathSource buildParameterPathSource(
            final IntervalScanRequest req, final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> params = snapshot.parametersById();
        final List<String> axes = new ArrayList<>();
        final Map<String, Float> startMap = new LinkedHashMap<>();
        final Map<String, Float> endMap = new LinkedHashMap<>();
        final boolean singleNative;

        if (req.parameterId() != null) {
            final McpSoftwarePoseEvaluator.ParameterSpec primary = params.get(req.parameterId());
            if (primary == null) {
                throw new NoSuchElementException("Unknown parameter: " + req.parameterId());
            }
            axes.add(primary.id());
            startMap.put(primary.id(), req.from() != null ? req.from().floatValue() : primary.minimum());
            endMap.put(primary.id(), req.to() != null ? req.to().floatValue() : primary.maximum());
            if (req.secondParameterId() != null) {
                final McpSoftwarePoseEvaluator.ParameterSpec secondary = params.get(req.secondParameterId());
                if (secondary == null) {
                    throw new NoSuchElementException("Unknown parameter: " + req.secondParameterId());
                }
                axes.add(secondary.id());
                startMap.put(
                        secondary.id(),
                        req.secondFrom() != null ? req.secondFrom().floatValue() : secondary.minimum());
                endMap.put(
                        secondary.id(), req.secondTo() != null ? req.secondTo().floatValue() : secondary.maximum());
                singleNative = false;
            } else {
                singleNative = true;
            }
        } else {
            final Set<String> keys = new LinkedHashSet<>(req.startParameters().keySet());
            keys.addAll(req.endParameters().keySet());
            if (keys.isEmpty()) {
                throw new IllegalArgumentException("startParameters and endParameters must not be empty");
            }
            for (String key : keys) {
                final McpSoftwarePoseEvaluator.ParameterSpec spec = params.get(key);
                if (spec == null) {
                    throw new NoSuchElementException("Unknown parameter: " + key);
                }
                axes.add(key);
                final Float s = req.startParameters().get(key);
                final Float e = req.endParameters().get(key);
                startMap.put(key, s != null ? s : spec.baselineValue());
                endMap.put(key, e != null ? e : spec.baselineValue());
            }
            singleNative = false;
        }
        for (String fixedKey : req.fixedParameters().keySet()) {
            if (startMap.containsKey(fixedKey)) {
                throw new IllegalArgumentException("fixedParameters cannot overlap moving axis: " + fixedKey);
            }
        }
        return new McpIntervalScanEngine.ParameterPathSource(
                axes, startMap, endMap, req.fixedParameters(), singleNative);
    }

    private static McpIntervalScanEngine.AnimationTimelineSnapshot captureAnimationTimelineSnapshot(
            final CubismModel model,
            final IntervalScanRequest req,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot) {
        final List<AnimationDocument> documents = model.animationDocuments();
        if (documents.isEmpty()) {
            throw new NoSuchElementException("No open animation document associated with active model");
        }
        final AnimationDocument doc = req.animationName() == null
                ? documents.get(0)
                : documents.stream()
                        .filter(d -> req.animationName().equals(d.animationName()))
                        .findFirst()
                        .orElseThrow(
                                () -> new NoSuchElementException("Unknown animation document: " + req.animationName()));
        final AnimationScene scene = resolveAnimationScene(doc, req.sceneGuid(), req.sceneName());

        final List<TrackWalkEntry> allTracks = new ArrayList<>();
        collectTracks(scene.tracks(), true, false, allTracks);

        final TrackWalkEntry selected;
        if (req.trackGuid() != null) {
            selected = allTracks.stream()
                    .filter(e -> req.trackGuid().equals(e.track().guid()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Unknown animation track: " + req.trackGuid()));
            if (selected.track().kind() != AnimationTrackKind.LIVE2D_MODEL) {
                throw new IllegalArgumentException("trackGuid must reference a LIVE2D_MODEL track, got: "
                        + selected.track().kind());
            }
        } else {
            final boolean hasNestedScene =
                    allTracks.stream().anyMatch(e -> e.track().kind() == AnimationTrackKind.SCENE);
            if (hasNestedScene) {
                throw new IllegalArgumentException(
                        "Animation scene contains nested SCENE tracks, which are not supported by interval_scan; specify trackGuid for a single LIVE2D_MODEL track");
            }
            final List<TrackWalkEntry> modelTracks = allTracks.stream()
                    .filter(e -> e.track().kind() == AnimationTrackKind.LIVE2D_MODEL)
                    .toList();
            if (modelTracks.isEmpty()) {
                throw new NoSuchElementException("No LIVE2D_MODEL track found in animation scene: " + scene.guid());
            }
            if (modelTracks.size() > 1) {
                throw new IllegalArgumentException("Animation scene contains multiple LIVE2D_MODEL tracks ("
                        + modelTracks.size()
                        + "); specify trackGuid to scan a single track");
            }
            selected = modelTracks.get(0);
        }

        final AnimationTrack track = selected.track();
        if (selected.effectivelyMuted() || !selected.effectivelyVisible()) {
            throw new IllegalArgumentException("Target animation track '"
                    + track.name()
                    + "' is muted or hidden and does not contribute to playback");
        }
        rejectUnsupportedTrackEffects(track);

        final int trackStartFrame = readTrackStartFrame(track, scene.startFrame());
        final int trackDurationFrames = readTrackDurationFrames(track, scene.durationFrames());
        final int trackInternalOffset = readTrackInternalOffset(track);
        final boolean trackRepeat = readTrackRepeat(track);

        final List<McpIntervalScanEngine.AnimationParameterCurve> curves = new ArrayList<>();
        for (AnimationAttribute attr : track.attributes()) {
            if (!attr.active() || attr.parameterId().isEmpty()) {
                continue;
            }
            if (attr.kind() != AnimationAttributeKind.FLOAT && attr.kind() != AnimationAttributeKind.INTEGER) {
                continue;
            }
            final List<AnimationKeyframe> rawKeys = attr.keyframes();
            if (rawKeys.isEmpty()) {
                continue;
            }
            final List<McpIntervalScanEngine.AnimationCurveKeyframe> copied = new ArrayList<>(rawKeys.size());
            for (AnimationKeyframe kf : rawKeys) {
                if (kf.value().isEmpty()) {
                    continue;
                }
                copied.add(new McpIntervalScanEngine.AnimationCurveKeyframe(
                        kf.frame(),
                        kf.value().getAsDouble(),
                        kf.curveType().orElse(null),
                        kf.outHandle().orElse(null),
                        kf.inHandle().orElse(null)));
            }
            if (!copied.isEmpty()) {
                final String paramId = attr.parameterId().get().value();
                final int fadeInMillis = readFadeInMillis(attr);
                final int fadeOutMillis = readFadeOutMillis(attr);
                final McpSoftwarePoseEvaluator.ParameterSpec spec =
                        poseSnapshot.parametersById().get(paramId);
                final float defaultValue = spec != null ? spec.defaultValue() : 0.0f;
                curves.add(new McpIntervalScanEngine.AnimationParameterCurve(
                        paramId, copied, fadeInMillis, fadeOutMillis, defaultValue));
            }
        }
        return new McpIntervalScanEngine.AnimationTimelineSnapshot(
                doc.animationName(),
                scene.guid(),
                scene.name(),
                track.guid(),
                track.name(),
                scene.framesPerSecond(),
                scene.startFrame(),
                scene.durationFrames(),
                trackStartFrame,
                trackDurationFrames,
                trackInternalOffset,
                trackRepeat,
                curves);
    }

    private record TrackWalkEntry(AnimationTrack track, boolean effectivelyVisible, boolean effectivelyMuted) {}

    private static void collectTracks(
            final List<AnimationTrack> tracks,
            final boolean parentVisible,
            final boolean parentMuted,
            final List<TrackWalkEntry> out) {
        for (AnimationTrack track : tracks) {
            final boolean trackVisible = parentVisible && readTrackEffectiveVisible(track);
            final boolean trackMuted = parentMuted || track.muted();
            out.add(new TrackWalkEntry(track, trackVisible, trackMuted));
            final List<AnimationTrack> children = readTrackChildren(track);
            if (!children.isEmpty()) {
                collectTracks(children, trackVisible, trackMuted, out);
            }
        }
    }

    private static boolean readTrackEffectiveVisible(final AnimationTrack track) {
        try {
            return track.soloOrVisible();
        } catch (UnsupportedOperationException ignored) {
            try {
                return track.visible();
            } catch (UnsupportedOperationException fallbackIgnored) {
                return true;
            }
        }
    }

    private static List<AnimationTrack> readTrackChildren(final AnimationTrack track) {
        try {
            final List<AnimationTrack> children = track.children();
            return children == null ? List.of() : children;
        } catch (UnsupportedOperationException ignored) {
            return List.of();
        }
    }

    private static int readTrackStartFrame(final AnimationTrack track, final int fallback) {
        try {
            return track.startFrame();
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static int readTrackDurationFrames(final AnimationTrack track, final int fallback) {
        try {
            return track.durationFrames();
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static int readTrackInternalOffset(final AnimationTrack track) {
        try {
            return track.internalOffset();
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    private static boolean readTrackRepeat(final AnimationTrack track) {
        try {
            return track.repeat();
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private static int readFadeInMillis(final AnimationAttribute attr) {
        try {
            return attr.fadeInMillis().orElse(0);
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    private static int readFadeOutMillis(final AnimationAttribute attr) {
        try {
            return attr.fadeOutMillis().orElse(0);
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    private static void rejectUnsupportedTrackEffects(final AnimationTrack track) {
        try {
            final var formEdit = track.formEditEffect();
            if (formEdit.isPresent() && formEdit.get().applyEditResult()) {
                throw new IllegalArgumentException(
                        "Target animation track has active Form Animation edits, which are not supported by scalar interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose formEditEffect; continue.
        }
        try {
            final var eyeBlink = track.eyeBlinkEffect();
            if (eyeBlink.isPresent() && eyeBlink.get().active()) {
                throw new IllegalArgumentException(
                        "Target animation track has an active EyeBlink dynamic effect; bake to keyframes before running interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose eyeBlinkEffect; continue.
        }
        try {
            final var lipSync = track.lipSyncEffect();
            if (lipSync.isPresent() && lipSync.get().active()) {
                throw new IllegalArgumentException(
                        "Target animation track has an active LipSync dynamic effect; bake to keyframes before running interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose lipSyncEffect; continue.
        }
        try {
            final var paramCtrl = track.paramCtrlGroupsEffect();
            if (paramCtrl.isPresent() && paramCtrl.get().active()) {
                throw new IllegalArgumentException(
                        "Target animation track has an active ParamCtrlGroups dynamic effect; bake to keyframes before running interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose paramCtrlGroupsEffect; continue.
        }
    }

    private static AnimationScene resolveAnimationScene(
            final AnimationDocument doc, final String sceneGuid, final String sceneName) {
        final List<AnimationScene> scenes = doc.scenes();
        if (scenes.isEmpty()) {
            throw new NoSuchElementException("Animation document has no scenes: " + doc.animationName());
        }
        if (sceneGuid != null) {
            return scenes.stream()
                    .filter(s -> sceneGuid.equals(s.guid()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Unknown animation sceneGuid: " + sceneGuid));
        }
        if (sceneName != null) {
            return scenes.stream()
                    .filter(s -> sceneName.equals(s.name()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Unknown animation sceneName: " + sceneName));
        }
        final Optional<String> currentName = doc.currentSceneName();
        if (currentName.isPresent()) {
            final Optional<AnimationScene> active = scenes.stream()
                    .filter(s -> currentName.get().equals(s.name()))
                    .findFirst();
            if (active.isPresent()) {
                return active.get();
            }
        }
        return scenes.get(0);
    }

    private static Map<String, Object> buildBoundedIntervalScanEnvelope(
            final Map<String, Object> state, final McpIntervalScanEngine.ScanReport report) {
        final Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("targetMeshCount", report.targetMeshCount());
        summary.put("trackedVertexCount", report.trackedVertexCount());
        summary.put("totalFlaggedIntervals", report.totalFlaggedIntervals());
        summary.put("worstSeverity", report.worstSeverity());
        summary.put("maxFlippedTriangles", report.maxFlippedTriangles());
        summary.put("maxDegenerateTriangles", report.maxDegenerateTriangles());
        summary.put("maxEdgeStretch", report.maxEdgeStretch());
        summary.put("maxMidpointDeviation", report.maxMidpointDeviation());
        summary.put("minAngleDegrees", report.minAngleDegrees());
        summary.put("maxAspectRatio", report.maxAspectRatio());

        final List<Map<String, Object>> flagged = new ArrayList<>(report.flaggedIntervals().stream()
                .map(McpIntervalScanEngine.IntervalSummary::toMap)
                .toList());
        boolean truncated =
                report.totalFlaggedIntervals() > report.flaggedIntervals().size();
        final List<Map<String, Object>> worst =
                new ArrayList<>(report.worstPoses().size());
        for (McpIntervalScanEngine.PoseReport poseReport : report.worstPoses()) {
            final Map<String, Object> poseMap = new LinkedHashMap<>(poseReport.toMap());
            if (poseMap.get("parameters") instanceof List<?> params && params.size() > MAX_OUTPUT_POSE_PARAMETERS) {
                poseMap.put("parameters", List.copyOf(params.subList(0, MAX_OUTPUT_POSE_PARAMETERS)));
                truncated = true;
            }
            if (poseMap.get("problemMeshes") instanceof List<?> meshes && meshes.size() > MAX_OUTPUT_PROBLEM_MESHES) {
                poseMap.put("problemMeshes", List.copyOf(meshes.subList(0, MAX_OUTPUT_PROBLEM_MESHES)));
                truncated = true;
            }
            worst.add(Collections.unmodifiableMap(poseMap));
        }

        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", "interval_scan");
        output.put("state", state);
        output.put("mode", report.mode());
        output.put("scanSource", report.scanSource());
        output.put("stopReason", report.stopReason().name());
        output.put("evaluatedSamples", report.evaluatedSamples());
        output.put("initialSamples", report.initialSamples());
        output.put("refinedSamples", report.refinedSamples());
        output.put("budget", report.budget());
        output.put("minStep", report.minStep());
        output.put("timeBudgetMs", report.timeBudgetMs());
        output.put("elapsedMs", report.elapsedMs());
        output.put("thresholds", report.thresholds().toMap());
        output.put("summary", Map.copyOf(summary));
        output.put("flaggedIntervals", flagged);
        output.put("worstPoses", worst);
        output.put("truncated", truncated);

        while (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length
                > McpGeometryValidationDomain.MAX_INTERVAL_SCAN_RESPONSE_BYTES) {
            truncated = true;
            output.put("truncated", true);
            if (!flagged.isEmpty()) {
                flagged.remove(flagged.size() - 1);
            } else if (trimProblemMeshes(worst)) {
                // Trimmed problem mesh entries from worst poses.
            } else if (worst.size() > 1) {
                worst.remove(worst.size() - 1);
            } else if (trimSinglePoseRemainder(worst)) {
                // Trimmed remaining parameters/problemMeshes on last pose.
            } else if (!worst.isEmpty()) {
                worst.clear();
            } else {
                throw new McpDomainSupport.Budget();
            }
        }
        output.put("flaggedIntervals", List.copyOf(flagged));
        output.put("worstPoses", List.copyOf(worst));
        output.put("truncated", truncated);
        return envelope(output);
    }

    private static boolean trimProblemMeshes(final List<Map<String, Object>> worstPoses) {
        for (int i = worstPoses.size() - 1; i >= 0; i--) {
            final Map<String, Object> pose = worstPoses.get(i);
            if (pose.get("problemMeshes") instanceof List<?> meshes && meshes.size() > 1) {
                final Map<String, Object> updated = new LinkedHashMap<>(pose);
                updated.put("problemMeshes", List.copyOf(meshes.subList(0, meshes.size() / 2)));
                worstPoses.set(i, Collections.unmodifiableMap(updated));
                return true;
            }
        }
        return false;
    }

    private static boolean trimSinglePoseRemainder(final List<Map<String, Object>> worstPoses) {
        if (worstPoses.isEmpty()) {
            return false;
        }
        final Map<String, Object> pose = worstPoses.get(0);
        if (pose.get("problemMeshes") instanceof List<?> meshes && !meshes.isEmpty()) {
            final Map<String, Object> updated = new LinkedHashMap<>(pose);
            updated.put("problemMeshes", List.of());
            worstPoses.set(0, Collections.unmodifiableMap(updated));
            return true;
        }
        if (pose.get("parameters") instanceof List<?> params && !params.isEmpty()) {
            final Map<String, Object> updated = new LinkedHashMap<>(pose);
            updated.put("parameters", List.copyOf(params.subList(0, params.size() / 2)));
            worstPoses.set(0, Collections.unmodifiableMap(updated));
            return true;
        }
        return false;
    }

    private static Map<String, Object> intervalScanError(final RuntimeException failure) {
        final String code = McpDomainSupport.errorCode(failure, "READ_FAILED");
        final String message =
                failure.getMessage() == null || failure.getMessage().isBlank()
                        ? "Interval scan unavailable or rejected; verify arguments and active document scope."
                        : failure.getMessage();
        return envelope(Map.of("ok", false, "error", Map.of("code", code, "message", message)));
    }

    private static String optionalText(final Object raw) {
        if (raw == null) {
            return null;
        }
        return text(raw);
    }

    private static Double optionalFiniteDouble(final Object raw) {
        if (raw == null) {
            return null;
        }
        final double val = McpDomainSupport.number(raw);
        if (!Double.isFinite(val)) {
            throw new IllegalArgumentException("Numeric value must be finite");
        }
        return val;
    }

    private static Map<String, Float> optionalFloatMap(final Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map) || map.size() > MAX_SCAN_PARAMETER_ENTRIES) {
            throw new IllegalArgumentException("Parameter map must be an object with at most 64 entries");
        }
        final Map<String, Float> out = new LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            final String key = text(entry.getKey());
            final double val = McpDomainSupport.number(entry.getValue());
            if (!Double.isFinite(val)) {
                throw new IllegalArgumentException("Parameter value must be finite: " + key);
            }
            out.put(key, (float) val);
        }
        return Collections.unmodifiableMap(out);
    }

    private static Set<String> optionalIdSet(final Object raw, final int cap) {
        if (raw == null) {
            return Set.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > cap) {
            throw new IllegalArgumentException("ID list must be an array with at most " + cap + " entries");
        }
        final Set<String> out = new LinkedHashSet<>(list.size());
        for (Object item : list) {
            out.add(text(item));
        }
        return Set.copyOf(out);
    }

    private static List<McpIntervalScanEngine.TrackedVertexSpec> parseTrackedVertices(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_SCAN_TRACKED_OBJECTS) {
            throw new IllegalArgumentException(
                    "trackedVertices must be an array with at most " + MAX_SCAN_TRACKED_OBJECTS + " entries");
        }
        final List<McpIntervalScanEngine.TrackedVertexSpec> specs = new ArrayList<>(list.size());
        int totalVertices = 0;
        for (Object item : list) {
            final Map<String, Object> obj = fields(item, "objectId", "vertexIndices");
            final String objectId = text(obj.get("objectId"));
            if (!(obj.get("vertexIndices") instanceof List<?> rawIndices) || rawIndices.isEmpty()) {
                throw new IllegalArgumentException("vertexIndices must be a non-empty integer array");
            }
            final List<Integer> indices = new ArrayList<>(rawIndices.size());
            for (Object idx : rawIndices) {
                final int v = McpDomainSupport.integer(idx);
                if (v < 0) {
                    throw new IllegalArgumentException("vertexIndices entries must be non-negative");
                }
                indices.add(v);
                totalVertices++;
                if (totalVertices > MAX_SCAN_TRACKED_VERTICES_TOTAL) {
                    throw new IllegalArgumentException(
                            "Total tracked vertices exceeds cap of " + MAX_SCAN_TRACKED_VERTICES_TOTAL);
                }
            }
            specs.add(new McpIntervalScanEngine.TrackedVertexSpec(objectId, indices));
        }
        return List.copyOf(specs);
    }

    private static McpIntervalScanEngine.ScanThresholds parseScanThresholds(final Object raw) {
        if (raw == null) {
            return McpIntervalScanEngine.ScanThresholds.defaults();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("thresholds must be an object");
        }
        final Set<String> allowed = Set.of(
                "maxEdgeStretch", "degenerateAreaRatio", "minAngleDegrees", "maxAspectRatio", "maxMidpointDeviation");
        if (!allowed.containsAll(map.keySet())) {
            throw new IllegalArgumentException("Unexpected key in thresholds");
        }
        final double maxEdgeStretch = map.containsKey("maxEdgeStretch")
                ? McpDomainSupport.number(map.get("maxEdgeStretch"))
                : McpEvaluatedMeshQuality.DEFAULT_MAX_EDGE_STRETCH;
        final double degenerateAreaRatio = map.containsKey("degenerateAreaRatio")
                ? McpDomainSupport.number(map.get("degenerateAreaRatio"))
                : McpEvaluatedMeshQuality.DEFAULT_DEGENERATE_AREA_RATIO;
        final double minAngleDegrees = map.containsKey("minAngleDegrees")
                ? McpDomainSupport.number(map.get("minAngleDegrees"))
                : McpEvaluatedMeshQuality.DEFAULT_MIN_ANGLE_DEGREES;
        final double maxAspectRatio = map.containsKey("maxAspectRatio")
                ? McpDomainSupport.number(map.get("maxAspectRatio"))
                : McpEvaluatedMeshQuality.DEFAULT_MAX_ASPECT_RATIO;
        final double maxMidpointDeviation = map.containsKey("maxMidpointDeviation")
                ? McpDomainSupport.number(map.get("maxMidpointDeviation"))
                : McpIntervalScanEngine.DEFAULT_MAX_MIDPOINT_DEVIATION;
        return new McpIntervalScanEngine.ScanThresholds(
                new McpEvaluatedMeshQuality.Thresholds(
                        maxEdgeStretch, degenerateAreaRatio, minAngleDegrees, maxAspectRatio),
                maxMidpointDeviation);
    }
}

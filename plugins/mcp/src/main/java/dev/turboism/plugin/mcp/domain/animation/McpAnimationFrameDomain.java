package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.visual.McpPoseGridDomain;
import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.geometry.McpAnimationFrameEvaluator;
import dev.turboism.plugin.mcp.geometry.McpAnimationSceneSnapshot;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/**
 * Read-only offline animation frame evaluation and channel write tracing MCP domain.
 *
 * <p>Both tools use {@link McpRegisteredTool#typedUiSnapshot} to capture a single immutable
 * {@link McpAnimationSceneSnapshot.DocumentSnapshot} and
 * {@link McpSoftwarePoseEvaluator.ModelPoseSnapshot} on the UI thread, then execute all curve
 * evaluation, nested scene resolution, track filtering, write tracing, and software rasterization
 * off the UI thread via an event-driven {@link ExecutorService} and {@link CompletableFuture}
 * without mutating live playhead position, {@code soloSwitch}, model parameters, or Undo
 * history.</p>
 */
public final class McpAnimationFrameDomain {

    /** Tool name for offline animation frame evaluation and rendering. */
    public static final String EVALUATE = "turboism.animation.frame.evaluate";

    /** Tool name for offline ordered channel write tracing. */
    public static final String TRACE = "turboism.animation.frame.trace";

    /** Constant or field for max frames. */
    public static final int MAX_FRAMES = 16;
    /** Constant or field for max filter entries. */
    public static final int MAX_FILTER_ENTRIES = 256;
    /** Constant or field for max total pixels. */
    public static final int MAX_TOTAL_PIXELS = McpPoseGridDomain.MAX_TOTAL_PIXELS;

    private static final int MAX_PARAMETERS = 2048;
    private static final int MAX_PARAMETER_BYTES = 128 * 1024;
    private static final int DEFAULT_MAX_WORKERS =
            Math.min(MAX_FRAMES, Math.max(1, Runtime.getRuntime().availableProcessors()));
    private static final int DEFAULT_QUEUE_CAPACITY = MAX_FRAMES * 4;
    private static final long WORKER_KEEP_ALIVE_SECONDS = 30L;
    private static final AtomicInteger WORKER_SEQUENCE = new AtomicInteger();
    private static final ExecutorService DEFAULT_EVAL_EXECUTOR = createDefaultExecutor();

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpRenderDomain render;
    private final ExecutorService evalExecutor;

    /**
     * Creates a new {@code McpAnimationFrameDomain} using the shared bounded daemon worker pool.
     *
     * @param cubism Cubism host facade
     * @param execution MCP UI execution bridge
     * @param render render domain used when an active model document is focused
     */
    public McpAnimationFrameDomain(
            final CubismFacade cubism, final McpExecutionBridge execution, final McpRenderDomain render) {
        this(cubism, execution, render, DEFAULT_EVAL_EXECUTOR);
    }

    /**
     * Creates a new {@link McpAnimationFrameDomain} instance.
     *
     * @param cubism cubism
     * @param execution execution
     * @param render render
     * @param evalExecutor eval executor
     */
    public McpAnimationFrameDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final McpRenderDomain render,
            final ExecutorService evalExecutor) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.render = Objects.requireNonNull(render, "render");
        this.evalExecutor = Objects.requireNonNull(evalExecutor, "evalExecutor");
    }

    private static ExecutorService createDefaultExecutor() {
        final ThreadPoolExecutor executor = new ThreadPoolExecutor(
                DEFAULT_MAX_WORKERS,
                DEFAULT_MAX_WORKERS,
                WORKER_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(DEFAULT_QUEUE_CAPACITY),
                runnable -> {
                    final Thread thread =
                            new Thread(runnable, "turboism-mcp-anim-eval-worker-" + WORKER_SEQUENCE.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    /**
     * Returns the catalog of read-only offline animation frame evaluation and tracing tools.
     *
     * @return immutable {@link McpToolCatalog}
     */
    public McpToolCatalog tools() {
        final List<String> allReviewedVersions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final McpRegisteredTool evaluateTool = McpRegisteredTool.typedUiSnapshot(
                McpAnimationFrameSchemas.evaluateDefinition(),
                McpOperationEffect.READ,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.animation-timeline.read",
                        allReviewedVersions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "animation_frame_evaluate",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        allReviewedVersions,
                                        "Captures one immutable animation scene and model snapshot on the UI thread, evaluates requested frames off-thread with non-mutating track filters, and optionally renders PNGs via McpMeshRasterizer without modifying live playhead, soloSwitch, parameters, or Undo history."))),
                execution,
                this::prepareEvaluate,
                this::captureEvaluateSnapshot,
                this::computeEvaluate);

        final McpRegisteredTool traceTool = McpRegisteredTool.typedUiSnapshot(
                McpAnimationFrameSchemas.traceDefinition(),
                McpOperationEffect.READ,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.animation-timeline.read",
                        allReviewedVersions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "animation_frame_trace",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        allReviewedVersions,
                                        "Captures one immutable animation scene and model snapshot on the UI thread and traces ordered channel writes and override reasons off-thread without modifying live editor state or Undo history."))),
                execution,
                this::prepareTrace,
                this::captureTraceSnapshot,
                this::computeTrace);

        return McpToolCatalog.of(List.of(evaluateTool, traceTool));
    }

    // ---- Evaluate flow ----

    private McpRegisteredTool.PrepareResult<PreparedEvaluate> prepareEvaluate(final Map<String, Object> args) {
        try {
            final String sceneGuid = optionalText(args.get("sceneGuid"), "sceneGuid", 256);
            final List<Double> frames = parseFrames(args.get("frames"));
            final boolean shouldRender = !Boolean.FALSE.equals(args.get("render"));
            final boolean includeForm = !Boolean.FALSE.equals(args.get("includeFormAnimation"));
            final int width = args.containsKey("width")
                    ? McpRenderDomain.dimension(args.get("width"))
                    : McpRenderDomain.DEFAULT_DIMENSION;
            final int height = args.containsKey("height")
                    ? McpRenderDomain.dimension(args.get("height"))
                    : McpRenderDomain.DEFAULT_DIMENSION;
            final McpRenderGeometry.Crop crop = args.containsKey("crop")
                    ? McpRenderDomain.crop(args.get("crop"), width, height)
                    : new McpRenderGeometry.Crop(0, 0, width, height);
            if (shouldRender && (long) width * height * frames.size() > MAX_TOTAL_PIXELS) {
                throw new McpDomainSupport.Budget("Total pixel budget exceeded ("
                        + ((long) width * height * frames.size()) + " > " + MAX_TOTAL_PIXELS + ")");
            }
            final Set<String> onlyTracks = parseGuidSet(args.get("onlyTrackGuids"), "onlyTrackGuids");
            final Set<String> excludeTracks = parseGuidSet(args.get("excludeTrackGuids"), "excludeTrackGuids");
            final Object expectedState = args.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new PreparedEvaluate(
                    sceneGuid,
                    frames,
                    shouldRender,
                    includeForm,
                    width,
                    height,
                    crop,
                    new McpAnimationFrameEvaluator.TrackSelectionFilter(onlyTracks, excludeTracks),
                    expectedState));
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(failureEnvelope(failure));
        }
    }

    private CapturedEvaluate captureEvaluateSnapshot(final PreparedEvaluate prepared) {
        try {
            final CapturedBundle bundle = captureBundleOnUiThread(
                    prepared.sceneGuid(), prepared.expectedState(), prepared.includeFormAnimation(), prepared.render());
            return new CapturedEvaluate(prepared, bundle, null);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return new CapturedEvaluate(prepared, null, failure);
        }
    }

    private Map<String, Object> computeEvaluate(final CapturedEvaluate captured) {
        if (captured.error() != null) {
            if (captured.error() instanceof CancellationException cancelled) {
                throw cancelled;
            }
            return failureEnvelope(captured.error());
        }
        try {
            final McpRequestRegistry.Cancellation cancellation = McpRequestRegistry.currentCancellation();
            checkCancelled(cancellation);

            final PreparedEvaluate req = captured.prepared();
            final CapturedBundle bundle = captured.bundle();
            final McpAnimationSceneSnapshot.DocumentSnapshot animDoc = bundle.animationDocument();
            final McpAnimationSceneSnapshot.SceneSnapshot targetScene = animDoc.targetScene();
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnap = bundle.modelPoseSnapshot();
            final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiled =
                    (req.render() && poseSnap != null) ? McpSoftwarePoseEvaluator.compile(poseSnap) : null;

            final List<Double> frames = req.frames();
            final List<EvaluatedFrameOutput> results;
            if (frames.size() <= 1) {
                results = List.of(
                        evaluateSingleFrame(animDoc, bundle, poseSnap, compiled, req, frames.get(0), cancellation));
            } else {
                final List<CompletableFuture<EvaluatedFrameOutput>> futures = new ArrayList<>(frames.size());
                for (double frame : frames) {
                    futures.add(CompletableFuture.supplyAsync(
                            () -> evaluateSingleFrame(animDoc, bundle, poseSnap, compiled, req, frame, cancellation),
                            evalExecutor));
                }
                results = awaitAll(futures);
            }
            checkCancelled(cancellation);

            final List<Map<String, Object>> frameEntries = new ArrayList<>(results.size());
            final List<Map<String, Object>> imageBlocks = new ArrayList<>();
            final Set<String> aggregateDiagnostics = new LinkedHashSet<>(bundle.diagnostics());
            for (EvaluatedFrameOutput item : results) {
                aggregateDiagnostics.addAll(item.diagnostics());
                Integer imageIndex = null;
                if (item.pngBase64() != null) {
                    imageIndex = imageBlocks.size();
                    imageBlocks.add(Map.of("type", "image", "data", item.pngBase64(), "mimeType", "image/png"));
                }
                final Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("frame", item.frame());
                entry.put("poseHash", item.poseHash());
                entry.put("parameters", item.parameters());
                entry.put("partOpacities", item.partOpacities());
                entry.put("appliedFormOverrides", item.appliedFormOverrides());
                entry.put("width", item.width());
                entry.put("height", item.height());
                entry.put("mimeType", item.pngBase64() != null ? "image/png" : null);
                entry.put("byteLength", item.byteLength());
                entry.put("sha256", item.sha256());
                entry.put("imageIndex", imageIndex);
                entry.put("diagnostics", item.diagnostics());
                frameEntries.add(Collections.unmodifiableMap(entry));
            }

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", bundle.state());
            output.put("animationName", animDoc.animationName());
            output.put("sceneGuid", targetScene.guid());
            output.put("sceneName", targetScene.name());
            output.put("playheadFrame", targetScene.playheadFrame());
            output.put(
                    "renderer", req.render() ? McpSoftwarePoseEvaluator.RENDERER_ID : "software.animation_evaluator");
            output.put("filter", projectFilter(req.filter()));
            output.put("frames", List.copyOf(frameEntries));
            output.put("diagnostics", List.copyOf(aggregateDiagnostics));
            enforceMetadataBudget(output);
            return McpPoseGridDomain.envelope(output, imageBlocks);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    private EvaluatedFrameOutput evaluateSingleFrame(
            final McpAnimationSceneSnapshot.DocumentSnapshot animDoc,
            final CapturedBundle bundle,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnap,
            final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiled,
            final PreparedEvaluate req,
            final double frame,
            final McpRequestRegistry.Cancellation cancellation) {
        checkCancelled(cancellation);
        final McpAnimationFrameEvaluator.FrameEvaluation eval = McpAnimationFrameEvaluator.evaluateFrame(
                animDoc, frame, bundle.baselineParameters(), bundle.baselinePartOpacities(), req.filter());

        final String poseHash = computePoseHash(poseSnap, bundle.baselineParameters(), eval.parameters());
        final List<Map<String, Object>> paramOut = toParameterList(eval.parameters());
        final List<Map<String, Object>> partOut = toPartOpacityList(eval.partOpacities());
        final List<String> formOverrideIds = List.copyOf(eval.formOverrides().keySet());

        if (!req.render() || compiled == null) {
            return new EvaluatedFrameOutput(
                    frame,
                    poseHash,
                    paramOut,
                    partOut,
                    formOverrideIds,
                    null,
                    null,
                    null,
                    null,
                    null,
                    eval.diagnostics());
        }

        checkCancelled(cancellation);
        final BufferedImage rendered = McpSoftwarePoseEvaluator.renderPose(
                compiled, eval.parameters(), eval.toPoseOverrides(), req.width(), req.height(), req.crop());
        final byte[] png;
        try {
            checkCancelled(cancellation);
            png = encodePng(rendered);
        } finally {
            rendered.flush();
        }
        if (png.length > McpRenderDomain.MAX_PNG_BYTES) {
            throw new McpDomainSupport.Budget(
                    "PNG byte budget exceeded (" + png.length + " > " + McpRenderDomain.MAX_PNG_BYTES + ")");
        }
        return new EvaluatedFrameOutput(
                frame,
                poseHash,
                paramOut,
                partOut,
                formOverrideIds,
                req.crop().width(),
                req.crop().height(),
                png.length,
                McpDigests.sha256Hex(png),
                Base64.getEncoder().encodeToString(png),
                eval.diagnostics());
    }

    // ---- Trace flow ----

    private McpRegisteredTool.PrepareResult<PreparedTrace> prepareTrace(final Map<String, Object> args) {
        try {
            final String sceneGuid = optionalText(args.get("sceneGuid"), "sceneGuid", 256);
            final double frame = requireFiniteNumber(args.get("frame"), "frame");
            final String parameterId = optionalText(args.get("parameterId"), "parameterId", 4096);
            final String partId = optionalText(args.get("partId"), "partId", 4096);
            final boolean includeSkipped = !Boolean.FALSE.equals(args.get("includeSkipped"));
            final boolean includeForm = !Boolean.FALSE.equals(args.get("includeFormAnimation"));
            final Set<String> onlyTracks = parseGuidSet(args.get("onlyTrackGuids"), "onlyTrackGuids");
            final Set<String> excludeTracks = parseGuidSet(args.get("excludeTrackGuids"), "excludeTrackGuids");
            final Object expectedState = args.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new PreparedTrace(
                    sceneGuid,
                    frame,
                    parameterId,
                    partId,
                    includeSkipped,
                    includeForm,
                    new McpAnimationFrameEvaluator.TrackSelectionFilter(onlyTracks, excludeTracks),
                    expectedState));
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(failureEnvelope(failure));
        }
    }

    private CapturedTrace captureTraceSnapshot(final PreparedTrace prepared) {
        try {
            final CapturedBundle bundle = captureBundleOnUiThread(
                    prepared.sceneGuid(), prepared.expectedState(), prepared.includeFormAnimation(), false);
            return new CapturedTrace(prepared, bundle, null);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return new CapturedTrace(prepared, null, failure);
        }
    }

    private Map<String, Object> computeTrace(final CapturedTrace captured) {
        if (captured.error() != null) {
            if (captured.error() instanceof CancellationException cancelled) {
                throw cancelled;
            }
            return failureEnvelope(captured.error());
        }
        try {
            final McpRequestRegistry.Cancellation cancellation = McpRequestRegistry.currentCancellation();
            checkCancelled(cancellation);

            final PreparedTrace req = captured.prepared();
            final CapturedBundle bundle = captured.bundle();
            final McpAnimationSceneSnapshot.DocumentSnapshot animDoc = bundle.animationDocument();
            final McpAnimationSceneSnapshot.SceneSnapshot targetScene = animDoc.targetScene();

            final McpAnimationFrameEvaluator.FrameEvaluation eval = McpAnimationFrameEvaluator.evaluateFrame(
                    animDoc, req.frame(), bundle.baselineParameters(), bundle.baselinePartOpacities(), req.filter());

            final List<Map<String, Object>> filteredContributions = new ArrayList<>();
            for (McpAnimationFrameEvaluator.Contribution c : eval.contributions()) {
                if (!req.includeSkipped()
                        && !McpAnimationFrameEvaluator.REASON_APPLIED.equals(c.reason())
                        && !McpAnimationFrameEvaluator.REASON_OVERRIDDEN.equals(c.reason())
                        && !McpAnimationFrameEvaluator.REASON_UNSUPPORTED_DYNAMIC_EFFECT.equals(c.reason())
                        && !McpAnimationFrameEvaluator.REASON_APPROXIMATED.equals(c.reason())) {
                    continue;
                }
                if (req.parameterId() != null) {
                    final boolean matchesParam = McpAnimationFrameEvaluator.CHANNEL_PARAMETER.equals(c.channelKind())
                            && req.parameterId().equals(c.channelId());
                    final boolean isDynamicNotice =
                            McpAnimationFrameEvaluator.CHANNEL_DYNAMIC_EFFECT.equals(c.channelKind());
                    if (!matchesParam && !isDynamicNotice) {
                        continue;
                    }
                }
                if (req.partId() != null) {
                    final boolean matchesPart = McpAnimationFrameEvaluator.CHANNEL_PART_OPACITY.equals(c.channelKind())
                            && req.partId().equals(c.channelId());
                    if (!matchesPart) {
                        continue;
                    }
                }
                filteredContributions.add(c.toMap());
            }

            final Map<String, Float> finalParamsMap = new LinkedHashMap<>();
            if (req.parameterId() != null) {
                final Float val = eval.parameters().get(req.parameterId());
                if (val != null) {
                    finalParamsMap.put(req.parameterId(), val);
                }
            } else {
                finalParamsMap.putAll(eval.parameters());
            }

            final Map<String, Float> finalPartsMap = new LinkedHashMap<>();
            if (req.partId() != null) {
                final Float val = eval.partOpacities().get(req.partId());
                if (val != null) {
                    finalPartsMap.put(req.partId(), val);
                }
            } else {
                finalPartsMap.putAll(eval.partOpacities());
            }

            final Set<String> allDiagnostics = new LinkedHashSet<>(bundle.diagnostics());
            allDiagnostics.addAll(eval.diagnostics());

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", bundle.state());
            output.put("animationName", animDoc.animationName());
            output.put("sceneGuid", targetScene.guid());
            output.put("sceneName", targetScene.name());
            output.put("frame", req.frame());
            output.put("playheadFrame", targetScene.playheadFrame());
            output.put("filter", projectFilter(req.filter()));
            output.put("contributions", List.copyOf(filteredContributions));
            output.put("finalParameters", toParameterList(finalParamsMap));
            output.put("finalPartOpacities", toPartOpacityList(finalPartsMap));
            output.put("diagnostics", List.copyOf(allDiagnostics));
            checkCancelled(cancellation);
            enforceMetadataBudget(output);
            return McpPoseGridDomain.envelope(output, List.of());
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    // ---- UI-thread immutable snapshot capture ----

    private CapturedBundle captureBundleOnUiThread(
            final String sceneGuid,
            final Object expectedState,
            final boolean includeFormAnimation,
            final boolean captureFullPoseSnapshot) {
        final CubismModel activeModel = cubism.model().active();
        if (activeModel == null) {
            throw new NoSuchElementException("No active Cubism model document");
        }
        final List<AnimationDocument> documents = activeModel.animationDocuments();
        if (documents.isEmpty()) {
            throw new NoSuchElementException("No active animation document");
        }
        final AnimationDocument animDoc = documents.get(0);

        final McpRenderGeometry.RenderContextSource contextSource = animationAwareRenderContextSource(activeModel);
        final McpRenderGeometry.RenderContext before = contextSource.context();
        if (expectedState != null) {
            McpRenderDomain.requireExpected(expectedState, before.state());
        }
        final HistorySnapshot historyBefore = cubism.history().snapshot();
        if (historyBefore.availability() != HistorySnapshot.Availability.AVAILABLE) {
            throw new UnsupportedOperationException("History identity is unavailable; snapshot cannot be state-bound");
        }

        final McpAnimationSceneSnapshot.DocumentSnapshot animSnapshot =
                McpAnimationSceneSnapshot.capture(animDoc, sceneGuid, includeFormAnimation);

        final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot = captureFullPoseSnapshot
                ? McpSoftwarePoseEvaluator.captureSnapshot(cubism, contextSource, expectedState, Set.of())
                : null;

        final Map<String, Float> baselineParams = new LinkedHashMap<>();
        final Map<String, Float> baselineParts = new LinkedHashMap<>();
        if (poseSnapshot != null) {
            for (var entry : poseSnapshot.parametersById().entrySet()) {
                baselineParams.put(entry.getKey(), entry.getValue().baselineValue());
            }
            for (Part part : safeParts(activeModel)) {
                baselineParts.put(part.id().value(), clamp01(safeOpacity(part)));
            }
        } else {
            for (Parameter param : activeModel.parameters().all()) {
                final float val = param.getValue();
                if (Float.isFinite(val)) {
                    baselineParams.put(param.id().value(), val);
                }
            }
            for (Part part : safeParts(activeModel)) {
                baselineParts.put(part.id().value(), clamp01(safeOpacity(part)));
            }
        }

        // Verify state and history did not drift during UI-thread snapshot capture.
        final McpRenderGeometry.RenderContext after = contextSource.context();
        final HistorySnapshot historyAfter = cubism.history().snapshot();
        if (!before.state().equals(after.state())
                || historyBefore.generation() != historyAfter.generation()
                || historyBefore.revision() != historyAfter.revision()) {
            throw new McpDomainSupport.Stale("Document, history, or parameter state changed during snapshot capture");
        }

        final List<String> diagnostics = poseSnapshot != null ? poseSnapshot.diagnostics() : List.of();
        return new CapturedBundle(
                after.state(),
                animSnapshot,
                poseSnapshot,
                Collections.unmodifiableMap(baselineParams),
                Collections.unmodifiableMap(baselineParts),
                diagnostics);
    }

    private McpRenderGeometry.RenderContextSource animationAwareRenderContextSource(final CubismModel activeModel) {
        return () -> {
            if (cubism.activeModelDocument().isPresent() && cubism.activeModel().isPresent()) {
                return render.context();
            }
            final Optional<DocumentSnapshot> docOpt = cubism.activeDocument();
            final String documentId = docOpt.map(DocumentSnapshot::documentId)
                    .filter(s -> !s.isBlank())
                    .orElseGet(() -> activeModel.id().value());
            final String modelId = activeModel.id().value();
            if (modelId.isBlank()) {
                throw new McpDomainSupport.Stale("Active model identifier is blank");
            }
            final HistorySnapshot history = cubism.history().snapshot();
            if (history.availability() != HistorySnapshot.Availability.AVAILABLE) {
                throw new UnsupportedOperationException(
                        "History identity is unavailable; snapshot cannot be state-bound");
            }
            final List<Parameter> all = activeModel.parameters().all();
            if (all.size() > MAX_PARAMETERS) {
                throw new McpDomainSupport.Budget("Parameter metadata budget exceeded");
            }
            final List<Map<String, Object>> parameters = new ArrayList<>(all.size());
            final Set<String> seenIds = new HashSet<>(all.size());
            for (int index = 0; index < all.size(); index++) {
                final Parameter parameter = all.get(index);
                final String id = parameter.id().value();
                if (!seenIds.add(id)) {
                    throw new UnsupportedOperationException("Ambiguous parameter IDs: " + id);
                }
                final float value = parameter.getValue();
                if (!Float.isFinite(value)) {
                    throw new IllegalStateException("Non-finite live parameter value for " + id);
                }
                parameters.add(Map.of("ordinal", index, "id", id, "value", value));
            }
            final byte[] parameterBytes = Json.stringify(parameters).getBytes(StandardCharsets.UTF_8);
            if (parameterBytes.length > MAX_PARAMETER_BYTES) {
                throw new McpDomainSupport.Budget("Parameter metadata byte budget exceeded");
            }
            final Map<String, Object> binding = Map.of(
                    "documentId",
                    documentId,
                    "modelId",
                    modelId,
                    "historyGeneration",
                    history.generation(),
                    "historyRevision",
                    history.revision(),
                    "poseHash",
                    McpDigests.sha256Hex(parameterBytes));
            return new McpRenderGeometry.RenderContext(activeModel, binding, List.copyOf(parameters));
        };
    }

    // ---- Helpers ----

    private static void checkCancelled(final McpRequestRegistry.Cancellation cancellation) {
        if (cancellation != null && cancellation.cancelled()) {
            throw new CancellationException("MCP animation frame request was cancelled");
        }
    }

    private static void enforceMetadataBudget(final Map<String, Object> output) {
        final int serializedBytes = Json.stringify(output).getBytes(StandardCharsets.UTF_8).length;
        if (serializedBytes > McpPoseGridDomain.MAX_METADATA_BYTES) {
            throw new McpDomainSupport.Budget("Animation frame response metadata budget exceeded (" + serializedBytes
                    + " > " + McpPoseGridDomain.MAX_METADATA_BYTES + ")");
        }
    }

    private static List<EvaluatedFrameOutput> awaitAll(final List<CompletableFuture<EvaluatedFrameOutput>> futures) {
        try {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
            final List<EvaluatedFrameOutput> results = new ArrayList<>(futures.size());
            for (CompletableFuture<EvaluatedFrameOutput> future : futures) {
                results.add(future.join());
            }
            return results;
        } catch (CompletionException completion) {
            for (CompletableFuture<EvaluatedFrameOutput> future : futures) {
                future.cancel(true);
            }
            if (completion.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Offline animation frame evaluation failed", completion.getCause());
        } catch (CancellationException cancelled) {
            for (CompletableFuture<EvaluatedFrameOutput> future : futures) {
                future.cancel(true);
            }
            throw cancelled;
        }
    }

    private static String computePoseHash(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnap,
            final Map<String, Float> baselineParams,
            final Map<String, Float> evaluatedParams) {
        if (poseSnap != null) {
            final Map<String, Object> poseState = poseSnap.stateForPose(evaluatedParams);
            return String.valueOf(poseState.get("poseHash"));
        }
        final List<Map<String, Object>> rows = new ArrayList<>();
        final Set<String> allIds = new LinkedHashSet<>(baselineParams.keySet());
        allIds.addAll(evaluatedParams.keySet());
        int ordinal = 0;
        for (String id : allIds) {
            final float val = evaluatedParams.getOrDefault(id, baselineParams.getOrDefault(id, 0.0F));
            rows.add(Map.of("ordinal", ordinal++, "id", id, "value", val));
        }
        return McpDigests.sha256Hex(Json.stringify(rows).getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] encodePng(final BufferedImage image) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, "png", out)) {
                throw new IllegalStateException("PNG encoder unavailable");
            }
            return out.toByteArray();
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to encode rendered animation frame as PNG", failure);
        }
    }

    private static List<Part> safeParts(final CubismModel model) {
        try {
            return model.parts().all();
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    private static float safeOpacity(final Part part) {
        try {
            final float v = part.getOpacity();
            return Float.isFinite(v) ? v : 1.0F;
        } catch (RuntimeException unavailable) {
            return 1.0F;
        }
    }

    private static float clamp01(final float v) {
        return Math.max(0.0F, Math.min(1.0F, v));
    }

    private static Map<String, Double> toDoubleMap(final Map<String, Float> source) {
        final Map<String, Double> out = new LinkedHashMap<>(source.size());
        source.forEach((k, v) -> out.put(k, v.doubleValue()));
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> projectFilter(final McpAnimationFrameEvaluator.TrackSelectionFilter filter) {
        return Map.of(
                "onlyTrackGuids",
                List.copyOf(filter.onlyTrackGuids()),
                "excludeTrackGuids",
                List.copyOf(filter.excludeTrackGuids()));
    }

    private static List<Double> parseFrames(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > MAX_FRAMES) {
            throw new IllegalArgumentException(
                    "frames must be a non-empty array of at most " + MAX_FRAMES + " numbers");
        }
        final List<Double> out = new ArrayList<>(list.size());
        for (Object item : list) {
            out.add(requireFiniteNumber(item, "frames[]"));
        }
        return List.copyOf(out);
    }

    private static Set<String> parseGuidSet(final Object raw, final String field) {
        if (raw == null) {
            return Set.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_FILTER_ENTRIES) {
            throw new IllegalArgumentException(
                    field + " must be an array of at most " + MAX_FILTER_ENTRIES + " strings");
        }
        final Set<String> out = new LinkedHashSet<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String s) || s.isBlank() || s.length() > 512) {
                throw new IllegalArgumentException(field + " entries must be non-blank strings");
            }
            out.add(s);
        }
        return Collections.unmodifiableSet(out);
    }

    private static String optionalText(final Object raw, final String field, final int maxLen) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String s) || s.isBlank() || s.length() > maxLen) {
            throw new IllegalArgumentException(field + " must be a non-blank string up to " + maxLen + " chars");
        }
        return s;
    }

    private static double requireFiniteNumber(final Object raw, final String field) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        final double val = number.doubleValue();
        if (!Double.isFinite(val)) {
            throw new IllegalArgumentException(field + " must be finite");
        }
        return val;
    }

    private static Map<String, Object> failureEnvelope(final RuntimeException failure) {
        final String code;
        if (failure instanceof McpDomainSupport.Stale) {
            code = "STALE_STATE";
        } else if (failure instanceof McpDomainSupport.Budget) {
            code = "BUDGET_EXCEEDED";
        } else if (failure instanceof NoSuchElementException) {
            code = "NOT_FOUND";
        } else if (failure instanceof IllegalArgumentException) {
            code = "INVALID_ARGUMENT";
        } else if (failure instanceof UnsupportedOperationException) {
            code = "UNSUPPORTED";
        } else if (failure instanceof CancellationException) {
            code = "CANCELLED";
        } else {
            code = "INTERNAL_ERROR";
        }
        final String message =
                failure.getMessage() != null && !failure.getMessage().isBlank() ? failure.getMessage() : code;
        final Map<String, Object> error = Map.of("ok", false, "error", code, "message", message);
        final Map<String, Object> safe = McpJsonSupport.encodable(error);
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent",
                safe,
                "isError",
                true);
    }

    private record PreparedEvaluate(
            String sceneGuid,
            List<Double> frames,
            boolean render,
            boolean includeFormAnimation,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            McpAnimationFrameEvaluator.TrackSelectionFilter filter,
            Object expectedState) {}

    private record CapturedEvaluate(PreparedEvaluate prepared, CapturedBundle bundle, RuntimeException error) {}

    private record PreparedTrace(
            String sceneGuid,
            double frame,
            String parameterId,
            String partId,
            boolean includeSkipped,
            boolean includeFormAnimation,
            McpAnimationFrameEvaluator.TrackSelectionFilter filter,
            Object expectedState) {}

    private record CapturedTrace(PreparedTrace prepared, CapturedBundle bundle, RuntimeException error) {}

    private record CapturedBundle(
            Map<String, Object> state,
            McpAnimationSceneSnapshot.DocumentSnapshot animationDocument,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot modelPoseSnapshot,
            Map<String, Float> baselineParameters,
            Map<String, Float> baselinePartOpacities,
            List<String> diagnostics) {}

    private static List<Map<String, Object>> toParameterList(final Map<String, Float> values) {
        final List<Map<String, Object>> out = new ArrayList<>(values.size());
        for (Map.Entry<String, Float> entry : values.entrySet()) {
            final Float val = entry.getValue();
            if (val != null && Float.isFinite(val)) {
                out.add(Map.of("parameterId", entry.getKey(), "value", val.doubleValue()));
            }
        }
        return List.copyOf(out);
    }

    private static List<Map<String, Object>> toPartOpacityList(final Map<String, Float> values) {
        final List<Map<String, Object>> out = new ArrayList<>(values.size());
        for (Map.Entry<String, Float> entry : values.entrySet()) {
            final Float val = entry.getValue();
            if (val != null && Float.isFinite(val)) {
                out.add(Map.of("partId", entry.getKey(), "opacity", val.doubleValue()));
            }
        }
        return List.copyOf(out);
    }

    private record EvaluatedFrameOutput(
            double frame,
            String poseHash,
            List<Map<String, Object>> parameters,
            List<Map<String, Object>> partOpacities,
            List<String> appliedFormOverrides,
            Integer width,
            Integer height,
            Integer byteLength,
            String sha256,
            String pngBase64,
            List<String> diagnostics) {}
}

package dev.turboism.plugin.mcp.domain.visual;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpHead3dRenderer;
import dev.turboism.plugin.mcp.geometry.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Detached read-only pose inspection: captures one immutable model snapshot on the UI thread,
 * evaluates requested poses off-thread in software, and rasterizes frames without mutating live
 * parameters, opening authoring transactions, or adding Undo entries.
 */
public final class McpPoseGridDomain {
    /** Cross-package constant or field for scan. */
    public static final String SCAN = "turboism.render.pose_grid";
    /** Cross-package constant or field for status. */
    public static final String STATUS = "turboism.render.pose_grid.status";

    /** Constant or field for cancel. */
    public static final String CANCEL = "turboism.render.pose_grid.cancel";
    /** Constant or field for result. */
    public static final String RESULT = "turboism.render.pose_grid.result";
    /** Constant or field for max poses. */
    public static final int MAX_POSES = McpDomainConstants.MAX_POSE_FRAMES;
    /** Constant or field for max axes. */
    public static final int MAX_AXES = 24;
    /** Constant or field for release. */
    public static final String RELEASE = "turboism.render.pose_grid.release";
    /** Constant or field for max jobs. */
    public static final int MAX_JOBS = 64;
    /** Constant or field for max image jobs. */
    public static final int MAX_IMAGE_JOBS = 4;
    /** Constant or field for max total pixels. */
    public static final int MAX_TOTAL_PIXELS = 4_194_304;
    /** Constant or field for max metadata bytes. */
    public static final int MAX_METADATA_BYTES = 240 * 1024;
    /** Constant or field for max time budget ms. */
    public static final int MAX_TIME_BUDGET_MS = 120_000;

    private static final int DEFAULT_TIME_BUDGET_MS = 60_000;
    private static final String PIXEL_COORDINATES = "origin-top-left,x-right,y-down";
    private static final String FRAMING_FULL_MODEL = "full_model";
    private static final String FRAMING_ROI = "roi";
    private static final String FRAMING_TARGETS_UNION = "targets_union";
    private static final String FRAMING_TARGETS_FOLLOW = "targets_follow";
    private static final Set<String> FRAMING_MODES =
            Set.of(FRAMING_FULL_MODEL, FRAMING_ROI, FRAMING_TARGETS_UNION, FRAMING_TARGETS_FOLLOW);
    private static final PoseRenderer DEFAULT_POSE_RENDERER = McpSoftwarePoseEvaluator::renderPose;
    private static final int DEFAULT_MAX_WORKERS =
            Math.min(MAX_POSES, Math.max(1, Runtime.getRuntime().availableProcessors()));
    private static final int DEFAULT_QUEUE_CAPACITY = MAX_POSES * 4;
    private static final long WORKER_KEEP_ALIVE_SECONDS = 30L;
    private static final AtomicInteger WORKER_SEQUENCE = new AtomicInteger();
    private static final ExecutorService DEFAULT_POSE_EXECUTOR = createDefaultPoseExecutor();

    private static ExecutorService createDefaultPoseExecutor() {
        final ThreadPoolExecutor executor = new ThreadPoolExecutor(
                DEFAULT_MAX_WORKERS,
                DEFAULT_MAX_WORKERS,
                WORKER_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(DEFAULT_QUEUE_CAPACITY),
                runnable -> {
                    final Thread thread =
                            new Thread(runnable, "turboism-mcp-pose-worker-" + WORKER_SEQUENCE.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    /** PoseRenderer definition for pose renderer. */
    @FunctionalInterface
    public interface PoseRenderer {
        /**
         * Handles render.
         *
         * @param snapshot snapshot
         * @param poseValues pose values
         * @param width width
         * @param height height
         * @param crop crop
         * @return result of render
         */
        BufferedImage render(
                McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
                Map<String, Float> poseValues,
                int width,
                int height,
                McpRenderGeometry.Crop crop);
    }

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpRenderDomain render;
    private final LongSupplier clock;
    private final McpHead3dLibrary head3d;
    private final PoseRenderer poseRenderer;
    private final Consumer<McpJobEvent> jobObserver;
    private final ExecutorService poseExecutor;
    private final McpCaptureStore captureStore;
    private final LinkedHashMap<Key, Job> jobs = new LinkedHashMap<>();

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     */
    public McpPoseGridDomain(CubismFacade cubism, McpExecutionBridge execution, McpRenderDomain render) {
        this(
                cubism,
                execution,
                render,
                System::nanoTime,
                McpHead3dLibrary.presetsOnly(),
                DEFAULT_POSE_RENDERER,
                event -> {});
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param head3d the head3d
     */
    public McpPoseGridDomain(
            CubismFacade cubism, McpExecutionBridge execution, McpRenderDomain render, McpHead3dLibrary head3d) {
        this(cubism, execution, render, System::nanoTime, head3d, DEFAULT_POSE_RENDERER, event -> {});
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param head3d the head3d
     * @param jobObserver the job observer
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            McpHead3dLibrary head3d,
            Consumer<McpJobEvent> jobObserver) {
        this(cubism, execution, render, System::nanoTime, head3d, DEFAULT_POSE_RENDERER, jobObserver);
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance with a shared capture store.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param head3d the head3d
     * @param jobObserver the job observer
     * @param captureStore the session-scoped capture store
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            McpHead3dLibrary head3d,
            Consumer<McpJobEvent> jobObserver,
            McpCaptureStore captureStore) {
        this(
                cubism,
                execution,
                render,
                System::nanoTime,
                head3d,
                DEFAULT_POSE_RENDERER,
                jobObserver,
                DEFAULT_POSE_EXECUTOR,
                captureStore);
    }

    /**
     * Creates a new {@link McpPoseGridDomain} instance.
     *
     * @param cubism cubism
     * @param execution execution
     * @param render render
     * @param clock clock
     * @param head3d head3d
     * @param jobObserver job observer
     * @param poseExecutor pose executor
     * @param captureStore capture store
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d,
            Consumer<McpJobEvent> jobObserver,
            ExecutorService poseExecutor,
            McpCaptureStore captureStore) {
        this(cubism, execution, render, clock, head3d, DEFAULT_POSE_RENDERER, jobObserver, poseExecutor, captureStore);
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param clock the clock
     */
    public McpPoseGridDomain(
            CubismFacade cubism, McpExecutionBridge execution, McpRenderDomain render, LongSupplier clock) {
        this(cubism, execution, render, clock, McpHead3dLibrary.presetsOnly(), DEFAULT_POSE_RENDERER, event -> {});
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param clock the clock
     * @param head3d the head3d
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d) {
        this(cubism, execution, render, clock, head3d, DEFAULT_POSE_RENDERER, event -> {});
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param clock the clock
     * @param head3d the head3d
     * @param poseRenderer the pose renderer
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d,
            PoseRenderer poseRenderer) {
        this(cubism, execution, render, clock, head3d, poseRenderer, event -> {});
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param clock the clock
     * @param head3d the head3d
     * @param jobObserver the job observer
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d,
            Consumer<McpJobEvent> jobObserver) {
        this(cubism, execution, render, clock, head3d, DEFAULT_POSE_RENDERER, jobObserver);
    }

    /**
     * Creates a new {@link McpPoseGridDomain} instance.
     *
     * @param cubism cubism
     * @param execution execution
     * @param render render
     * @param clock clock
     * @param head3d head3d
     * @param poseExecutor pose executor
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d,
            ExecutorService poseExecutor) {
        this(cubism, execution, render, clock, head3d, DEFAULT_POSE_RENDERER, event -> {}, poseExecutor);
    }

    /**
     * Creates a new {@code McpPoseGridDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param render the render
     * @param clock the clock
     * @param head3d the head3d
     * @param poseRenderer the pose renderer
     * @param jobObserver the job observer
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d,
            PoseRenderer poseRenderer,
            Consumer<McpJobEvent> jobObserver) {
        this(cubism, execution, render, clock, head3d, poseRenderer, jobObserver, DEFAULT_POSE_EXECUTOR);
    }

    /**
     * Creates a new {@link McpPoseGridDomain} instance.
     *
     * @param cubism cubism
     * @param execution execution
     * @param render render
     * @param clock clock
     * @param head3d head3d
     * @param poseRenderer pose renderer
     * @param jobObserver job observer
     * @param poseExecutor pose executor
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d,
            PoseRenderer poseRenderer,
            Consumer<McpJobEvent> jobObserver,
            ExecutorService poseExecutor) {
        this(cubism, execution, render, clock, head3d, poseRenderer, jobObserver, poseExecutor, new McpCaptureStore());
    }

    /**
     * Creates a new {@link McpPoseGridDomain} instance.
     *
     * @param cubism cubism
     * @param execution execution
     * @param render render
     * @param clock clock
     * @param head3d head3d
     * @param poseRenderer pose renderer
     * @param jobObserver job observer
     * @param poseExecutor pose executor
     * @param captureStore capture store
     */
    public McpPoseGridDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpRenderDomain render,
            LongSupplier clock,
            McpHead3dLibrary head3d,
            PoseRenderer poseRenderer,
            Consumer<McpJobEvent> jobObserver,
            ExecutorService poseExecutor,
            McpCaptureStore captureStore) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
        this.render = Objects.requireNonNull(render);
        this.clock = Objects.requireNonNull(clock);
        this.head3d = Objects.requireNonNull(head3d);
        this.poseRenderer = Objects.requireNonNull(poseRenderer);
        this.jobObserver = Objects.requireNonNull(jobObserver);
        this.poseExecutor = Objects.requireNonNull(poseExecutor);
        this.captureStore = Objects.requireNonNull(captureStore);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        var scan = McpRegisteredTool.typedUiSnapshot(
                McpPoseGridSchemas.definition(SCAN),
                McpOperationEffect.READ,
                false,
                McpVersionSupport.exact(
                        "cubism.editor-model.render.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "pose_grid",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Captures one immutable model snapshot on the UI thread, evaluates requested poses off-thread in software, and rasterizes frames via McpMeshRasterizer without mutating live parameters or adding Undo entries."))),
                execution,
                args -> prepareScan(args, null),
                this::captureSnapshot,
                this::computeScan);
        var interpolation = McpRegisteredTool.typedUiSnapshot(
                McpInterpolationSchemas.definition(),
                McpOperationEffect.READ,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.render.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        McpInterpolationSchemas.OPERATION,
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Samples detached software-evaluated poses from one immutable UI-thread snapshot. Never mutates live parameters or creates Undo entries."))),
                execution,
                args -> prepareScan(args, new McpInterpolation()),
                this::captureSnapshot,
                captured -> {
                    var response = computeScan(captured);
                    return captured.prepared().inspection().finish(response);
                });
        return McpToolCatalog.of(List.of(scan, interpolation));
    }

    private McpRegisteredTool.PrepareResult<PreparedScan> prepareScan(
            Map<String, Object> args, McpInterpolation inspection) {
        String id = "";
        try {
            var required = Set.of("width", "height", "poses");
            var allowed = Set.of(
                    "operationId",
                    "expectedState",
                    "width",
                    "height",
                    "poses",
                    "timeBudgetMs",
                    "restorePolicy",
                    "crop",
                    "autoRelease",
                    "headReference",
                    "roi",
                    "paddingModel",
                    "artMeshIds",
                    "deformerIds",
                    "partIds",
                    "includeHidden",
                    "includeChildDeformers",
                    "includeChildParts",
                    "framingMode",
                    "overlays",
                    "retainCapture");
            if (inspection == null && (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet()))) {
                throw new IllegalArgumentException("Unexpected or missing pose_grid arguments");
            }
            id = args.containsKey("operationId") && args.get("operationId") != null
                    ? text(args.get("operationId"), 128)
                    : UUID.randomUUID().toString();
            final boolean autoRelease = !Boolean.FALSE.equals(args.get("autoRelease"));
            final FramingOptions framing =
                    inspection == null ? parseFraming(args, autoRelease) : FramingOptions.DEFAULT;
            final Object restorePolicy = args.get("restorePolicy");
            if (restorePolicy != null && !"always".equals(restorePolicy)) {
                throw new IllegalArgumentException("restorePolicy must be 'always'");
            }
            final int timeMs = args.containsKey("timeBudgetMs") && args.get("timeBudgetMs") != null
                    ? integer(args.get("timeBudgetMs"), 1, MAX_TIME_BUDGET_MS)
                    : DEFAULT_TIME_BUDGET_MS;
            final String signature = (inspection == null ? SCAN : McpInterpolationSchemas.TOOL) + canonicalJson(args);
            final String sessionId = McpRequestRegistry.currentSessionId();
            final Key key = new Key(sessionId, id);
            synchronized (jobs) {
                var previous = jobs.get(key);
                if (previous != null) {
                    Map<String, Object> replay = previous.signature.equals(signature)
                            ? previous.result()
                            : envelope(
                                    error(id, "OPERATION_ID_CONFLICT", "Identity belongs to a different scan request"),
                                    List.of());
                    return new McpRegisteredTool.PrepareResult.Complete<>(
                            inspection == null ? replay : inspection.finish(replay));
                }
            }
            return new McpRegisteredTool.PrepareResult.Ready<>(
                    new PreparedScan(args, id, signature, sessionId, key, autoRelease, timeMs, framing, inspection));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(preflightError(id, failure, inspection));
        }
    }

    private CapturedScan captureSnapshot(PreparedScan prepared) {
        try {
            var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(
                    cubism,
                    render,
                    prepared.args().get("expectedState"),
                    requestedBindingParameterIds(prepared),
                    prepared.framing().includeHidden());
            return new CapturedScan(prepared, snapshot, null);
        } catch (RuntimeException failure) {
            return new CapturedScan(prepared, null, failure);
        }
    }

    private static Set<String> requestedBindingParameterIds(final PreparedScan prepared) {
        if (prepared.inspection() == null) {
            return Set.of();
        }
        final Map<String, Object> args = prepared.args();
        final Set<String> ids = new LinkedHashSet<>(2);
        if (args.get(McpInterpolationSchemas.PARAM) instanceof String primary && !primary.isBlank()) {
            ids.add(primary);
        }
        if (args.get(McpInterpolationSchemas.SECOND) instanceof String secondary && !secondary.isBlank()) {
            ids.add(secondary);
        }
        return ids;
    }

    private Map<String, Object> computeScan(CapturedScan captured) {
        final PreparedScan prepared = captured.prepared();
        final String id = prepared.id();
        final McpInterpolation inspection = prepared.inspection();
        if (captured.snapshotError() != null) {
            return preflightError(id, captured.snapshotError(), null);
        }
        final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot = captured.snapshot();
        final Map<String, Object> args = prepared.args();
        final McpRequestRegistry.Cancellation cancellation = McpRequestRegistry.currentCancellation();
        Job job = null;
        boolean admitted = false;
        try {
            if (inspection != null) {
                inspection.prepare(args, snapshot);
            }
            final int width = inspection == null ? McpRenderDomain.dimension(args.get("width")) : inspection.width;
            final int height = inspection == null ? McpRenderDomain.dimension(args.get("height")) : inspection.height;
            final McpRenderGeometry.Crop crop = args.containsKey("crop")
                    ? McpRenderDomain.crop(args.get("crop"), width, height)
                    : new McpRenderGeometry.Crop(0, 0, width, height);
            final McpHead3dRenderer.Config headRefConfig =
                    parseHeadReference(args, prepared.sessionId(), snapshot.canvasWidth(), snapshot.canvasHeight());
            final List<Pose> poses = inspection == null ? parsePoses(args.get("poses")) : inspection.poses;
            if ((long) width * height * poses.size() > MAX_TOTAL_PIXELS) {
                throw new IllegalArgumentException("Total pixel budget exceeded ("
                        + ((long) width * height * poses.size()) + " > " + MAX_TOTAL_PIXELS + ")");
            }
            if (Json.stringify(snapshot.initialParameters()).getBytes(StandardCharsets.UTF_8).length > 128 * 1024) {
                throw new IllegalArgumentException("Baseline parameter metadata budget exceeded");
            }

            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> byId = snapshot.parametersById();
            final Map<String, Float> baseline = new LinkedHashMap<>();
            for (var entry : byId.entrySet()) {
                baseline.put(entry.getKey(), entry.getValue().baselineValue());
            }

            final Set<String> targets = new LinkedHashSet<>();
            poses.forEach(p -> targets.addAll(p.values().keySet()));
            if (targets.size() > MAX_AXES) {
                throw new IllegalArgumentException(
                        "Target axis budget exceeded (" + targets.size() + " > " + MAX_AXES + ")");
            }
            for (String target : targets) {
                var spec = byId.get(target);
                if (spec == null) {
                    throw new NoSuchElementException("Unknown parameter: " + target);
                }
                if (!Float.isFinite(spec.minimum())
                        || !Float.isFinite(spec.maximum())
                        || spec.minimum() > spec.maximum()
                        || spec.baselineValue() < spec.minimum()
                        || spec.baselineValue() > spec.maximum()) {
                    throw new UnsupportedOperationException(
                            "Baseline parameter value outside valid range for " + target);
                }
            }
            for (var pose : poses) {
                for (var value : pose.values().entrySet()) {
                    var spec = byId.get(value.getKey());
                    if (spec == null) {
                        throw new NoSuchElementException("Unknown parameter: " + value.getKey());
                    }
                    if (value.getValue() < spec.minimum() || value.getValue() > spec.maximum()) {
                        throw new IllegalArgumentException("Parameter "
                                + value.getKey()
                                + " value "
                                + value.getValue()
                                + " outside ["
                                + spec.minimum()
                                + ", "
                                + spec.maximum()
                                + "]");
                    }
                }
            }

            final FramingOptions framing = prepared.framing();
            final Set<String> targetArtMeshIds = framing.hasTargets()
                    ? snapshot.resolveTargetArtMeshIds(
                            framing.artMeshIds(),
                            framing.deformerIds(),
                            framing.partIds(),
                            framing.includeChildDeformers(),
                            framing.includeChildParts())
                    : Set.of();
            if (framing.hasTargets() && targetArtMeshIds.isEmpty()) {
                throw new IllegalArgumentException("Target selection matched no ArtMeshes");
            }

            job = new Job(
                    id,
                    prepared.signature(),
                    snapshot.state(),
                    snapshot.initialParameters(),
                    poses,
                    snapshot.diagnostics(),
                    framing.framingMode());
            if (Json.stringify(job.metadata("RUNNING", true, null, null, null)).getBytes(StandardCharsets.UTF_8).length
                    > 128 * 1024) {
                throw new IllegalArgumentException("Planned metadata budget exceeded");
            }
            synchronized (jobs) {
                while (jobs.size() >= MAX_JOBS) {
                    final Iterator<Map.Entry<Key, Job>> it = jobs.entrySet().iterator();
                    boolean evicted = false;
                    while (it.hasNext()) {
                        if (it.next().getValue().terminal) {
                            it.remove();
                            evicted = true;
                            break;
                        }
                    }
                    if (!evicted) break;
                }
                for (Job existing : jobs.values()) {
                    if (existing.terminal && !existing.imagesReleased) {
                        existing.release();
                    }
                }
                jobs.put(prepared.key(), job);
                admitted = true;
            }

            final Job running = job;
            final long start = clock.getAsLong();
            final int timeMs = prepared.timeMs();
            String outcome;
            try {
                final boolean referenceOnly = inspection == null
                        && headRefConfig != null
                        && McpHead3dRenderer.MODE_REFERENCE_ONLY.equals(headRefConfig.mode());
                final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot =
                        (!referenceOnly && poseRenderer == DEFAULT_POSE_RENDERER)
                                ? McpSoftwarePoseEvaluator.compile(snapshot)
                                : null;
                if (inspection != null) {
                    executeInterpolationBatch(
                            running,
                            cancellation,
                            start,
                            timeMs,
                            snapshot,
                            compiledSnapshot,
                            baseline,
                            poses,
                            0,
                            inspection.initialCount,
                            width,
                            height,
                            inspection);
                    if (poses.size() > inspection.initialCount) {
                        executeInterpolationBatch(
                                running,
                                cancellation,
                                start,
                                timeMs,
                                snapshot,
                                compiledSnapshot,
                                baseline,
                                poses,
                                inspection.initialCount,
                                poses.size(),
                                width,
                                height,
                                inspection);
                    }
                } else {
                    final RenderPlan renderPlan = buildRenderPlan(
                            snapshot, compiledSnapshot, baseline, poses, framing, targetArtMeshIds, referenceOnly);
                    executePoseGridBatch(
                            running,
                            prepared.sessionId(),
                            cancellation,
                            start,
                            timeMs,
                            snapshot,
                            compiledSnapshot,
                            baseline,
                            poses,
                            targets,
                            width,
                            height,
                            crop,
                            headRefConfig,
                            referenceOnly,
                            framing,
                            targetArtMeshIds,
                            renderPlan);
                }
                outcome = "COMPLETED";
                running.complete(outcome, true, null, null, null);
            } catch (RuntimeException failure) {
                running.failureCode = failure instanceof ScanFailed scan ? scan.code : "RENDER_FAILED";
                outcome = running.stopReason != null ? running.stopReason : "FAILED";
                running.complete(outcome, true, null, null, null);
            }
            emitJobEvent(new McpJobEvent(
                    prepared.sessionId(),
                    "render.pose_grid",
                    id,
                    outcome,
                    running.failureCode == null ? "" : running.failureCode,
                    outcome.equals("COMPLETED")));
            final Map<String, Object> response = running.result();
            if (prepared.autoRelease()) {
                running.release();
            }
            return response;
        } catch (RuntimeException failure) {
            if (admitted && job != null) {
                job.complete("FAILED", true, null, null, null);
                emitJobEvent(new McpJobEvent(
                        prepared.sessionId(),
                        "render.pose_grid",
                        id,
                        "FAILED",
                        job.failureCode == null ? "FAILED" : job.failureCode,
                        false));
                return job.result();
            }
            return preflightError(id, failure, null);
        }
    }

    private boolean shouldParallelize(boolean referenceOnly, int batchSize) {
        if (batchSize <= 1) {
            return false;
        }
        if (!referenceOnly && poseRenderer != DEFAULT_POSE_RENDERER) {
            return false;
        }
        return poseExecutor != DEFAULT_POSE_EXECUTOR || DEFAULT_MAX_WORKERS > 1;
    }

    private void executePoseGridBatch(
            Job running,
            String sessionId,
            McpRequestRegistry.Cancellation cancellation,
            long start,
            int timeMs,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            Map<String, Float> baseline,
            List<Pose> poses,
            Set<String> targets,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            McpHead3dRenderer.Config headRefConfig,
            boolean referenceOnly,
            FramingOptions framing,
            Set<String> targetArtMeshIds,
            RenderPlan renderPlan) {
        final int count = poses.size();
        if (!shouldParallelize(referenceOnly, count)) {
            for (int i = 0; i < count; i++) {
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
                running.currentPose = i;
                final Pose pose = poses.get(i);
                final Map<String, Float> desired = desiredPose(baseline, pose);
                running.phase = "RENDERING";
                final ComputedFrame computed = computePoseGridFrame(
                        snapshot,
                        compiledSnapshot,
                        renderPlan.preEvaluatedScene(i),
                        desired,
                        width,
                        height,
                        crop,
                        headRefConfig,
                        referenceOnly,
                        framing,
                        targetArtMeshIds,
                        renderPlan);
                final boolean retained = retainCapturedFrameIfRequested(sessionId, computed.retainedFrame());
                running.addFrame(
                        i,
                        pose,
                        withCaptureRetained(computed.frameMeta(), retained),
                        computed.frameImage(),
                        computed.desired(),
                        targets,
                        computed.headRefMetrics());
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
            }
            return;
        }

        running.boundary(cancellation, clock.getAsLong() - start, timeMs);
        running.phase = "RENDERING";
        final AtomicBoolean batchAborted = new AtomicBoolean();
        final List<Future<ComputedFrame>> futures = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            final int poseIndex = i;
            final Map<String, Float> desired = desiredPose(baseline, poses.get(i));
            futures.add(poseExecutor.submit(() -> {
                checkWorkerBudget(batchAborted, running, cancellation, start, timeMs);
                return computePoseGridFrame(
                        snapshot,
                        compiledSnapshot,
                        renderPlan.preEvaluatedScene(poseIndex),
                        desired,
                        width,
                        height,
                        crop,
                        headRefConfig,
                        referenceOnly,
                        framing,
                        targetArtMeshIds,
                        renderPlan);
            }));
        }

        final Registration cancelHook = McpRequestRegistry.onCancellation(() -> {
            running.cancel.set(true);
            batchAborted.set(true);
            cancelFutures(futures);
        });
        boolean completed = false;
        try {
            for (int i = 0; i < count; i++) {
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
                running.currentPose = i;
                final ComputedFrame computed = awaitFuture(futures.get(i), running, start, timeMs);
                final boolean retained = retainCapturedFrameIfRequested(sessionId, computed.retainedFrame());
                running.addFrame(
                        i,
                        poses.get(i),
                        withCaptureRetained(computed.frameMeta(), retained),
                        computed.frameImage(),
                        computed.desired(),
                        targets,
                        computed.headRefMetrics());
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
            }
            completed = true;
        } finally {
            cancelHook.close();
            if (!completed) {
                batchAborted.set(true);
                cancelFutures(futures);
            }
        }
    }

    private void executeInterpolationBatch(
            Job running,
            McpRequestRegistry.Cancellation cancellation,
            long start,
            int timeMs,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            Map<String, Float> baseline,
            List<Pose> poses,
            int fromIndex,
            int toIndex,
            int width,
            int height,
            McpInterpolation inspection) {
        final int batchSize = toIndex - fromIndex;
        if (batchSize <= 0) {
            return;
        }
        final McpRenderGeometry.Crop fullCrop = new McpRenderGeometry.Crop(0, 0, width, height);
        if (!shouldParallelize(false, batchSize)) {
            for (int i = fromIndex; i < toIndex; i++) {
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
                running.currentPose = i;
                final Map<String, Float> desired = desiredPose(baseline, poses.get(i));
                running.phase = "RENDERING";
                final BufferedImage rendered =
                        renderPoseSafely(snapshot, compiledSnapshot, desired, width, height, fullCrop);
                inspection.recordImage(rendered);
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
            }
            return;
        }

        running.boundary(cancellation, clock.getAsLong() - start, timeMs);
        running.phase = "RENDERING";
        final List<Pose> batchPoses = List.copyOf(poses.subList(fromIndex, toIndex));
        final AtomicBoolean batchAborted = new AtomicBoolean();
        final List<AtomicReference<BufferedImage>> slots = new ArrayList<>(batchSize);
        final List<Future<BufferedImage>> futures = new ArrayList<>(batchSize);
        for (int k = 0; k < batchSize; k++) {
            final Map<String, Float> desired = desiredPose(baseline, batchPoses.get(k));
            final AtomicReference<BufferedImage> slot = new AtomicReference<>();
            slots.add(slot);
            futures.add(poseExecutor.submit(() -> {
                checkWorkerBudget(batchAborted, running, cancellation, start, timeMs);
                final BufferedImage rendered =
                        renderPoseSafely(snapshot, compiledSnapshot, desired, width, height, fullCrop);
                slot.set(rendered);
                if (batchAborted.get()) {
                    final BufferedImage leftover = slot.getAndSet(null);
                    if (leftover != null) {
                        leftover.flush();
                    }
                    throw new ScanFailed("CANCELLED");
                }
                return rendered;
            }));
        }

        final Registration cancelHook = McpRequestRegistry.onCancellation(() -> {
            running.cancel.set(true);
            batchAborted.set(true);
            cancelFutures(futures);
            flushSlots(slots);
        });
        boolean completed = false;
        try {
            for (int k = 0; k < batchSize; k++) {
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
                running.currentPose = fromIndex + k;
                final BufferedImage awaited = awaitFuture(futures.get(k), running, start, timeMs);
                final BufferedImage rendered = slots.get(k).getAndSet(null);
                if (rendered == null) {
                    if (awaited != null) {
                        awaited.flush();
                    }
                    running.cancel.set(true);
                    running.stopReason = "CANCELLED";
                    throw new ScanFailed("CANCELLED");
                }
                inspection.recordImage(rendered);
                running.boundary(cancellation, clock.getAsLong() - start, timeMs);
            }
            completed = true;
        } finally {
            cancelHook.close();
            if (!completed) {
                batchAborted.set(true);
                cancelFutures(futures);
                flushSlots(slots);
            }
        }
    }

    private ComputedFrame computePoseGridFrame(
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            McpSoftwarePoseEvaluator.EvaluatedScene preEvaluatedScene,
            Map<String, Float> desired,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            McpHead3dRenderer.Config headRefConfig,
            boolean referenceOnly,
            FramingOptions framing,
            Set<String> targetArtMeshIds,
            RenderPlan renderPlan) {
        final McpMeshRasterizer.InspectOverlays overlays = framing.overlays();
        final boolean hasVisualOverlays = hasVisualOverlays(overlays);
        final BufferedImage finalImage;
        final int[] cleanPixels;
        final McpMeshRasterizer.ViewTransform transform;
        if (referenceOnly) {
            final McpMeshRasterizer.ModelRoi frameRoi = renderPlan.sharedRoi() != null
                    ? renderPlan.sharedRoi()
                    : padRoi(snapshot.viewportRoi(), framing.paddingModel());
            transform = computeViewportTransform(frameRoi, width, height, crop);
            finalImage = renderReferenceOnlySafely(headRefConfig, width, height, crop, desired);
            cleanPixels = framing.retainCapture() ? McpMeshRasterizer.copyImageArgb(finalImage) : null;
        } else if (compiledSnapshot != null) {
            final McpSoftwarePoseEvaluator.EvaluatedScene scene =
                    preEvaluatedScene != null ? preEvaluatedScene : evaluateSceneSafely(compiledSnapshot, desired);
            final McpMeshRasterizer.ModelRoi frameRoi =
                    resolveFrameRoi(snapshot, scene, framing, targetArtMeshIds, renderPlan);
            final BufferedImage poseImage;
            if (hasVisualOverlays) {
                transform = computeViewportTransform(frameRoi, width, height, crop);
                final McpMeshRasterizer.InspectResult inspectResult = renderPoseWithOverlaysSafely(
                        scene,
                        transform,
                        overlays,
                        renderPlan.baselinePositionsByDrawableId(),
                        renderPlan.partIdByDrawableId(),
                        targetArtMeshIds,
                        renderPlan.targetDeformerScope(),
                        framing.includeHidden());
                poseImage = inspectResult.image();
                cleanPixels = inspectResult.cleanPixels();
            } else {
                final McpSoftwarePoseEvaluator.RenderedPose renderedPose =
                        renderEvaluatedSceneSafely(scene, frameRoi, width, height, crop, framing.includeHidden());
                poseImage = renderedPose.image();
                cleanPixels = renderedPose.cleanPixels();
                transform = renderedPose.transform();
            }
            finalImage = headRefConfig != null
                    ? compositeHeadRefSafely(poseImage, headRefConfig, width, height, crop, desired)
                    : poseImage;
        } else {
            final McpMeshRasterizer.ModelRoi frameRoi = renderPlan.sharedRoi() != null
                    ? renderPlan.sharedRoi()
                    : padRoi(snapshot.viewportRoi(), framing.paddingModel());
            transform = computeViewportTransform(frameRoi, width, height, crop);
            final BufferedImage rendered = renderPoseSafely(snapshot, null, desired, width, height, crop);
            cleanPixels = framing.retainCapture() ? McpMeshRasterizer.copyImageArgb(rendered) : null;
            finalImage = headRefConfig != null
                    ? compositeHeadRefSafely(rendered, headRefConfig, width, height, crop, desired)
                    : rendered;
        }
        final byte[] pngBytes = encodePosePng(finalImage);
        final int outWidth = headRefConfig != null && McpHead3dRenderer.MODE_SIDE_BY_SIDE.equals(headRefConfig.mode())
                ? crop.width() * 2
                : crop.width();
        final int outHeight = crop.height();
        final Map<String, Object> headRefMetrics =
                headRefConfig != null ? McpHead3dRenderer.poseMetrics(headRefConfig, desired) : null;
        final String captureId = UUID.randomUUID().toString();
        final String capturedAt = Instant.now().toString();
        final Map<String, Object> frameState = snapshot.stateForPose(desired);
        final Map<String, Object> frameMeta = buildFrameCaptureMeta(
                captureId,
                capturedAt,
                frameState,
                outWidth,
                outHeight,
                width,
                height,
                crop,
                transform,
                pngBytes,
                framing.retainCapture());
        final McpCaptureStore.StoredCapture retainedFrame = framing.retainCapture() && cleanPixels != null
                ? McpCaptureStore.ofCleanArgb(
                        captureId,
                        capturedAt,
                        SCAN,
                        frameState,
                        crop.width(),
                        crop.height(),
                        PIXEL_COORDINATES,
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        transform,
                        hasVisualOverlays || (headRefConfig != null && !referenceOnly),
                        cleanPixels)
                : null;
        final Map<String, Object> frameImage = Map.of(
                "type",
                "image",
                "mimeType",
                "image/png",
                "data",
                Base64.getEncoder().encodeToString(pngBytes));
        return new ComputedFrame(desired, frameMeta, frameImage, headRefMetrics, retainedFrame);
    }

    private boolean retainCapturedFrameIfRequested(
            final String sessionId, final McpCaptureStore.StoredCapture retainedFrame) {
        return retainedFrame != null && captureStore.put(sessionId, retainedFrame);
    }

    private static Map<String, Object> withCaptureRetained(
            final Map<String, Object> frameMeta, final boolean retained) {
        if (Objects.equals(frameMeta.get("captureRetained"), retained)) {
            return frameMeta;
        }
        final Map<String, Object> copy = new LinkedHashMap<>(frameMeta);
        copy.put("captureRetained", retained);
        return Collections.unmodifiableMap(copy);
    }

    private static McpMeshRasterizer.ViewTransform computeViewportTransform(
            final McpMeshRasterizer.ModelRoi roi,
            final int width,
            final int height,
            final McpRenderGeometry.Crop crop) {
        return McpMeshRasterizer.computeViewportTransform(
                width, height, crop, roi.minX(), roi.minY(), roi.maxX() - roi.minX(), roi.maxY() - roi.minY());
    }

    private static boolean hasVisualOverlays(final McpMeshRasterizer.InspectOverlays overlays) {
        return overlays != null
                && (overlays.wireframe()
                        || overlays.strain()
                        || overlays.deformers()
                        || overlays.bounds()
                        || overlays.isolate()
                        || overlays.dimBackground()
                        || overlays.targetOnly());
    }

    private static McpMeshRasterizer.ModelRoi padRoi(final McpMeshRasterizer.ModelRoi roi, final double paddingModel) {
        if (paddingModel <= 0.0) {
            return roi;
        }
        return new McpMeshRasterizer.ModelRoi(
                roi.minX() - paddingModel,
                roi.minY() - paddingModel,
                roi.maxX() + paddingModel,
                roi.maxY() + paddingModel);
    }

    private static RenderPlan buildRenderPlan(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            final Map<String, Float> baseline,
            final List<Pose> poses,
            final FramingOptions framing,
            final Set<String> targetArtMeshIds,
            final boolean referenceOnly) {
        final Map<String, float[]> baselinePositions =
                hasVisualOverlays(framing.overlays()) && framing.overlays().strain()
                        ? snapshot.baselinePositionsByDrawableId()
                        : Map.of();
        final Map<String, String> partIdByDrawable =
                hasVisualOverlays(framing.overlays()) ? snapshot.partIdByDrawableId() : Map.of();
        final Set<String> targetDeformerScope = !framing.deformerIds().isEmpty()
                ? snapshot.resolveTargetDeformerScope(framing.deformerIds(), framing.includeChildDeformers())
                : Set.of();
        if (FRAMING_ROI.equals(framing.framingMode())) {
            return new RenderPlan(
                    padRoi(framing.roi(), framing.paddingModel()),
                    List.of(),
                    baselinePositions,
                    partIdByDrawable,
                    targetDeformerScope);
        }
        if (FRAMING_FULL_MODEL.equals(framing.framingMode()) || referenceOnly || compiledSnapshot == null) {
            return new RenderPlan(
                    padRoi(snapshot.viewportRoi(), framing.paddingModel()),
                    List.of(),
                    baselinePositions,
                    partIdByDrawable,
                    targetDeformerScope);
        }
        if (FRAMING_TARGETS_UNION.equals(framing.framingMode())) {
            final List<McpSoftwarePoseEvaluator.EvaluatedScene> evaluated = new ArrayList<>(poses.size());
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (Pose pose : poses) {
                final McpSoftwarePoseEvaluator.EvaluatedScene scene =
                        evaluateSceneSafely(compiledSnapshot, desiredPose(baseline, pose));
                evaluated.add(scene);
                final McpMeshRasterizer.ModelRoi bounds =
                        McpMeshRasterizer.computeModelBounds(scene.meshes(), targetArtMeshIds);
                if (bounds != null) {
                    minX = Math.min(minX, bounds.minX());
                    minY = Math.min(minY, bounds.minY());
                    maxX = Math.max(maxX, bounds.maxX());
                    maxY = Math.max(maxY, bounds.maxY());
                }
            }
            final McpMeshRasterizer.ModelRoi unionRoi = Double.isFinite(minX)
                    ? padRoi(new McpMeshRasterizer.ModelRoi(minX, minY, maxX, maxY), framing.paddingModel())
                    : padRoi(snapshot.viewportRoi(), framing.paddingModel());
            return new RenderPlan(
                    unionRoi, List.copyOf(evaluated), baselinePositions, partIdByDrawable, targetDeformerScope);
        }
        // targets_follow computes ROI per pose
        return new RenderPlan(null, List.of(), baselinePositions, partIdByDrawable, targetDeformerScope);
    }

    private static McpMeshRasterizer.ModelRoi resolveFrameRoi(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            final McpSoftwarePoseEvaluator.EvaluatedScene scene,
            final FramingOptions framing,
            final Set<String> targetArtMeshIds,
            final RenderPlan renderPlan) {
        if (renderPlan.sharedRoi() != null) {
            return renderPlan.sharedRoi();
        }
        final McpMeshRasterizer.ModelRoi bounds =
                McpMeshRasterizer.computeModelBounds(scene.meshes(), targetArtMeshIds);
        return bounds != null
                ? padRoi(bounds, framing.paddingModel())
                : padRoi(snapshot.viewportRoi(), framing.paddingModel());
    }

    private static McpSoftwarePoseEvaluator.EvaluatedScene evaluateSceneSafely(
            final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot, final Map<String, Float> desired) {
        try {
            return McpSoftwarePoseEvaluator.evaluateScene(compiledSnapshot, desired);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private static McpSoftwarePoseEvaluator.RenderedPose renderEvaluatedSceneSafely(
            final McpSoftwarePoseEvaluator.EvaluatedScene scene,
            final McpMeshRasterizer.ModelRoi roi,
            final int width,
            final int height,
            final McpRenderGeometry.Crop crop,
            final boolean includeHidden) {
        try {
            return McpSoftwarePoseEvaluator.renderEvaluatedScene(scene, roi, width, height, crop, includeHidden);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private static McpMeshRasterizer.InspectResult renderPoseWithOverlaysSafely(
            final McpSoftwarePoseEvaluator.EvaluatedScene scene,
            final McpMeshRasterizer.ViewTransform transform,
            final McpMeshRasterizer.InspectOverlays overlays,
            final Map<String, float[]> baselinePositionsByDrawableId,
            final Map<String, String> partIdByDrawableId,
            final Set<String> targetArtMeshIds,
            final Set<String> targetDeformerScope,
            final boolean includeHidden) {
        try {
            final List<McpMeshRasterizer.InspectMesh> inspectMeshes =
                    new ArrayList<>(scene.meshes().size());
            final Map<String, McpMeshRasterizer.RenderMesh> extraMaskMeshes = new LinkedHashMap<>();
            for (McpMeshRasterizer.RenderMesh mesh : scene.meshes()) {
                if (!includeHidden && !mesh.visibleInHierarchy()) {
                    extraMaskMeshes.putIfAbsent(mesh.id(), mesh);
                    continue;
                }
                inspectMeshes.add(new McpMeshRasterizer.InspectMesh(
                        mesh,
                        partIdByDrawableId.get(mesh.id()),
                        baselinePositionsByDrawableId.get(mesh.id()),
                        targetArtMeshIds.contains(mesh.id())));
            }
            final List<McpMeshRasterizer.RenderArtPath> inspectArtPaths;
            if (includeHidden && !scene.artPaths().isEmpty()) {
                final List<McpMeshRasterizer.RenderArtPath> adjusted =
                        new ArrayList<>(scene.artPaths().size());
                for (McpMeshRasterizer.RenderArtPath path : scene.artPaths()) {
                    if (path.visibleInHierarchy()) {
                        adjusted.add(path);
                    } else {
                        adjusted.add(new McpMeshRasterizer.RenderArtPath(
                                path.id(),
                                path.name(),
                                path.parentDeformerId(),
                                path.drawOrder(),
                                path.stableOrder(),
                                path.opacity(),
                                true,
                                path.closed(),
                                path.curveType(),
                                path.points(),
                                path.blendMode(),
                                path.multiplyColor(),
                                path.screenColor(),
                                path.maskIds(),
                                path.invertedMask()));
                    }
                }
                inspectArtPaths = adjusted;
            } else {
                inspectArtPaths = scene.artPaths();
            }
            final List<McpMeshRasterizer.DeformerOverlayNode> deformerNodes;
            if (overlays.deformers() && !scene.deformers().isEmpty()) {
                if (targetDeformerScope.isEmpty()) {
                    deformerNodes = scene.deformers();
                } else {
                    final List<McpMeshRasterizer.DeformerOverlayNode> tagged =
                            new ArrayList<>(scene.deformers().size());
                    for (McpMeshRasterizer.DeformerOverlayNode node : scene.deformers()) {
                        final boolean isTarget = targetDeformerScope.contains(node.id());
                        tagged.add(
                                isTarget == node.isTarget()
                                        ? node
                                        : new McpMeshRasterizer.DeformerOverlayNode(
                                                node.id(),
                                                node.name(),
                                                node.kind(),
                                                node.parentDeformerId(),
                                                node.chainRootId(),
                                                node.rows(),
                                                node.columns(),
                                                node.controlPoints(),
                                                node.originX(),
                                                node.originY(),
                                                node.angle(),
                                                node.scale(),
                                                isTarget));
                    }
                    deformerNodes = tagged;
                }
            } else {
                deformerNodes = List.of();
            }
            return McpMeshRasterizer.rasterizeInspectWithTransform(
                    inspectMeshes, inspectArtPaths, extraMaskMeshes, deformerNodes, transform, overlays, null);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private static FramingOptions parseFraming(final Map<String, Object> args, final boolean autoRelease) {
        final McpMeshRasterizer.ModelRoi roi = args.containsKey("roi") && args.get("roi") != null
                ? McpVisualInspectDomain.parseRoi(args.get("roi"))
                : null;
        final double paddingModel = McpToolArgParsers.optionalNonNegativeDouble(args, "paddingModel", 0.0);
        final List<String> artMeshIds = McpVisualInspectDomain.optionalIdList(
                args, "artMeshIds", McpVisualInspectSchemas.MAX_TARGET_ART_MESHES);
        final List<String> deformerIds = McpVisualInspectDomain.optionalIdList(
                args, "deformerIds", McpVisualInspectSchemas.MAX_TARGET_DEFORMERS);
        final List<String> partIds =
                McpVisualInspectDomain.optionalIdList(args, "partIds", McpVisualInspectSchemas.MAX_TARGET_PARTS);
        final boolean includeHidden = McpToolArgParsers.optionalBoolean(args, "includeHidden", false);
        final boolean includeChildDeformers = McpToolArgParsers.optionalBoolean(args, "includeChildDeformers", true);
        final boolean includeChildParts = McpToolArgParsers.optionalBoolean(args, "includeChildParts", true);
        final boolean hasTargets = !artMeshIds.isEmpty() || !deformerIds.isEmpty() || !partIds.isEmpty();
        final String framingMode;
        if (args.containsKey("framingMode") && args.get("framingMode") != null) {
            framingMode = text(args.get("framingMode"), 32);
            if (!FRAMING_MODES.contains(framingMode)) {
                throw new IllegalArgumentException(
                        "framingMode must be one of full_model, roi, targets_union, targets_follow");
            }
            if (FRAMING_ROI.equals(framingMode) && roi == null) {
                throw new IllegalArgumentException("framingMode 'roi' requires roi");
            }
            if (FRAMING_FULL_MODEL.equals(framingMode) && roi != null) {
                throw new IllegalArgumentException("roi cannot be specified when framingMode is 'full_model'");
            }
            if ((FRAMING_TARGETS_UNION.equals(framingMode) || FRAMING_TARGETS_FOLLOW.equals(framingMode))
                    && !hasTargets) {
                throw new IllegalArgumentException(
                        "framingMode '" + framingMode + "' requires artMeshIds, deformerIds, or partIds");
            }
        } else {
            framingMode = roi != null ? FRAMING_ROI : (hasTargets ? FRAMING_TARGETS_UNION : FRAMING_FULL_MODEL);
        }
        final McpMeshRasterizer.InspectOverlays overlays = McpVisualInspectDomain.parseOverlays(args.get("overlays"));
        final boolean retainCapture = McpToolArgParsers.optionalBoolean(args, "retainCapture", false) || !autoRelease;
        return new FramingOptions(
                roi,
                paddingModel,
                artMeshIds,
                deformerIds,
                partIds,
                includeHidden,
                includeChildDeformers,
                includeChildParts,
                framingMode,
                overlays,
                retainCapture);
    }

    private static Map<String, Float> desiredPose(Map<String, Float> baseline, Pose pose) {
        final Map<String, Float> desired = new LinkedHashMap<>(baseline);
        desired.putAll(pose.values());
        return desired;
    }

    private void checkWorkerBudget(
            AtomicBoolean batchAborted,
            Job running,
            McpRequestRegistry.Cancellation cancellation,
            long start,
            int timeMs) {
        if (batchAborted.get() || running.cancel.get() || cancellation.cancelled()) {
            throw new ScanFailed("CANCELLED");
        }
        if (clock.getAsLong() - start >= timeMs * 1_000_000L) {
            throw new ScanFailed("TIME_BUDGET_EXCEEDED");
        }
    }

    private <T> T awaitFuture(Future<T> future, Job running, long start, int timeMs) {
        final long remainingNanos = timeMs * 1_000_000L - (clock.getAsLong() - start);
        if (remainingNanos <= 0L) {
            running.stopReason = "TIME_BUDGET_EXCEEDED";
            throw new ScanFailed("TIME_BUDGET_EXCEEDED");
        }
        try {
            return future.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException timeout) {
            running.stopReason = "TIME_BUDGET_EXCEEDED";
            throw new ScanFailed("TIME_BUDGET_EXCEEDED");
        } catch (CancellationException cancelled) {
            running.cancel.set(true);
            running.stopReason = "CANCELLED";
            throw new ScanFailed("CANCELLED");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            running.cancel.set(true);
            running.stopReason = "CANCELLED";
            throw new ScanFailed("CANCELLED");
        } catch (ExecutionException failed) {
            final Throwable cause = failed.getCause();
            if (cause instanceof ScanFailed scan) {
                if ("CANCELLED".equals(scan.code)) {
                    running.cancel.set(true);
                    running.stopReason = "CANCELLED";
                } else if ("TIME_BUDGET_EXCEEDED".equals(scan.code)) {
                    running.stopReason = "TIME_BUDGET_EXCEEDED";
                }
                throw scan;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private static void cancelFutures(List<? extends Future<?>> futures) {
        for (Future<?> future : futures) {
            future.cancel(true);
        }
    }

    private static void flushSlots(List<AtomicReference<BufferedImage>> slots) {
        for (AtomicReference<BufferedImage> slot : slots) {
            final BufferedImage leftover = slot.getAndSet(null);
            if (leftover != null) {
                leftover.flush();
            }
        }
    }

    private static BufferedImage renderReferenceOnlySafely(
            McpHead3dRenderer.Config headRefConfig,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            Map<String, Float> desired) {
        try {
            return McpHead3dRenderer.renderReferenceOnly(headRefConfig, width, height, crop, desired);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private static BufferedImage compositeHeadRefSafely(
            BufferedImage rendered,
            McpHead3dRenderer.Config headRefConfig,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            Map<String, Float> desired) {
        try {
            return McpHead3dRenderer.compositePoseImage(rendered, headRefConfig, width, height, crop, desired);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private record ComputedFrame(
            Map<String, Float> desired,
            Map<String, Object> frameMeta,
            Map<String, Object> frameImage,
            Map<String, Object> headRefMetrics,
            McpCaptureStore.StoredCapture retainedFrame) {}

    private BufferedImage renderPoseSafely(
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            Map<String, Float> desired,
            int width,
            int height,
            McpRenderGeometry.Crop crop) {
        try {
            final BufferedImage rendered = compiledSnapshot != null
                    ? McpSoftwarePoseEvaluator.renderPose(compiledSnapshot, desired, width, height, crop)
                    : poseRenderer.render(snapshot, desired, width, height, crop);
            if (rendered == null) {
                throw new ScanFailed("RENDER_FAILED");
            }
            return rendered;
        } catch (ScanFailed failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private static byte[] encodePosePng(BufferedImage image) {
        try {
            return McpMeshRasterizer.encodePng(image, McpRenderDomain.MAX_PNG_BYTES);
        } catch (IllegalStateException budget) {
            throw new ScanFailed("IMAGE_BUDGET_EXCEEDED");
        } catch (IOException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private static Map<String, Object> buildFrameCaptureMeta(
            String captureId,
            String capturedAt,
            Map<String, Object> frameState,
            int outWidth,
            int outHeight,
            int renderWidth,
            int renderHeight,
            McpRenderGeometry.Crop crop,
            McpMeshRasterizer.ViewTransform transform,
            byte[] pngBytes,
            boolean captureRetained) {
        final Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("captureId", captureId);
        meta.put("capturedAt", capturedAt);
        meta.put("state", frameState);
        meta.put("width", outWidth);
        meta.put("height", outHeight);
        meta.put("renderWidth", renderWidth);
        meta.put("renderHeight", renderHeight);
        meta.put("crop", crop.metadata());
        meta.put("pixelCoordinates", PIXEL_COORDINATES);
        meta.put("modelToPixelTransform", transform.toMap());
        meta.put("sha256", McpDigests.sha256Hex(pngBytes));
        meta.put("byteLength", pngBytes.length);
        meta.put("captureRetained", captureRetained);
        return Collections.unmodifiableMap(meta);
    }

    private Map<String, Object> preflightError(String id, RuntimeException failure, McpInterpolation inspection) {
        String code = failure instanceof SecurityException
                        || failure instanceof dev.turboism.sdk.permission.CubismPermissionException
                ? "PERMISSION_DENIED"
                : failure instanceof UnsupportedOperationException
                        ? "UNAVAILABLE"
                        : failure instanceof NoSuchElementException
                                ? "NOT_FOUND"
                                : failure instanceof IllegalArgumentException
                                        ? "INVALID_ARGUMENT"
                                        : "STALE_OR_UNAVAILABLE";
        final String detail =
                failure.getMessage() == null || failure.getMessage().isBlank()
                        ? "Scan preflight rejected"
                        : "Scan preflight rejected: " + failure.getMessage();
        final Map<String, Object> raw = envelope(error(id, code, detail), List.of());
        return inspection == null ? raw : inspection.finish(raw);
    }

    private McpHead3dRenderer.Config parseHeadReference(
            final Map<String, Object> args, final String sessionId, final double canvasW, final double canvasH) {
        if (!args.containsKey("headReference") || args.get("headReference") == null) {
            return null;
        }
        if (!(args.get("headReference") instanceof Map<?, ?> rawRef)) {
            throw new IllegalArgumentException("headReference must be an object");
        }
        return McpHead3dRenderer.parseConfig(rawRef, sessionId, head3d, canvasW, canvasH);
    }

    /**
     * Releases every scan identity a closed or expired session owns.
     *
     * @param session the session
     */
    public void dropSession(String session) {
        synchronized (jobs) {
            jobs.entrySet().removeIf(entry -> {
                if (!entry.getKey().session().equals(session)) return false;
                entry.getValue().done.complete(null);
                return true;
            });
        }
    }

    /**
     * Handles await job.
     *
     * @param session session
     * @param operationId operation id
     * @param timeoutMs timeout ms
     * @return result of await job
     */
    public boolean awaitJob(String session, String operationId, int timeoutMs) {
        final Job job;
        synchronized (jobs) {
            job = jobs.get(new Key(session, operationId));
        }
        return job != null && McpJobAwait.await(job.done, timeoutMs);
    }

    private void emitJobEvent(McpJobEvent event) {
        if (event == null || event.sessionId().isBlank()) return;
        try {
            jobObserver.accept(event);
        } catch (RuntimeException ignored) {
            // Never let notification listeners disrupt pose grid completion.
        }
    }

    private static List<Pose> parsePoses(Object raw) {
        if (!(raw instanceof List<?> values) || values.isEmpty() || values.size() > MAX_POSES)
            throw new IllegalArgumentException("poses must contain 1.." + MAX_POSES + " entries");
        var result = new ArrayList<Pose>();
        var labels = new HashSet<String>();
        for (Object value : values) {
            var pose = fields(value, "label", "values");
            String label = text(pose.get("label"), 64);
            if (!labels.add(label)) throw new IllegalArgumentException("Duplicate pose label: " + label);
            var requested = new LinkedHashMap<String, Float>();
            final Object rawValues = pose.get("values");
            if (rawValues instanceof Map<?, ?> map) {
                if (map.size() > MAX_AXES) {
                    throw new IllegalArgumentException("Pose values map must contain 0.." + MAX_AXES + " entries");
                }
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    String id = text(entry.getKey(), 4096);
                    if (!(entry.getValue() instanceof Number number) || !Float.isFinite(number.floatValue()))
                        throw new IllegalArgumentException("Nonfinite pose value for " + id);
                    requested.put(id, number.floatValue());
                }
            } else if (rawValues instanceof List<?> parameters) {
                if (parameters.size() > MAX_AXES)
                    throw new IllegalArgumentException("Pose values list must contain 0.." + MAX_AXES + " entries");
                for (Object parameter : parameters) {
                    var edit = fields(parameter, "parameterId", "value");
                    String id = text(edit.get("parameterId"), 4096);
                    if (!(edit.get("value") instanceof Number number) || !Float.isFinite(number.floatValue()))
                        throw new IllegalArgumentException("Nonfinite pose value for " + id);
                    if (requested.putIfAbsent(id, number.floatValue()) != null)
                        throw new IllegalArgumentException("Duplicate pose target: " + id);
                }
            } else {
                throw new IllegalArgumentException("Pose values must be a {parameterId: value} map or list");
            }
            result.add(new Pose(label, Collections.unmodifiableMap(requested)));
        }
        return List.copyOf(result);
    }

    private record FramingOptions(
            McpMeshRasterizer.ModelRoi roi,
            double paddingModel,
            List<String> artMeshIds,
            List<String> deformerIds,
            List<String> partIds,
            boolean includeHidden,
            boolean includeChildDeformers,
            boolean includeChildParts,
            String framingMode,
            McpMeshRasterizer.InspectOverlays overlays,
            boolean retainCapture) {
        static final FramingOptions DEFAULT = new FramingOptions(
                null,
                0.0,
                List.of(),
                List.of(),
                List.of(),
                false,
                true,
                true,
                FRAMING_FULL_MODEL,
                McpVisualInspectDomain.parseOverlays(null),
                false);

        boolean hasTargets() {
            return !artMeshIds.isEmpty() || !deformerIds.isEmpty() || !partIds.isEmpty();
        }
    }

    private record RenderPlan(
            McpMeshRasterizer.ModelRoi sharedRoi,
            List<McpSoftwarePoseEvaluator.EvaluatedScene> preEvaluatedScenes,
            Map<String, float[]> baselinePositionsByDrawableId,
            Map<String, String> partIdByDrawableId,
            Set<String> targetDeformerScope) {
        McpSoftwarePoseEvaluator.EvaluatedScene preEvaluatedScene(final int index) {
            return index >= 0 && index < preEvaluatedScenes.size() ? preEvaluatedScenes.get(index) : null;
        }
    }

    private record PreparedScan(
            Map<String, Object> args,
            String id,
            String signature,
            String sessionId,
            Key key,
            boolean autoRelease,
            int timeMs,
            FramingOptions framing,
            McpInterpolation inspection) {}

    private record CapturedScan(
            PreparedScan prepared,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            RuntimeException snapshotError) {}

    private static final class Job {
        final String id, signature;
        final Map<String, Object> initialState;
        final List<Map<String, Object>> initialParameters;
        final int requested;
        final List<Pose> poses;
        final List<String> diagnostics;
        final String framingMode;
        final AtomicBoolean cancel = new AtomicBoolean();
        final CompletableFuture<Void> done = new CompletableFuture<>();
        final List<Map<String, Object>> frames = new ArrayList<>(), images = new ArrayList<>();
        volatile String phase = "STARTING", stopReason, failureCode;
        volatile int currentPose = -1;
        volatile boolean terminal, imagesReleased;
        Map<String, Object> completed;
        int bytes;

        Job(
                String id,
                String signature,
                Map<String, Object> state,
                List<Map<String, Object>> parameters,
                List<Pose> poses,
                List<String> diagnostics,
                String framingMode) {
            this.id = id;
            this.signature = signature;
            initialState = state;
            initialParameters = parameters;
            this.poses = poses;
            this.requested = poses.size();
            this.diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
            this.framingMode = framingMode;
        }

        void boundary(McpRequestRegistry.Cancellation cancellation, long elapsed, int timeMs) {
            if (cancel.get() || cancellation.cancelled()) {
                cancel.set(true);
                stopReason = "CANCELLED";
                throw new ScanFailed("CANCELLED");
            }
            if (elapsed >= timeMs * 1_000_000L) {
                stopReason = "TIME_BUDGET_EXCEEDED";
                throw new ScanFailed("TIME_BUDGET_EXCEEDED");
            }
        }

        synchronized void addFrame(
                int index,
                Pose pose,
                Map<String, Object> capture,
                Map<String, Object> image,
                Map<String, Float> expected,
                Set<String> targets,
                Map<String, Object> headRefMetrics) {
            int size = ((Number) capture.get("byteLength")).intValue();
            if (bytes + size > McpRenderDomain.MAX_PNG_BYTES) throw new ScanFailed("IMAGE_BUDGET_EXCEEDED");
            var frame = new LinkedHashMap<String, Object>();
            frame.put("index", index);
            frame.put("label", pose.label());
            frame.put("imageContentIndex", images.size() + 1);
            frame.put("captureId", capture.get("captureId"));
            frame.put("capturedAt", capture.get("capturedAt"));
            frame.put("state", capture.get("state"));
            frame.put(
                    "parameters",
                    targets.stream()
                            .map(id -> Map.<String, Object>of("id", id, "value", expected.get(id)))
                            .toList());
            frame.put("width", capture.get("width"));
            frame.put("height", capture.get("height"));
            for (String field :
                    List.of("renderWidth", "renderHeight", "crop", "pixelCoordinates", "modelToPixelTransform"))
                frame.put(field, capture.get(field));
            frame.put("sha256", capture.get("sha256"));
            frame.put("byteLength", size);
            if (capture.containsKey("captureRetained")) {
                frame.put("captureRetained", capture.get("captureRetained"));
            }
            if (headRefMetrics != null) {
                frame.put("headReference", headRefMetrics);
            }
            frames.add(Collections.unmodifiableMap(frame));
            images.add(image);
            bytes += size;
            if (Json.stringify(metadata("RUNNING", true, null, null, null)).getBytes(StandardCharsets.UTF_8).length
                    > MAX_METADATA_BYTES - 4096) {
                frames.remove(frames.size() - 1);
                images.remove(images.size() - 1);
                bytes -= size;
                throw new ScanFailed("METADATA_BUDGET_EXCEEDED");
            }
        }

        synchronized void complete(
                String outcome, boolean restored, String tx, Map<String, Object> receipt, String diagnostic) {
            completed = metadata(outcome, restored, tx, receipt, diagnostic);
            terminal = true;
            phase = "TERMINAL";
            done.complete(null);
        }

        synchronized Map<String, Object> result() {
            return envelope(terminal ? completed : metadata("RUNNING", true, null, null, null), List.copyOf(images));
        }

        synchronized boolean release() {
            if (!terminal) return false;
            if (!imagesReleased) {
                imagesReleased = true;
                images.clear();
                bytes = 0;
                var result = new LinkedHashMap<String, Object>(completed);
                result.put("imagesReleased", true);
                result.put(
                        "frames",
                        frames.stream()
                                .map(frame -> {
                                    var copy = new LinkedHashMap<String, Object>(frame);
                                    copy.put("imageContentIndex", null);
                                    return Collections.unmodifiableMap(copy);
                                })
                                .toList());
                completed = Collections.unmodifiableMap(result);
            }
            return true;
        }

        private Map<String, Object> metadata(
                String outcome, boolean restored, String tx, Map<String, Object> receipt, String diagnostic) {
            var result = new LinkedHashMap<String, Object>();
            result.put("ok", outcome.equals("COMPLETED") && restored);
            result.put("operationId", id);
            result.put("outcome", outcome);
            result.put("initialState", initialState);
            result.put("initialParameters", initialParameters);
            result.put("requestedPoses", requested);
            result.put(
                    "poses",
                    poses.stream()
                            .map(p -> Map.<String, Object>of(
                                    "label",
                                    p.label(),
                                    "values",
                                    p.values().entrySet().stream()
                                            .map(e -> Map.<String, Object>of(
                                                    "parameterId", e.getKey(), "value", e.getValue()))
                                            .toList()))
                            .toList());
            result.put("failureCode", failureCode);
            result.put("failedPoseIndex", failureCode == null || currentPose < 0 ? null : currentPose);
            result.put("frames", List.copyOf(frames));
            result.put("parametersRestored", restored);
            result.put("imagesReleased", imagesReleased);
            result.put("transactionOutcome", tx);
            result.put("receipt", receipt);
            result.put("diagnosticId", diagnostic);
            result.put("renderer", McpSoftwarePoseEvaluator.RENDERER_ID);
            result.put("diagnostics", diagnostics);
            if (framingMode != null) {
                result.put("framingMode", framingMode);
            }
            return Collections.unmodifiableMap(result);
        }
    }

    private record Key(String session, String id) {}

    /** Pose definition for pose. */
    public record Pose(String label, Map<String, Float> values) {}

    private static final class ScanFailed extends IllegalStateException {
        final String code;

        ScanFailed(String code) {
            super(code);
            this.code = code;
        }
    }

    private static Map<String, Object> error(String id, String code, String message) {
        return Map.of(
                "ok",
                false,
                "operationId",
                id,
                "outcome",
                "NOT_APPLIED",
                "error",
                Map.of("code", code, "message", message));
    }

    /**
     * Handles envelope.
     *
     * @param output output
     * @param images images
     * @return result of envelope
     */
    public static Map<String, Object> envelope(Map<String, Object> output, List<Map<String, Object>> images) {
        var safe = McpJsonSupport.encodable(output);
        var content = new ArrayList<Map<String, Object>>();
        content.add(Map.of("type", "text", "text", Json.stringify(safe)));
        content.addAll(images);
        return Map.of(
                "content",
                List.copyOf(content),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    private static Map<String, Object> fields(Object raw, String... keys) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(keys)))
            throw new IllegalArgumentException("Closed schema");
        var result = new LinkedHashMap<String, Object>();
        map.forEach((k, v) -> result.put((String) k, v));
        return result;
    }

    private static String text(Object raw, int max) {
        if (!(raw instanceof String s)
                || s.isBlank()
                || s.length() > max
                || s.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid identity");
        return s;
    }

    private static int integer(Object raw, int min, int max) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Integer required");
        int value;
        try {
            value = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(e);
        }
        if (value < min || value > max) throw new IllegalArgumentException("Integer budget");
        return value;
    }

    private static String canonicalJson(Map<String, Object> value) {
        return Json.stringify(Map.of("value", canonical(value)));
    }

    private static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            var result = new TreeMap<String, Object>();
            map.forEach((k, v) -> result.put((String) k, canonical(v)));
            return result;
        }
        if (value instanceof List<?> list)
            return list.stream().map(McpPoseGridDomain::canonical).toList();
        return value;
    }
}

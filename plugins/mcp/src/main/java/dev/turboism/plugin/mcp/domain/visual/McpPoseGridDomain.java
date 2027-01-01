package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpPoseGridSupport.*;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dRenderer;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

    static final int DEFAULT_TIME_BUDGET_MS = 60_000;
    static final String PIXEL_COORDINATES = "origin-top-left,x-right,y-down";
    static final String FRAMING_FULL_MODEL = "full_model";
    static final String FRAMING_ROI = "roi";
    static final String FRAMING_TARGETS_UNION = "targets_union";
    static final String FRAMING_TARGETS_FOLLOW = "targets_follow";
    static final Set<String> FRAMING_MODES =
            Set.of(FRAMING_FULL_MODEL, FRAMING_ROI, FRAMING_TARGETS_UNION, FRAMING_TARGETS_FOLLOW);
    static final PoseRenderer DEFAULT_POSE_RENDERER = McpSoftwarePoseEvaluator::renderPose;
    static final int DEFAULT_MAX_WORKERS =
            Math.min(MAX_POSES, Math.max(1, Runtime.getRuntime().availableProcessors()));
    private static final int DEFAULT_QUEUE_CAPACITY = MAX_POSES * 4;
    private static final long WORKER_KEEP_ALIVE_SECONDS = 30L;
    private static final AtomicInteger WORKER_SEQUENCE = new AtomicInteger();
    static final ExecutorService DEFAULT_POSE_EXECUTOR = createDefaultPoseExecutor();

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
    private final McpPoseGridRunner runner = new McpPoseGridRunner(this);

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
                runner::captureSnapshot,
                runner::computeScan);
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
                runner::captureSnapshot,
                captured -> {
                    var response = runner.computeScan(captured);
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

    Map<String, Object> preflightError(String id, RuntimeException failure, McpInterpolation inspection) {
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

    McpHead3dRenderer.Config parseHeadReference(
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

    void emitJobEvent(McpJobEvent event) {
        if (event == null || event.sessionId().isBlank()) return;
        try {
            jobObserver.accept(event);
        } catch (RuntimeException ignored) {
            // Never let notification listeners disrupt pose grid completion.
        }
    }

    /**
     * Named parameter assignment evaluated as a single cell in a pose grid.
     *
     * @param label display label for the pose cell
     * @param values parameter id to target value map
     */
    public record Pose(String label, Map<String, Float> values) {}

    /**
     * Wraps a structured pose-grid result payload and rendered image attachments into an MCP tool envelope.
     *
     * @param output structured JSON-encodable response map
     * @param images rendered image content blocks to attach
     * @return MCP tool response map containing {@code content}, {@code structuredContent}, and {@code isError}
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

    CubismFacade cubism() {
        return cubism;
    }

    McpRenderDomain render() {
        return render;
    }

    LongSupplier clock() {
        return clock;
    }

    PoseRenderer poseRenderer() {
        return poseRenderer;
    }

    ExecutorService poseExecutor() {
        return poseExecutor;
    }

    McpCaptureStore captureStore() {
        return captureStore;
    }

    LinkedHashMap<Key, Job> jobs() {
        return jobs;
    }
}

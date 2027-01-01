package dev.turboism.plugin.mcp.domain.mesh.atlas;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.geometry.quality.McpAtlasLayout;
import dev.turboism.plugin.mcp.geometry.quality.McpTexelDensityProjection;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpAsyncJobCoordinator;
import dev.turboism.plugin.mcp.transport.McpAsyncJobState;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.textureatlas.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Server-retained, scope-bound complete atlas targets and standalone native-Undo apply jobs. */
public final class McpAtlasDomain implements AutoCloseable {
    /** Cross-package constant or field for window. */
    public static final String READ = "turboism.atlas.read",
            PLAN = "turboism.atlas.plan",
            APPLY = "turboism.atlas.apply",
            RESULT = "turboism.atlas.result",
            CANCEL = "turboism.atlas.cancel",
            WINDOW = "turboism.atlas.window";

    static final String POLICY_SHELF = "SHELF_HEIGHT_DESCENDING";
    /** Constant or field for default pixel budget. */
    public static final long DEFAULT_PIXEL_BUDGET = 134_217_728L;

    static final String PIXEL_BUDGET = "maxTotalPixels";
    static final String DOCUMENT_ID = "documentId";
    static final String MODEL_ID = "modelId";
    static final String POLICY_ALGORITHM = "ALGORITHM";
    static final String POLICY_EDIT = "EDIT";
    static final String ACTION_STATUS = "status";
    static final String ACTION_OPEN = "open";
    static final String ACTION_SELECT_ALGORITHM = "select_algorithm";
    static final String ACTION_SELECT_PAGE = "select_page";
    static final String ACTION_ADD_PAGE = "add_page";
    static final String ACTION_DELETE_PAGE = "delete_page";
    static final String ACTION_RESIZE_PAGE = "resize_page";
    static final String ACTION_RUN_LAYOUT = "run_layout";
    static final String ACTION_TRANSFORM_ITEMS = "transform_items";
    static final String ACTION_CONFIRM = "confirm";
    static final String ACTION_CANCEL = "cancel";
    static final String NATIVE_DISPLAY_NAME = "Cubism Native";
    /** Constant or field for ttl. */
    public static final long TTL = java.time.Duration.ofMinutes(5).toNanos();

    final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final LongSupplier clock;
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();
    private final McpAsyncJobCoordinator<Job> coordinator;
    private Job active;

    /**
     * Creates a new {@code McpAtlasDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     */
    public McpAtlasDomain(
            CubismFacade cubism, McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, execution, context, event -> {});
    }

    /**
     * Creates a new {@code McpAtlasDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     * @param jobObserver the job observer
     */
    public McpAtlasDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            Consumer<McpJobEvent> jobObserver) {
        this(
                cubism,
                execution,
                context,
                System::nanoTime,
                Executors.newSingleThreadExecutor(task -> {
                    var thread = new Thread(task, "turboism-mcp-atlas-apply");
                    thread.setDaemon(true);
                    return thread;
                }),
                jobObserver);
    }

    /**
     * Creates a new {@code McpAtlasDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     * @param clock the clock
     * @param worker the worker
     */
    public McpAtlasDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock,
            ExecutorService worker) {
        this(cubism, execution, context, clock, worker, event -> {});
    }

    /**
     * Creates a new {@code McpAtlasDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     * @param clock the clock
     * @param worker the worker
     * @param jobObserver the job observer
     */
    public McpAtlasDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock,
            ExecutorService worker,
            Consumer<McpJobEvent> jobObserver) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
        this.clock = Objects.requireNonNull(clock);
        this.coordinator = new McpAsyncJobCoordinator<>(
                this,
                worker,
                jobObserver,
                this::output,
                session -> snapshots.values().removeIf(s -> s.session.equals(session)),
                snapshots::clear);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpAtlasSchemas.definition(READ),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.texture-atlas.layout",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "complete_rectangle_snapshot",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Server-retained complete-atlas target; no native invocation target, render or UI change."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpAtlasSchemas.definition(PLAN),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.texture-atlas.layout",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "complete_rectangle_plan",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Deterministic height-descending shelf plan on issued complete constraints; no optimality or write admission claim."))),
                        execution,
                        this::plan),
                McpRegisteredTool.typed(
                        McpAtlasSchemas.definition(APPLY),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.DIRECT,
                        true,
                        McpVersionSupport.exact(
                                "cubism.texture-atlas.layout",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "complete_rectangle_apply_job",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Complete-atlas apply supporting synchronous execution inside authoring transactions and retained standalone native Undo jobs outside transactions."))),
                        execution,
                        this::apply),
                McpRegisteredTool.typed(
                        McpAtlasSchemas.definition(RESULT),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        true,
                        McpVersionSupport.exact(
                                "cubism.texture-atlas.layout",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "result",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads status and summary for a texture atlas apply job"))),
                        execution,
                        this::result),
                McpRegisteredTool.typed(
                        McpAtlasSchemas.definition(CANCEL),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.texture-atlas.layout",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "cancel",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Requests cancellation of a texture atlas apply job"))),
                        execution,
                        this::cancel),
                McpRegisteredTool.typed(
                        McpAtlasSchemas.definition(WINDOW),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.texture-atlas.dialog-injection",
                                McpVersionMatrix.capability("cubism.texture-atlas.dialog-injection"),
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "window",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.capability("cubism.texture-atlas.dialog-injection"),
                                        "Controls the Cubism Texture Atlas window lifecycle"))),
                        execution,
                        this::window)));
    }

    private Map<String, Object> read(Map<String, Object> args) {
        try {
            var current = context.get();
            final var target = new LinkedHashMap<>(args);
            target.putIfAbsent(DOCUMENT_ID, current.binding().get(DOCUMENT_ID));
            target.putIfAbsent(MODEL_ID, current.binding().get(MODEL_ID));
            scope(target, current.binding());
            long pixels = ((Number) args.getOrDefault(PIXEL_BUDGET, DEFAULT_PIXEL_BUDGET)).longValue();
            boolean includeTexelDensity = Boolean.TRUE.equals(args.get("includeTexelDensity"));
            var densityRef = McpTexelDensityProjection.parseReference(args.get("texelDensityReference"));
            var nativeState = capture(current.binding());
            var densitySummary = includeTexelDensity
                    ? McpTexelDensityProjection.analyzeActiveModelForPlanSafe(
                            cubism, nativeState.currentPlan(), densityRef)
                    : null;
            var wire = McpAtlasLayout.project(nativeState, densitySummary);
            verify(current.binding(), nativeState);
            var hash = McpWriteResults.digest(wire);
            String id = UUID.randomUUID().toString();
            boolean polygonMode = !nativeState.currentPlan().polygonPages().isEmpty()
                    || nativeState.constraints().allowRotation()
                    || nativeState.constraints().allowScaling();
            boolean outlinesUsed = polygonMode && nativeState.items().stream().anyMatch(item -> item.outline() != null);
            var output = Map.<String, Object>of(
                    "ok",
                    true,
                    "snapshotId",
                    id,
                    "snapshotHash",
                    hash,
                    "state",
                    current.binding(),
                    "atlas",
                    wire,
                    "maxTotalPixels",
                    pixels,
                    "mode",
                    polygonMode ? "COMPLETE_POLYGONS" : "COMPLETE_RECTANGLES",
                    "outlinesUsedForPacking",
                    outlinesUsed);
            McpAtlasLayout.budget(output);
            synchronized (this) {
                if (coordinator.isClosed()) throw new UnsupportedOperationException();
                prune();
                while (snapshots.size() >= 16)
                    snapshots.remove(snapshots.keySet().iterator().next());
                snapshots.put(
                        id,
                        new Snapshot(
                                McpRequestRegistry.currentSessionId(),
                                current.binding(),
                                nativeState,
                                hash,
                                pixels,
                                clock.getAsLong()));
            }
            return McpWriteResults.envelope(output);
        } catch (RuntimeException failure) {
            return error(code(failure));
        }
    }

    private Map<String, Object> plan(Map<String, Object> args) {
        try {
            var snapshot = get(args);
            verify(snapshot.binding, snapshot.nativeState);
            String operation = McpDomainSupport.text(args.get("operationId"), 128);
            String policy = McpDomainSupport.text(args.get("policy"), 64);
            var effectiveConstraints = effectiveConstraints(snapshot.nativeState.constraints(), args);
            final TextureAtlasLayoutPlan layout;
            if (POLICY_SHELF.equals(policy)) {
                layout = McpAtlasLayout.shelf(snapshot.nativeState, effectiveConstraints, snapshot.pixels);
            } else if (POLICY_ALGORITHM.equals(policy)) {
                layout = planWithRegisteredAlgorithm(snapshot, effectiveConstraints, args);
            } else if (POLICY_EDIT.equals(policy)) {
                layout = McpAtlasLayout.edit(snapshot.nativeState, args, snapshot.pixels);
            } else {
                throw new IllegalArgumentException();
            }
            var itemsById = McpAtlasLayout.itemsById(snapshot.nativeState);
            var request = Map.<String, Object>of(
                    "documentId",
                    snapshot.binding.get("documentId"),
                    "modelId",
                    snapshot.binding.get("modelId"),
                    "operationId",
                    operation,
                    "snapshotId",
                    args.get("snapshotId"),
                    "layout",
                    McpAtlasLayout.project(layout, itemsById));
            var output = Map.<String, Object>of(
                    "ok",
                    true,
                    "snapshotHash",
                    snapshot.hash,
                    "applyRequest",
                    request,
                    "pageCount",
                    layout.pageCount(),
                    "placementCount",
                    McpAtlasLayout.placementCount(layout),
                    "totalPixels",
                    McpAtlasLayout.pixels(layout),
                    "writeAdmission",
                    "NOT_CHECKED",
                    "optimality",
                    "NOT_CLAIMED");
            McpAtlasLayout.budget(output);
            verify(snapshot.binding, snapshot.nativeState);
            return McpWriteResults.envelope(output);
        } catch (RuntimeException failure) {
            return error(code(failure));
        }
    }

    private TextureAtlasLayoutConstraints effectiveConstraints(
            TextureAtlasLayoutConstraints base, Map<String, Object> args) {
        int pageWidth = McpToolArgParsers.optionalInt(args, "pageWidth", base.pageWidth());
        int pageHeight = McpToolArgParsers.optionalInt(args, "pageHeight", base.pageHeight());
        int edgeMargin = McpToolArgParsers.optionalInt(args, "edgeMargin", base.edgeMargin());
        int itemPadding = McpToolArgParsers.optionalInt(args, "itemPadding", base.itemPadding());
        int maxPages = McpToolArgParsers.optionalInt(args, "maxPages", base.maxPages());
        boolean allowRotation = McpToolArgParsers.optionalBoolean(args, "allowRotation", base.allowRotation());
        boolean allowScaling = McpToolArgParsers.optionalBoolean(args, "allowScaling", base.allowScaling());
        if (edgeMargin < base.edgeMargin()
                || itemPadding < base.itemPadding()
                || maxPages > base.maxPages()
                || (allowRotation && !base.allowRotation())
                || (allowScaling && !base.allowScaling())) {
            throw new IllegalArgumentException();
        }
        return new TextureAtlasLayoutConstraints(
                pageWidth, pageHeight, edgeMargin, itemPadding, maxPages, allowRotation, allowScaling);
    }

    private TextureAtlasLayoutPlan planWithRegisteredAlgorithm(
            Snapshot snapshot, TextureAtlasLayoutConstraints constraints, Map<String, Object> args) {
        String algorithmId = McpDomainSupport.text(args.get("algorithmId"), 128);
        boolean parallel = Boolean.TRUE.equals(args.get("parallel"));
        var registry = cubism.textureAtlasAlgorithms();
        if (!registry.isAvailable()) throw new UnsupportedOperationException();
        var algorithm = registry.find(algorithmId).orElseThrow(NoSuchElementException::new);
        if (algorithm.isNative()
                || algorithm.planner() == null
                || !algorithm.planner().supportsCompleteAtlas()) {
            throw new AlgorithmUnsupported();
        }
        final TextureAtlasLayoutPlan rawPlan;
        try {
            rawPlan = algorithm.planner().plan(snapshot.nativeState.items(), constraints, parallel);
        } catch (TextureAtlasPackingException packingFailure) {
            throw new McpAtlasLayout.DoesNotFit();
        }
        return McpAtlasLayout.normalizePlan(rawPlan, snapshot.nativeState, snapshot.pixels);
    }

    private Map<String, Object> window(Map<String, Object> args) {
        try {
            String action = McpDomainSupport.text(args.get("action"), 64);
            boolean includeItems = Boolean.TRUE.equals(args.get("includeItems"));
            boolean includeTexelDensity = Boolean.TRUE.equals(args.get("includeTexelDensity"));
            var densityRef = McpTexelDensityProjection.parseReference(args.get("texelDensityReference"));
            Integer filterPageIndex =
                    args.get("pageIndex") == null ? null : McpAtlasLayout.integer(args.get("pageIndex"));
            if (ACTION_OPEN.equals(action)) {
                var editor = cubism.textureAtlasEditorSession();
                if (!editor.isWindowOpen() && !editor.openEditor()) {
                    return error("UNAVAILABLE");
                }
                return execution.ui(() -> McpWriteResults.envelope(McpAtlasWindowProjection.windowSnapshot(
                        this,
                        action,
                        cubism.textureAtlasAlgorithms(),
                        includeItems,
                        filterPageIndex,
                        null,
                        includeTexelDensity,
                        densityRef)));
            }
            if (ACTION_CONFIRM.equals(action)) {
                var editor = cubism.textureAtlasEditorSession();
                if (!editor.isWindowOpen()) return error("UNAVAILABLE");
                if (!editor.confirmEditor()) return error("WINDOW_CLOSE_FAILED");
                return execution.ui(() -> McpWriteResults.envelope(McpAtlasWindowProjection.windowSnapshot(
                        this,
                        action,
                        cubism.textureAtlasAlgorithms(),
                        false,
                        null,
                        null,
                        includeTexelDensity,
                        densityRef)));
            }
            if (ACTION_CANCEL.equals(action)) {
                var editor = cubism.textureAtlasEditorSession();
                if (!editor.isWindowOpen()) return error("UNAVAILABLE");
                if (!editor.cancelEditor()) return error("WINDOW_CLOSE_FAILED");
                return execution.ui(() -> McpWriteResults.envelope(McpAtlasWindowProjection.windowSnapshot(
                        this,
                        action,
                        cubism.textureAtlasAlgorithms(),
                        false,
                        null,
                        null,
                        includeTexelDensity,
                        densityRef)));
            }
            return execution.ui(() ->
                    executeWindowOnEdt(action, args, includeItems, filterPageIndex, includeTexelDensity, densityRef));
        } catch (RuntimeException failure) {
            return error(code(failure));
        }
    }

    private Map<String, Object> executeWindowOnEdt(
            String action,
            Map<String, Object> args,
            boolean includeItems,
            Integer filterPageIndex,
            boolean includeTexelDensity,
            McpTexelDensityProjection.ReferenceOption densityRef) {
        var registry = cubism.textureAtlasAlgorithms();
        var editor = cubism.textureAtlasEditorSession();
        Integer updatedCount = null;
        if (ACTION_SELECT_ALGORITHM.equals(action)) {
            String selectError = McpAtlasWindowProjection.applyAlgorithmSelection(registry, args);
            if (selectError != null) return error(selectError);
        } else if (ACTION_SELECT_PAGE.equals(action)) {
            if (!editor.isAvailable() || !editor.isWindowOpen()) return error("UNAVAILABLE");
            int targetIndex = McpAtlasWindowProjection.resolveTargetPageIndex(editor, args);
            if (targetIndex < 0) return error("NOT_FOUND");
            if (!editor.selectPage(targetIndex)) return error("INVALID_ARGUMENT");
            filterPageIndex = targetIndex;
        } else if (ACTION_ADD_PAGE.equals(action)) {
            if (!editor.isAvailable() || !editor.isWindowOpen()) return error("UNAVAILABLE");
            int widthPixels = McpAtlasLayout.integer(args.get("widthPixels"));
            int heightPixels = McpAtlasLayout.integer(args.get("heightPixels"));
            if (widthPixels < 1
                    || widthPixels > McpAtlasLayout.MAX_DIMENSION
                    || heightPixels < 1
                    || heightPixels > McpAtlasLayout.MAX_DIMENSION) {
                return error("INVALID_ARGUMENT");
            }
            String pageName = args.get("pageName") == null ? null : McpDomainSupport.text(args.get("pageName"), 256);
            int addedIndex = editor.addPage(pageName, widthPixels, heightPixels);
            if (addedIndex < 0) return error("UNAVAILABLE");
            filterPageIndex = addedIndex;
        } else if (ACTION_DELETE_PAGE.equals(action)) {
            if (!editor.isAvailable() || !editor.isWindowOpen()) return error("UNAVAILABLE");
            var currentPages = editor.pages();
            int targetIndex = McpAtlasWindowProjection.resolveTargetPageIndex(currentPages, args);
            if (targetIndex < 0) return error("NOT_FOUND");
            if (currentPages.size() <= 1) return error("LAST_PAGE_CANNOT_BE_DELETED");
            if (!currentPages.get(targetIndex).items().isEmpty()) return error("PAGE_NOT_EMPTY");
            if (!editor.deletePage(targetIndex)) return error("UNAVAILABLE");
            filterPageIndex = null;
        } else if (ACTION_RESIZE_PAGE.equals(action)) {
            if (!editor.isAvailable() || !editor.isWindowOpen()) return error("UNAVAILABLE");
            int targetIndex = McpAtlasWindowProjection.resolveTargetPageIndex(editor, args);
            if (targetIndex < 0) return error("NOT_FOUND");
            int widthPixels = McpAtlasLayout.integer(args.get("widthPixels"));
            int heightPixels = McpAtlasLayout.integer(args.get("heightPixels"));
            if (widthPixels < 1
                    || widthPixels > McpAtlasLayout.MAX_DIMENSION
                    || heightPixels < 1
                    || heightPixels > McpAtlasLayout.MAX_DIMENSION) {
                return error("INVALID_ARGUMENT");
            }
            if (!editor.resizePage(targetIndex, widthPixels, heightPixels)) return error("UNAVAILABLE");
            filterPageIndex = targetIndex;
        } else if (ACTION_RUN_LAYOUT.equals(action)) {
            if (!editor.isAvailable() || !editor.isWindowOpen()) return error("UNAVAILABLE");
            if (args.containsKey("algorithmId") || args.containsKey("parallel")) {
                String selectError = McpAtlasWindowProjection.applyAlgorithmSelection(registry, args);
                if (selectError != null) return error(selectError);
            }
            int margin = McpToolArgParsers.optionalInt(args, "margin", TextureAtlasAutoLayoutOptions.DEFAULT_MARGIN);
            boolean allowRotation = args.get("allowRotation") == null || Boolean.TRUE.equals(args.get("allowRotation"));
            boolean useModelImageBounds = Boolean.TRUE.equals(args.get("useModelImageBounds"));
            double scale = McpToolArgParsers.optionalDouble(args, "scale", TextureAtlasAutoLayoutOptions.AUTO_SCALE);
            var options = new TextureAtlasAutoLayoutOptions(margin, allowRotation, useModelImageBounds, scale);
            if (!editor.runAutoLayout(options)) return error("UNAVAILABLE");
        } else if (ACTION_TRANSFORM_ITEMS.equals(action)) {
            if (!editor.isAvailable() || !editor.isWindowOpen()) return error("UNAVAILABLE");
            var transforms = McpAtlasWindowProjection.parseItemTransforms(args.get("placements"));
            updatedCount = editor.transformItems(transforms);
            includeItems = true;
        } else if (!ACTION_STATUS.equals(action)) {
            return error("INVALID_ARGUMENT");
        }
        return McpWriteResults.envelope(McpAtlasWindowProjection.windowSnapshot(
                this, action, registry, includeItems, filterPageIndex, updatedCount, includeTexelDensity, densityRef));
    }

    private Map<String, Object> apply(Map<String, Object> args) {
        final Job job;
        synchronized (this) {
            if (coordinator.isClosed()) return error("UNAVAILABLE");
            String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) return error("SESSION_REQUIRED");
            String id;
            try {
                id = McpDomainSupport.text(args.get("operationId"), 128);
            } catch (RuntimeException failure) {
                return error(code(failure));
            }
            var key = new McpAsyncJobCoordinator.JobKey(session, id);
            String fingerprint = McpWriteResults.digest(args);
            var old = coordinator.get(key);
            if (old != null) return old.fingerprint.equals(fingerprint) ? output(old) : error("OPERATION_ID_CONFLICT");
            if (active != null) return error("ATLAS_BUSY");
            if (coordinator.sessionJobCount(session) >= 256) return error("RESULT_STORE_FULL");
            try {
                McpAtlasLayout.budget(args);
            } catch (RuntimeException failure) {
                return error(code(failure));
            }
            job = new Job(key, fingerprint, Map.copyOf(args));
            coordinator.put(key, job);
            active = job;
        }
        if (McpTransactionDomain.isInTransaction()) {
            perform(job);
            return output(job);
        }
        try {
            coordinator.execute(() -> perform(job));
        } catch (RejectedExecutionException unavailable) {
            finish(job, "NOT_APPLIED", "WORKER_UNAVAILABLE");
        }
        return output(job);
    }

    private void perform(Job job) {
        try {
            McpRequestRegistry.inSession(
                    job.key.session(),
                    () -> execution.ui(() -> {
                        synchronized (this) {
                            if (stopped(job)) {
                                finish(job, "CANCELLED", "CANCELLED_BEFORE_HOST");
                                return null;
                            }
                        }
                        var snapshot = get(job.request);
                        var layout = McpAtlasLayout.parse(job.request.get("layout"));
                        McpAtlasLayout.validate(snapshot.nativeState, layout, snapshot.pixels);
                        verify(snapshot.binding, snapshot.nativeState);
                        var service = cubism.textureAtlasLayouts();
                        if (!service.isAvailable()) throw new UnsupportedOperationException();
                        synchronized (this) {
                            if (stopped(job)) {
                                finish(job, "CANCELLED", "CANCELLED_BEFORE_HOST");
                                return null;
                            }
                            job.hostAdmitted = true;
                            job.phase = "HOST_RUNNING";
                            job.beforeHash = snapshot.hash;
                            job.expectedHash = McpWriteResults.digest(
                                    McpAtlasLayout.project(layout, McpAtlasLayout.itemsById(snapshot.nativeState)));
                            snapshots.remove((String) job.request.get("snapshotId"));
                        }
                        var result = Objects.requireNonNull(service.apply(snapshot.nativeState.target(), layout));
                        synchronized (this) {
                            job.nativeStatus = result.status().map(Enum::name).orElse(null);
                            job.nativeFailure =
                                    result.failureCode().map(Enum::name).orElse(null);
                        }
                        if (result.failureCode().isPresent()) {
                            boolean unknown = Set.of(
                                            TextureAtlasLayoutFailureCode.PROVIDER_FAILED,
                                            TextureAtlasLayoutFailureCode.PROVIDER_REJECTED)
                                    .contains(result.failureCode().get());
                            finish(
                                    job,
                                    unknown ? "OUTCOME_UNKNOWN" : "NOT_APPLIED",
                                    result.failureCode().get().name());
                            return null;
                        }
                        String outcome = result.status().get() == TextureAtlasLayoutApplyStatus.NO_CHANGE
                                ? "NO_CHANGE"
                                : "APPLIED";
                        try {
                            var afterContext = context.get();
                            if (!McpDomainSupport.sameScope(snapshot.binding, afterContext.binding()))
                                throw new McpDomainSupport.Stale();
                            var after = capture(afterContext.binding());
                            String actual = McpWriteResults.digest(
                                    McpAtlasLayout.project(after.currentPlan(), McpAtlasLayout.itemsById(after)));
                            synchronized (this) {
                                job.actualHash = actual;
                            }
                            if (!job.expectedHash.equals(actual)
                                    || !snapshot.nativeState.items().equals(after.items())
                                    || snapshot.nativeState.constraints().edgeMargin()
                                            != after.constraints().edgeMargin()
                                    || snapshot.nativeState.constraints().itemPadding()
                                            != after.constraints().itemPadding()
                                    || snapshot.nativeState.constraints().maxPages()
                                            != after.constraints().maxPages()) throw new McpDomainSupport.Stale();
                            if (!afterContext.binding().equals(context.get().binding()))
                                throw new McpDomainSupport.Stale();
                            synchronized (this) {
                                job.readbackVerified = true;
                                job.historyAfter = afterContext.binding();
                            }
                        } catch (RuntimeException failure) {
                            outcome = "APPLIED_WITH_READBACK_WARNING";
                        }
                        finish(job, outcome, result.status().get().name());
                        return null;
                    }));
        } catch (RuntimeException failure) {
            finish(
                    job,
                    job.hostAdmitted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED",
                    job.hostAdmitted ? "HOST_OUTCOME_UNKNOWN" : code(failure));
        }
    }

    private TextureAtlasLayoutSnapshot capture(Map<String, Object> binding) {
        var service = cubism.textureAtlasLayouts();
        if (!service.isAvailable()) throw new UnsupportedOperationException();
        var snapshot = service.current().orElseThrow(() -> new UnsupportedOperationException());
        McpDomainSupport.text(snapshot.documentId(), 4096);
        McpDomainSupport.text(snapshot.modelId(), 4096);
        McpAtlasLayout.project(snapshot);
        return snapshot;
    }

    private void verify(Map<String, Object> binding, TextureAtlasLayoutSnapshot expected) {
        var before = context.get();
        if (!binding.equals(before.binding())) throw new McpDomainSupport.Stale();
        var actual = capture(binding);
        if (!expected.documentId().equals(actual.documentId())
                || !expected.modelId().equals(actual.modelId())
                || !expected.atlasId().equals(actual.atlasId())
                || !expected.constraints().equals(actual.constraints())
                || !expected.items().equals(actual.items())
                || (!expected.currentPlan().equals(actual.currentPlan())
                        && !McpAtlasLayout.project(expected.currentPlan(), McpAtlasLayout.itemsById(expected))
                                .equals(McpAtlasLayout.project(
                                        actual.currentPlan(), McpAtlasLayout.itemsById(actual)))))
            throw new McpDomainSupport.Stale();
        if (!binding.equals(context.get().binding())) throw new McpDomainSupport.Stale();
    }

    private synchronized Snapshot get(Map<String, Object> args) {
        if (coordinator.isClosed()) throw new UnsupportedOperationException();
        prune();
        var value = snapshots.get(McpDomainSupport.text(args.get("snapshotId"), 128));
        if (value == null || !value.session.equals(McpRequestRegistry.currentSessionId()))
            throw new NoSuchElementException();
        scope(args, value.binding);
        return value;
    }

    private void prune() {
        long now = clock.getAsLong();
        snapshots.values().removeIf(s -> now - s.created >= TTL);
    }

    private static void scope(Map<String, Object> args, Map<String, Object> binding) {
        if (!McpDomainSupport.text(args.get("documentId"), 4096).equals(binding.get("documentId"))
                || !McpDomainSupport.text(args.get("modelId"), 4096).equals(binding.get("modelId")))
            throw new McpDomainSupport.Stale();
        McpDomainSupport.text(binding.get("historyDocumentBinding"), 4096);
        McpDomainSupport.text(binding.get("historyManagerBinding"), 4096);
    }

    private synchronized boolean stopped(Job job) {
        return coordinator.isStopped(job.key, job);
    }

    private void finish(Job job, String outcome, String code) {
        final McpJobEvent event;
        synchronized (this) {
            if (job.completedAt != null) return;
            if (!job.hostAdmitted && stopped(job)) {
                outcome = "CANCELLED";
                code = "CANCELLED_BEFORE_HOST";
            }
            job.outcome = outcome;
            job.code = code;
            job.phase = "TERMINAL";
            job.completedAt = Instant.now().toString();
            job.request = null;
            if (active == job) active = null;
            job.completed.complete(null);
            final boolean ok = Set.of("APPLIED", "NO_CHANGE", "APPLIED_WITH_READBACK_WARNING")
                    .contains(job.outcome);
            event = new McpJobEvent(job.key.session(), "atlas.apply", job.key.id(), job.outcome, job.code, ok);
        }
        coordinator.emitJobEvent(event);
    }

    private Map<String, Object> result(Map<String, Object> args) {
        return coordinator.result(args);
    }

    private Map<String, Object> cancel(Map<String, Object> args) {
        return coordinator.cancel(args);
    }

    /**
     * Handles drop session.
     *
     * @param session the session
     */
    public void dropSession(String session) {
        coordinator.dropSession(session);
    }

    @Override
    public void close() {
        coordinator.close();
    }

    private static Map<String, Object> error(String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }

    private synchronized Map<String, Object> output(Job job) {
        var out = new LinkedHashMap<String, Object>();
        out.put(
                "ok",
                Set.of("RUNNING", "APPLIED", "NO_CHANGE", "APPLIED_WITH_READBACK_WARNING")
                        .contains(job.outcome));
        out.put("operationId", job.key.id());
        out.put("phase", job.phase);
        out.put("outcome", job.outcome);
        out.put("code", job.code);
        out.put("startedAt", job.startedAt);
        out.put("completedAt", job.completedAt);
        out.put("hostAdmitted", job.hostAdmitted);
        out.put("cancelRequested", job.cancelRequested);
        out.put("hostCancellationConfirmed", false);
        out.put("nativeStatus", job.nativeStatus);
        out.put("nativeFailureCode", job.nativeFailure);
        out.put("beforeSnapshotHash", job.beforeHash);
        out.put("expectedLayoutHash", job.expectedHash);
        out.put("actualLayoutHash", job.actualHash);
        out.put("readbackVerified", job.readbackVerified);
        out.put("historyAfter", job.historyAfter);
        out.put("nativeUndoReceiptAvailable", false);
        out.put("textureBindingsVerified", false);
        out.put("pixelSamplingVerified", false);
        return McpWriteResults.envelope(out);
    }

    private static String code(RuntimeException e) {
        if (e instanceof AlgorithmUnsupported) return "ALGORITHM_UNSUPPORTED";
        if (e instanceof McpAtlasLayout.Budget) return "BUDGET_EXCEEDED";
        if (e instanceof McpAtlasLayout.DoesNotFit) return "SHELF_DID_NOT_FIT";
        if (e instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) return "UNAVAILABLE";
        if (e instanceof ArithmeticException) return "INVALID_ARGUMENT";
        return McpDomainSupport.errorCode(e, "READ_FAILED");
    }

    private record Snapshot(
            String session,
            Map<String, Object> binding,
            TextureAtlasLayoutSnapshot nativeState,
            String hash,
            long pixels,
            long created) {}

    static final class AlgorithmUnsupported extends RuntimeException {}

    static final class Job implements McpAsyncJobState {
        final McpAsyncJobCoordinator.JobKey key;
        final String fingerprint;
        final String startedAt = Instant.now().toString();
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        Map<String, Object> request, historyAfter;
        String phase = "QUEUED",
                outcome = "RUNNING",
                code = "QUEUED",
                completedAt,
                nativeStatus,
                nativeFailure,
                beforeHash,
                expectedHash,
                actualHash;
        boolean hostAdmitted, cancelRequested, readbackVerified;

        Job(McpAsyncJobCoordinator.JobKey key, String fingerprint, Map<String, Object> request) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.request = request;
        }

        @Override
        public CompletableFuture<Void> completed() {
            return completed;
        }

        @Override
        public boolean isCompleted() {
            return completedAt != null;
        }

        @Override
        public boolean isCancelRequested() {
            return cancelRequested;
        }

        @Override
        public void requestCancel() {
            cancelRequested = true;
        }
    }
}

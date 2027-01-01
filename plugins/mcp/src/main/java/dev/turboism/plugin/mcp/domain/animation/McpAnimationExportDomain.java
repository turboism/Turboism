package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.session.export.McpExportPreflightDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.export.RuntimeAnimationAsset;
import dev.turboism.sdk.cubism.export.RuntimeAnimationAssetKind;
import dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings;
import dev.turboism.sdk.cubism.export.RuntimeAnimationExporter;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightReport;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStage;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileWriteResult;
import java.io.IOException;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Authorized runtime animation asset export pipeline modeled on
 * {@link dev.turboism.plugin.mcp.domain.session.export.McpMocExportDomain}:
 * plans, validates, packages, and atomically writes {@code .motion3.json}, {@code .exp3.json},
 * {@code .pose3.json}, {@code .fade.json}, and {@code .userdata3.json} outputs into a bounded
 * deterministic ZIP archive using a same-session WRITE file grant.
 */
public final class McpAnimationExportDomain implements AutoCloseable {

    /** Constant or field for plan. */
    public static final String PLAN = "turboism.export.animation.plan";
    /** Constant or field for execute. */
    public static final String EXECUTE = "turboism.export.animation.execute";
    /** Cross-package constant or field for result. */
    public static final String RESULT = "turboism.export.animation.result";

    /** Constant or field for cancel. */
    public static final String CANCEL = "turboism.export.animation.cancel";
    /** Constant or field for media plan. */
    public static final String MEDIA_PLAN = "turboism.export.media.plan";
    /** Constant or field for media execute. */
    public static final String MEDIA_EXECUTE = "turboism.export.media.execute";
    /** Cross-package constant or field for media result. */
    public static final String MEDIA_RESULT = "turboism.export.media.result";

    /** Constant or field for media cancel. */
    public static final String MEDIA_CANCEL = "turboism.export.media.cancel";
    /** Constant or field for collected plan. */
    public static final String COLLECTED_PLAN = "turboism.export.collected.plan";
    /** Constant or field for collected execute. */
    public static final String COLLECTED_EXECUTE = "turboism.export.collected.execute";
    /** Cross-package constant or field for collected result. */
    public static final String COLLECTED_RESULT = "turboism.export.collected.result";

    /** Constant or field for collected cancel. */
    public static final String COLLECTED_CANCEL = "turboism.export.collected.cancel";

    static final String PATH_MANIFEST = "export-manifest.json";
    static final String MIME_JSON = "application/json";
    static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "mov", "webm");
    static final Set<String> GIF_EXTENSIONS = Set.of("gif");
    static final Set<String> PNG_EXTENSIONS = Set.of("png");
    static final Set<String> COLLECTED_DIRECTORY_EXTENSIONS = Set.of("can3");
    static final Set<String> COLLECTED_ZIP_EXTENSIONS = Set.of("zip");

    private final CubismFacade cubism;
    private final UserFileAccessService files;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final EditorCommandService commands;
    private final ExecutorService worker;
    private final LongSupplier clock;
    private final Consumer<McpJobEvent> jobObserver;
    private final Map<String, Plan> plans = new LinkedHashMap<>();
    private final Map<Key, Job> jobs = new HashMap<>();
    private final McpAnimationMediaExportHandler mediaHandler = new McpAnimationMediaExportHandler(this);
    private final McpAnimationCollectedExportHandler collectedHandler = new McpAnimationCollectedExportHandler(this);
    private Job active;
    private boolean closed;

    /**
     * Creates a new {@code McpAnimationExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     */
    public McpAnimationExportDomain(
            final CubismFacade cubism,
            final UserFileAccessService files,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution) {
        this(cubism, files, grants, execution, null);
    }

    /**
     * Creates a new {@code McpAnimationExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param commands the commands
     */
    public McpAnimationExportDomain(
            final CubismFacade cubism,
            final UserFileAccessService files,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final EditorCommandService commands) {
        this(cubism, files, grants, execution, commands, event -> {});
    }

    /**
     * Creates a new {@code McpAnimationExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param commands the commands
     * @param jobObserver the job observer
     */
    public McpAnimationExportDomain(
            final CubismFacade cubism,
            final UserFileAccessService files,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final EditorCommandService commands,
            final Consumer<McpJobEvent> jobObserver) {
        this(
                cubism,
                files,
                grants,
                execution,
                commands,
                System::nanoTime,
                Executors.newSingleThreadExecutor(task -> {
                    final Thread thread = new Thread(task, "turboism-mcp-animation-export");
                    thread.setDaemon(true);
                    return thread;
                }),
                jobObserver);
    }

    /**
     * Creates a new {@code McpAnimationExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param clock the clock
     * @param worker the worker
     */
    public McpAnimationExportDomain(
            final CubismFacade cubism,
            final UserFileAccessService files,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final LongSupplier clock,
            final ExecutorService worker) {
        this(cubism, files, grants, execution, null, clock, worker, event -> {});
    }

    /**
     * Creates a new {@code McpAnimationExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param commands the commands
     * @param clock the clock
     * @param worker the worker
     */
    public McpAnimationExportDomain(
            final CubismFacade cubism,
            final UserFileAccessService files,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final EditorCommandService commands,
            final LongSupplier clock,
            final ExecutorService worker) {
        this(cubism, files, grants, execution, commands, clock, worker, event -> {});
    }

    /**
     * Creates a new {@code McpAnimationExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param commands the commands
     * @param clock the clock
     * @param worker the worker
     * @param jobObserver the job observer
     */
    public McpAnimationExportDomain(
            final CubismFacade cubism,
            final UserFileAccessService files,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final EditorCommandService commands,
            final LongSupplier clock,
            final ExecutorService worker,
            final Consumer<McpJobEvent> jobObserver) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.files = Objects.requireNonNull(files, "files");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.commands = commands;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.jobObserver = Objects.requireNonNull(jobObserver, "jobObserver");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.definition(PLAN),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_export_plan",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Plans a runtime animation export package from the active animation scene without consuming grants or writing files."))),
                        execution,
                        this::plan),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.definition(EXECUTE),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "authorized_animation_export_job",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Exports validated Cubism runtime animation JSON assets and manifest ZIP to a same-session authorized WRITE target."))),
                        execution,
                        this::start),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.definition(RESULT),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_export_result",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads status and summary for an animation export job"))),
                        execution,
                        this::result),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.definition(CANCEL),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_export_cancel",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Requests cancellation of an animation export job"))),
                        execution,
                        this::cancel),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.mediaDefinition(MEDIA_PLAN),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "animation_media_export_plan",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Plans a native scene media export (video, animated GIF, or PNG sequence) without consuming grants or writing files."))),
                        execution,
                        mediaHandler::plan),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.mediaDefinition(MEDIA_EXECUTE),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-ui.top-menu",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "authorized_animation_media_export_job",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Exports active animation scene as video, animated GIF, or PNG sequence using a same-session WRITE grant."))),
                        execution,
                        mediaHandler::start),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.mediaDefinition(MEDIA_RESULT),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-timeline.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_media_export_result",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads status and summary for a native media export job"))),
                        execution,
                        mediaHandler::result),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.mediaDefinition(MEDIA_CANCEL),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-ui.top-menu",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "animation_media_export_cancel",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Requests cancellation of a native media export job"))),
                        execution,
                        mediaHandler::cancel),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.collectedDefinition(COLLECTED_PLAN),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-resource.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "collected_animation_export_plan",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Plans a dialog-free collected animation export (directory bundle or deterministic ZIP) from the active animation resource tree without consuming grants or writing files."))),
                        execution,
                        collectedHandler::plan),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.collectedDefinition(COLLECTED_EXECUTE),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-file-commands.export-collected-animation",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "authorized_collected_animation_export_job",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Executes dialog-free collected animation export (directory bundle or deterministic ZIP) to a same-session authorized WRITE grant."))),
                        execution,
                        collectedHandler::start),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.collectedDefinition(COLLECTED_RESULT),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.animation-resource.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "collected_animation_export_result",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads status and summary for a collected animation export job"))),
                        execution,
                        collectedHandler::result),
                McpRegisteredTool.typed(
                        McpAnimationExportSchemas.collectedDefinition(COLLECTED_CANCEL),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-ui.file-commands",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "collected_animation_export_cancel",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Requests cancellation of a collected animation export job"))),
                        execution,
                        collectedHandler::cancel)));
    }

    private Map<String, Object> plan(final Map<String, Object> args) {
        try {
            final String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) {
                return error("SESSION_REQUIRED");
            }
            final String operationId = McpDomainSupport.text(args.get("operationId"), 128);
            final String grantId = McpDomainSupport.text(args.get("grantId"), 128);
            final String sceneGuid =
                    args.get("sceneGuid") == null ? null : McpDomainSupport.text(args.get("sceneGuid"), 256);
            final RuntimeAnimationExportSettings settings =
                    McpAnimationExportSupport.parseSettings(args.get("settings"));
            final int maxArchiveBytes = McpAnimationExportSupport.parseMaxArchiveBytes(args.get("budgets"));
            final AnimationDocument document = requireAnimationDocument();
            final AnimationScene scene = McpAnimationExportSupport.resolveScene(document, sceneGuid);
            final Map<String, Object> source = McpAnimationExportSupport.summarizeSource(document, scene);
            final String sourceHash = McpWriteResults.digest(source);
            final String snapshotId = UUID.randomUUID().toString();
            final Map<String, Object> request = Map.of(
                    "operationId",
                    operationId,
                    "snapshotId",
                    snapshotId,
                    "grantId",
                    grantId,
                    "writePolicy",
                    "REPLACE_AUTHORIZED_FILE");
            final Plan value = new Plan(
                    session, scene.guid(), source, sourceHash, settings, maxArchiveBytes, request, clock.getAsLong());
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("snapshotId", snapshotId);
            output.put("source", source);
            output.put("sourceHash", sourceHash);
            output.put("settings", McpAnimationExportSupport.projectSettings(settings));
            output.put("executeRequest", request);
            output.put("writeAdmission", "NOT_CHECKED");
            if (Boolean.TRUE.equals(args.get("includePreflight"))) {
                final Set<RuntimeExportPreflightStage> animStages = EnumSet.of(
                        RuntimeExportPreflightStage.MOTION3,
                        RuntimeExportPreflightStage.EXP3,
                        RuntimeExportPreflightStage.POSE3,
                        RuntimeExportPreflightStage.USERDATA3,
                        RuntimeExportPreflightStage.FADE);
                final RuntimeExportPreflightOptions preflightOpts = new RuntimeExportPreflightOptions(
                        java.util.Optional.empty(),
                        animStages,
                        RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS,
                        RuntimeExportPreflightOptions.DEFAULT_MAX_TOTAL_TEXTURE_PIXELS,
                        RuntimeExportPreflightOptions.DEFAULT_MAX_TEXTURE_DIMENSION,
                        false,
                        java.util.Optional.empty(),
                        java.util.Optional.of(settings),
                        java.util.Optional.ofNullable(scene.guid()),
                        false,
                        settings.kinds().contains(RuntimeAnimationAssetKind.EXP3),
                        settings.kinds().contains(RuntimeAnimationAssetKind.POSE3),
                        settings.kinds().contains(RuntimeAnimationAssetKind.USERDATA3),
                        false,
                        false);
                final RuntimeExportPreflightReport preflightReport =
                        RuntimeExportPreflightEngine.evaluate(cubism, preflightOpts, () -> false);
                output.put("preflight", McpExportPreflightDomain.compactSummary(preflightReport));
            }
            synchronized (this) {
                if (closed) {
                    return error("UNAVAILABLE");
                }
                prune();
                while (plans.size() >= 16) {
                    plans.remove(plans.keySet().iterator().next());
                }
                plans.put(snapshotId, value);
            }
            return McpWriteResults.envelope(output);
        } catch (RuntimeException failure) {
            return error(code(failure));
        }
    }

    private synchronized Map<String, Object> start(final Map<String, Object> args) {
        if (closed) {
            return error("UNAVAILABLE");
        }
        final String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) {
            return error("SESSION_REQUIRED");
        }
        final Key key = new Key(session, (String) args.get("operationId"));
        final String fingerprint = McpWriteResults.digest(args);
        final Job prior = jobs.get(key);
        if (prior != null) {
            return fingerprint.equals(prior.fingerprint) ? output(prior) : error("OPERATION_ID_CONFLICT");
        }
        if (active != null) {
            return error("EXPORT_BUSY");
        }
        if (McpWriteResults.sessionEntryCount(jobs, Key::session, session) >= 128) {
            return error("RESULT_STORE_FULL");
        }
        final Job job = new Job(key, fingerprint, Map.copyOf(args));
        jobs.put(key, job);
        active = job;
        try {
            worker.execute(() -> perform(job));
        } catch (RejectedExecutionException unavailable) {
            finish(job, "NOT_WRITTEN", "WORKER_UNAVAILABLE");
        }
        return output(job);
    }

    private void perform(final Job job) {
        try {
            final Exported exported = McpRequestRegistry.inSession(
                    job.key.session,
                    () -> execution.ui(() -> {
                        check(job);
                        final Plan plan = get(job);
                        final CubismModel activeModel = cubism.model().active();
                        final AnimationDocument document = requireAnimationDocument();
                        final AnimationScene scene = McpAnimationExportSupport.resolveScene(document, plan.sceneGuid);
                        McpAnimationExportSupport.verifySource(document, scene, plan.source);
                        synchronized (this) {
                            check(job);
                            job.exportAdmitted = true;
                            job.phase = "EXPORTING";
                        }
                        final List<RuntimeAnimationAsset> assets =
                                RuntimeAnimationExporter.export(scene, activeModel, plan.settings);
                        McpAnimationExportSupport.verifySource(document, scene, plan.source);
                        synchronized (this) {
                            job.sourceVerified = true;
                            job.phase = "ENCODING";
                        }
                        return new Exported(plan, assets);
                    }));
            check(job);
            final McpAnimationExportSupport.Archive archive =
                    McpAnimationExportSupport.buildArchive(exported.assets, exported.plan);
            check(job);
            McpRequestRegistry.inSession(
                    job.key.session,
                    () -> execution.ui(() -> {
                        final Plan plan = get(job);
                        final AnimationDocument document = requireAnimationDocument();
                        final AnimationScene scene = McpAnimationExportSupport.resolveScene(document, plan.sceneGuid);
                        McpAnimationExportSupport.verifySource(document, scene, plan.source);
                        synchronized (this) {
                            check(job);
                            job.phase = "WRITE_PENDING";
                            job.lease = grants.consume(
                                    job.key.session, (String) job.request.get("grantId"), UserFileMode.WRITE, "zip");
                            check(job);
                            job.manifest = archive.manifest();
                            job.byteLength = archive.bytes().length;
                            job.sha256 = archive.sha256();
                            job.phase = "WRITING";
                            job.writeAdmitted = true;
                            final CompletionStage<UserFileWriteResult> stage;
                            try {
                                stage = Objects.requireNonNull(files.writeBytesAtomicBounded(
                                        job.lease.handle(), archive.bytes(), plan.maxArchiveBytes));
                            } catch (NoSuchMethodError unavailable) {
                                finish(job, "NOT_WRITTEN", "BOUNDED_WRITE_API_UNAVAILABLE");
                                return null;
                            } catch (RuntimeException failure) {
                                finish(job, "OUTCOME_UNKNOWN", "WRITE_SUBMISSION_UNKNOWN");
                                return null;
                            }
                            stage.whenComplete((result, failure) -> complete(job, result, failure));
                        }
                        return null;
                    }));
        } catch (CancellationException failure) {
            finish(job, "CANCELLED", "CANCELLED_BEFORE_WRITE");
        } catch (McpDomainSupport.Budget failure) {
            finish(job, "NOT_WRITTEN", "BUDGET_EXCEEDED");
        } catch (IOException failure) {
            finish(job, "NOT_WRITTEN", "ENCODING_FAILED");
        } catch (RuntimeException failure) {
            finish(
                    job,
                    job.writeAdmitted ? "OUTCOME_UNKNOWN" : "NOT_WRITTEN",
                    job.writeAdmitted ? "FILE_OUTCOME_UNKNOWN" : code(failure));
        }
    }

    AnimationDocument requireAnimationDocument() {
        final CubismModel activeModel = cubism.model().active();
        if (activeModel == null) {
            throw new NoActiveDocument();
        }
        final List<AnimationDocument> documents = activeModel.animationDocuments();
        if (documents.isEmpty()) {
            throw new NoAnimationDocument();
        }
        return documents.get(0);
    }

    private synchronized Plan get(final Job job) {
        check(job);
        prune();
        final Plan plan = plans.get(job.request.get("snapshotId"));
        if (plan == null || !plan.session.equals(job.key.session)) {
            throw new NoSuchElementException();
        }
        if (!plan.request.equals(job.request)) {
            throw new IllegalArgumentException();
        }
        return plan;
    }

    void prune() {
        final long now = clock.getAsLong();
        plans.values().removeIf(plan -> now - plan.created >= McpAtlasDomain.TTL);
        mediaHandler.pruneBefore(now, McpAtlasDomain.TTL);
        collectedHandler.pruneBefore(now, McpAtlasDomain.TTL);
    }

    boolean isClosed() {
        return closed;
    }

    EditorCommandService commands() {
        return commands;
    }

    McpExecutionBridge execution() {
        return execution;
    }

    McpFileGrantDomain grants() {
        return grants;
    }

    ExecutorService worker() {
        return worker;
    }

    LongSupplier clock() {
        return clock;
    }

    private synchronized void check(final Job job) {
        if (closed || job.cancelRequested || jobs.get(job.key) != job) {
            throw new CancellationException();
        }
    }

    private synchronized void complete(final Job job, final UserFileWriteResult result, final Throwable failure) {
        if (failure != null || result == null) {
            finish(job, "OUTCOME_UNKNOWN", "WRITE_COMPLETION_UNKNOWN");
        } else if (result.written()) {
            job.fileWriteConfirmed = true;
            finish(job, "WRITTEN", "ATOMIC_WRITE_REPORTED");
        } else {
            finish(job, "NOT_WRITTEN", result.error().orElseThrow().code().name());
        }
    }

    private void finish(final Job job, final String outcome, final String code) {
        final McpJobEvent event;
        synchronized (this) {
            if (job.completedAt != null) {
                return;
            }
            job.outcome = outcome;
            job.code = code;
            job.phase = "TERMINAL";
            job.completedAt = Instant.now().toString();
            job.request = null;
            if (job.lease != null) {
                job.lease.close();
                job.lease = null;
            }
            if (active == job) {
                active = null;
            }
            job.completed.complete(null);
            event = new McpJobEvent(
                    job.key.session,
                    "export.animation",
                    job.key.id,
                    job.outcome,
                    job.code,
                    "WRITTEN".equals(job.outcome));
        }
        emitJobEvent(event);
    }

    void emitJobEvent(final McpJobEvent event) {
        if (event == null || event.sessionId().isBlank()) return;
        try {
            jobObserver.accept(event);
        } catch (RuntimeException ignored) {
            // Never let notification listeners disrupt animation export completion.
        }
    }

    private Map<String, Object> result(final Map<String, Object> args) {
        final int awaitTimeoutMs;
        try {
            awaitTimeoutMs = McpJobAwait.parseTimeoutMs(args);
        } catch (IllegalArgumentException invalid) {
            return error("INVALID_ARGUMENT");
        }
        final Key key = new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId"));
        final Job job;
        synchronized (this) {
            if (closed) {
                return error("UNAVAILABLE");
            }
            job = jobs.get(key);
            if (job == null) {
                return error("NOT_FOUND");
            }
            if (awaitTimeoutMs <= 0 || job.completed.isDone()) {
                return output(job);
            }
        }
        McpJobAwait.await(job.completed, awaitTimeoutMs);
        synchronized (this) {
            if (closed) {
                return error("UNAVAILABLE");
            }
            final Job current = jobs.get(key);
            return current == null ? error("NOT_FOUND") : output(current);
        }
    }

    private synchronized Map<String, Object> cancel(final Map<String, Object> args) {
        if (closed) {
            return error("UNAVAILABLE");
        }
        final Job job = jobs.get(new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId")));
        if (job == null) {
            return error("NOT_FOUND");
        }
        if (job.completedAt == null) {
            job.cancelRequested = true;
        }
        return output(job);
    }

    /**
     * Handles drop session.
     *
     * @param session the session
     */
    public synchronized void dropSession(final String session) {
        plans.values().removeIf(plan -> plan.session.equals(session));
        mediaHandler.dropSession(session);
        collectedHandler.dropSession(session);
        jobs.entrySet().removeIf(entry -> {
            if (!entry.getKey().session.equals(session)) {
                return false;
            }
            entry.getValue().cancelRequested = true;
            entry.getValue().completed.complete(null);
            return true;
        });
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        plans.clear();
        mediaHandler.closeAll();
        collectedHandler.closeAll();
        jobs.values().forEach(job -> {
            job.cancelRequested = true;
            job.completed.complete(null);
        });
        worker.shutdown();
    }

    static Map<String, Object> summarizeCollectedSource(final AnimationDocument document) {
        return McpAnimationCollectedExportHandler.summarizeCollectedSource(document);
    }

    static void verifyCollectedSource(final AnimationDocument document, final Map<String, Object> expected) {
        McpAnimationCollectedExportHandler.verifyCollectedSource(document, expected);
    }

    static EditorCollectedAnimationExportOptions parseCollectedOptions(final boolean archiveAsZip, final Object raw) {
        return McpAnimationCollectedExportHandler.parseCollectedOptions(archiveAsZip, raw);
    }

    private synchronized Map<String, Object> output(final Job job) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", Set.of("RUNNING", "WRITTEN").contains(job.outcome));
        out.put("operationId", job.key.id);
        out.put("phase", job.phase);
        out.put("outcome", job.outcome);
        out.put("code", job.code);
        out.put("startedAt", job.startedAt);
        out.put("completedAt", job.completedAt);
        out.put("exportAdmitted", job.exportAdmitted);
        out.put("writeAdmitted", job.writeAdmitted);
        out.put("cancelRequested", job.cancelRequested);
        out.put("sourceStateVerified", job.sourceVerified);
        out.put("fileWriteConfirmed", job.fileWriteConfirmed);
        out.put("archiveBytes", job.byteLength);
        out.put("archiveSha256", job.sha256);
        out.put("manifest", job.manifest);
        return McpWriteResults.envelope(out);
    }

    static Map<String, Object> error(final String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }

    static String code(final RuntimeException failure) {
        if (failure instanceof NoActiveDocument) return "NO_ACTIVE_DOCUMENT";
        if (failure instanceof NoAnimationDocument) return "NO_ANIMATION_DOCUMENT";
        if (failure instanceof CubismEditorApiUnavailableException) return "UNAVAILABLE";
        return McpDomainSupport.errorCode(failure, "EXPORT_ADMISSION_OR_EXECUTION_FAILED");
    }

    record Plan(
            String session,
            String sceneGuid,
            Map<String, Object> source,
            String sourceHash,
            RuntimeAnimationExportSettings settings,
            int maxArchiveBytes,
            Map<String, Object> request,
            long created) {}

    record Exported(Plan plan, List<RuntimeAnimationAsset> assets) {}

    record Key(String session, String id) {}

    static final class NoActiveDocument extends RuntimeException {}

    static final class NoAnimationDocument extends RuntimeException {}

    static final class Job {
        final Key key;
        final String fingerprint;
        final String startedAt = Instant.now().toString();
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        Map<String, Object> request;
        Map<String, Object> manifest;
        String phase = "QUEUED";
        String outcome = "RUNNING";
        String code = "QUEUED";
        String completedAt;
        String sha256;
        Integer byteLength;
        boolean exportAdmitted;
        boolean writeAdmitted;
        boolean cancelRequested;
        boolean sourceVerified;
        boolean fileWriteConfirmed;
        McpFileGrantDomain.Lease lease;

        Job(final Key key, final String fingerprint, final Map<String, Object> request) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.request = request;
        }
    }
}

package dev.turboism.plugin.mcp.domain.session.export;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.atlas.McpAtlasDomain;
import dev.turboism.plugin.mcp.geometry.quality.McpAtlasLayout;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpMocPackage;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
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
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.core.*;
import dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityHandling;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityReport;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightReport;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.ui.*;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Official export, Core inspection and single-file authorized atomic package jobs. */
public final class McpMocExportDomain implements AutoCloseable {
    /** Cross-package constant or field for cancel. */
    public static final String PLAN = "turboism.export.moc.plan",
            EXECUTE = "turboism.export.moc.execute",
            RESULT = "turboism.export.moc.result",
            CANCEL = "turboism.export.moc.cancel";

    private final CubismFacade cubism;
    private final UserFileAccessService files;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final LongSupplier clock;
    private final Map<String, Plan> plans = new LinkedHashMap<>();
    private final McpAsyncJobCoordinator<Job> coordinator;
    private Job active;

    /**
     * Creates a new {@code McpMocExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param context the context
     */
    public McpMocExportDomain(
            CubismFacade cubism,
            UserFileAccessService files,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, files, grants, execution, context, event -> {});
    }

    /**
     * Creates a new {@code McpMocExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param context the context
     * @param jobObserver the job observer
     */
    public McpMocExportDomain(
            CubismFacade cubism,
            UserFileAccessService files,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            Consumer<McpJobEvent> jobObserver) {
        this(
                cubism,
                files,
                grants,
                execution,
                context,
                System::nanoTime,
                Executors.newSingleThreadExecutor(task -> {
                    var thread = new Thread(task, "turboism-mcp-moc-package");
                    thread.setDaemon(true);
                    return thread;
                }),
                jobObserver);
    }

    /**
     * Creates a new {@code McpMocExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param context the context
     * @param clock the clock
     * @param worker the worker
     */
    public McpMocExportDomain(
            CubismFacade cubism,
            UserFileAccessService files,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock,
            ExecutorService worker) {
        this(cubism, files, grants, execution, context, clock, worker, event -> {});
    }

    /**
     * Creates a new {@code McpMocExportDomain} instance.
     *
     * @param cubism the cubism
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     * @param context the context
     * @param clock the clock
     * @param worker the worker
     * @param jobObserver the job observer
     */
    public McpMocExportDomain(
            CubismFacade cubism,
            UserFileAccessService files,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            LongSupplier clock,
            ExecutorService worker,
            Consumer<McpJobEvent> jobObserver) {
        this.cubism = Objects.requireNonNull(cubism);
        this.files = Objects.requireNonNull(files);
        this.grants = Objects.requireNonNull(grants);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
        this.clock = Objects.requireNonNull(clock);
        this.coordinator = new McpAsyncJobCoordinator<>(
                this,
                worker,
                jobObserver,
                this::output,
                session -> plans.values().removeIf(plan -> plan.session.equals(session)),
                plans::clear);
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
                        McpMocExportSchemas.definition(PLAN),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.moc-export.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "moc_package_plan",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Read bounded source atlas metadata and history; no native export, Core inspection or grant consumption. Export admission remains unchecked."))),
                        execution,
                        this::plan),
                McpRegisteredTool.typed(
                        McpMocExportSchemas.definition(EXECUTE),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.moc-export.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "authorized_moc_package_job",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Native MOC3 export and Core consistency inspection, bounded PNG/normalized model3/manifest ZIP to a same-session authorized WRITE target. Not model authoring/Undo; actual Runtime admission is authoritative."))),
                        execution,
                        this::start),
                McpRegisteredTool.typed(
                        McpMocExportSchemas.definition(RESULT),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.moc-export.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "result",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads status and summary for a MOC3 export package job"))),
                        execution,
                        this::result),
                McpRegisteredTool.typed(
                        McpMocExportSchemas.definition(CANCEL),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.moc-export.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "cancel",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Requests cancellation of a MOC3 export package job"))),
                        execution,
                        this::cancel)));
    }

    private Map<String, Object> plan(Map<String, Object> args) {
        try {
            var current = context.get();
            if (!Objects.equals(args.get("documentId"), current.binding().get("documentId"))
                    || !Objects.equals(args.get("modelId"), current.binding().get("modelId")))
                throw new McpDomainSupport.Stale();
            String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) return error("SESSION_REQUIRED");
            String operation = McpDomainSupport.text(args.get("operationId"), 128),
                    grant = McpDomainSupport.text(args.get("grantId"), 128);
            boolean includePhysics = Boolean.TRUE.equals(args.get("includePhysics"));
            boolean usePhysicsSimulator = includePhysics && args.containsKey("includePhysicsFps");
            boolean includePhysicsFps = !Boolean.FALSE.equals(args.get("includePhysicsFps"));
            boolean includeUserData = Boolean.TRUE.equals(args.get("includeUserData"));
            boolean includeHitAreas = Boolean.TRUE.equals(args.get("includeHitAreas"));
            boolean includePose = Boolean.TRUE.equals(args.get("includePose"));
            double poseFadeInTime = parseFadeTime(args.get("poseFadeInTime"), 0.5);
            var poseGroups = parsePoseGroups(args.get("poseGroups"));
            var expressions = parseExpressions(args.get("expressions"));
            boolean failOnFidelityLoss = Boolean.TRUE.equals(args.get("failOnFidelityLoss"));
            int maxAllowedFidelityRank = parseMaxAllowedFidelityRank(args.get("maxAllowedFidelityHandling"));
            var settings = McpMocPackage.settings(
                    args.get("settings"), includePhysics && !usePhysicsSimulator, includeUserData, includeHitAreas);
            var raw = (Map<?, ?>) args.get("budgets");
            var budget = new McpMocPackage.Budgets(
                    ((Number) raw.get("maxMocBytes")).intValue(),
                    ((Number) raw.get("maxArchiveBytes")).intValue(),
                    ((Number) raw.get("maxTotalPixels")).longValue());
            var source = source(current, budget);
            if (settings.exportType().orElse(CubismMocExportType.SDK) == CubismMocExportType.NIZIMA) {
                var docFile = cubism.activeModelDocument().flatMap(DocumentSnapshot::filePath);
                if (docFile.isEmpty()
                        || !docFile.get().toString().toLowerCase(Locale.ROOT).endsWith(".cmo3")) {
                    return error("SOURCE_CMO3_UNAVAILABLE");
                }
                validateNizimaPlanPixelBudget(source, settings, budget);
            }
            var core = cubism.coreRuntime();
            if (!core.isAvailable() || !core.capabilities().mocInspection()) throw new UnsupportedOperationException();
            if (usePhysicsSimulator) {
                var simulator = cubism.physicsSimulator();
                if (simulator == null
                        || simulator == dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable()) {
                    throw new UnsupportedOperationException();
                }
            }
            verify(current.binding(), source, budget);
            String id = UUID.randomUUID().toString();
            var request = Map.<String, Object>of(
                    "operationId",
                    operation,
                    "snapshotId",
                    id,
                    "grantId",
                    grant,
                    "writePolicy",
                    "REPLACE_AUTHORIZED_FILE");
            var value = new Plan(
                    session,
                    current.binding(),
                    source,
                    settings,
                    includePhysics,
                    usePhysicsSimulator,
                    includePhysicsFps,
                    includePose,
                    poseFadeInTime,
                    poseGroups,
                    expressions,
                    failOnFidelityLoss,
                    maxAllowedFidelityRank,
                    budget,
                    request,
                    clock.getAsLong());
            final var output = new LinkedHashMap<String, Object>();
            output.put("ok", true);
            output.put("snapshotId", id);
            output.put("sourceState", current.binding());
            output.put("source", source);
            output.put("sourceHash", McpWriteResults.digest(source));
            output.put("settings", McpMocPackage.project(settings));
            output.put("executeRequest", request);
            output.put("writeAdmission", "NOT_CHECKED");
            output.put("fullCharacterDelivery", false);
            if (Boolean.TRUE.equals(args.get("includePreflight"))) {
                final RuntimeExportPreflightOptions preflightOpts = new RuntimeExportPreflightOptions(
                        settings.targetFormat(),
                        Set.of(),
                        RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS,
                        budget.pixels(),
                        RuntimeExportPreflightOptions.DEFAULT_MAX_TEXTURE_DIMENSION,
                        false,
                        Optional.of(settings),
                        Optional.empty(),
                        Optional.empty(),
                        includePhysics || settings.includePhysicsJson(),
                        !expressions.isEmpty(),
                        includePose,
                        settings.includeUserDataJson(),
                        settings.includeHitAreas(),
                        settings.includeArtMeshDisplayInfo());
                final RuntimeExportPreflightReport preflightReport =
                        RuntimeExportPreflightEngine.evaluate(cubism, preflightOpts, () -> false);
                output.put("preflight", McpExportPreflightDomain.compactSummary(preflightReport));
            }
            McpAtlasLayout.budget(output);
            synchronized (this) {
                if (coordinator.isClosed()) return error("UNAVAILABLE");
                prune();
                while (plans.size() >= 16)
                    plans.remove(plans.keySet().iterator().next());
                plans.put(id, value);
            }
            return McpWriteResults.envelope(output);
        } catch (RuntimeException failure) {
            return error(code(failure));
        }
    }

    private synchronized Map<String, Object> start(Map<String, Object> args) {
        if (coordinator.isClosed()) return error("UNAVAILABLE");
        String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) return error("SESSION_REQUIRED");
        var key = new McpAsyncJobCoordinator.JobKey(session, (String) args.get("operationId"));
        String fingerprint = McpWriteResults.digest(args);
        var prior = coordinator.get(key);
        if (prior != null)
            return fingerprint.equals(prior.fingerprint) ? output(prior) : error("OPERATION_ID_CONFLICT");
        if (active != null) return error("EXPORT_BUSY");
        if (coordinator.sessionJobCount(session) >= 128) return error("RESULT_STORE_FULL");
        var job = new Job(key, fingerprint, Map.copyOf(args));
        coordinator.put(key, job);
        active = job;
        try {
            coordinator.execute(() -> perform(job));
        } catch (RejectedExecutionException unavailable) {
            finish(job, "NOT_WRITTEN", "WORKER_UNAVAILABLE");
        }
        return output(job);
    }

    private void perform(Job job) {
        try {
            var exported = McpRequestRegistry.inSession(
                    job.key.session(),
                    () -> execution.ui(() -> {
                        check(job);
                        var plan = get(job);
                        verify(plan.binding, plan.source, plan.budget);
                        var core = cubism.coreRuntime();
                        if (!core.isAvailable() || !core.capabilities().mocInspection())
                            throw new UnsupportedOperationException();
                        synchronized (this) {
                            check(job);
                            job.exportAdmitted = true;
                            job.phase = "EXPORTING";
                        }
                        var model = context.get().model();
                        var preExportFormat =
                                plan.settings.targetFormat().orElseGet(() -> resolveTargetFormatFromModel(model));
                        var fidelityReport = RuntimeExportPreflightEngine.scanFidelity(
                                model,
                                preExportFormat,
                                () -> Thread.currentThread().isInterrupted());
                        enforceFidelityPolicy(plan, fidelityReport);
                        var export = model.exportMoc(plan.settings);
                        if (!export.settings().equals(plan.settings)) throw new IllegalArgumentException();
                        var moc = export.moc3();
                        if (moc.length > plan.budget.mocBytes()) throw new McpDomainSupport.Budget();
                        validateTextures(export, plan.source, plan.budget);
                        var info = core.mocInspector().inspect(MocData.copyOf(moc));
                        validateMocInfo(info, plan.settings.targetFormat());
                        if (plan.settings.targetFormat().isEmpty()) {
                            var actualFormat = mocFormatFromVersion(info.version());
                            if (actualFormat != preExportFormat) {
                                fidelityReport = RuntimeExportPreflightEngine.scanFidelity(
                                        model,
                                        actualFormat,
                                        () -> Thread.currentThread().isInterrupted());
                                enforceFidelityPolicy(plan, fidelityReport);
                            }
                        }
                        String physicsJson = null;
                        if (plan.usePhysicsSimulator) {
                            var simulator = cubism.physicsSimulator();
                            if (simulator == null
                                    || simulator
                                            == dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable()) {
                                throw new UnsupportedOperationException();
                            }
                            var exportedPhysics = simulator.exportPhysicsJson(plan.includePhysicsFps);
                            if (exportedPhysics == null || !exportedPhysics.available())
                                throw new UnsupportedOperationException();
                            physicsJson = exportedPhysics.jsonContent();
                        } else if (plan.includePhysics) {
                            physicsJson = export.physicsJson().orElse(null);
                        }
                        var expressionJsons = new LinkedHashMap<String, String>();
                        for (var spec : plan.expressions) {
                            String expJson =
                                    model.exportExpressionJson(spec.fadeInTime, spec.fadeOutTime, spec.parameters);
                            if (expJson == null || expJson.isBlank()) {
                                throw new IllegalArgumentException("Expression JSON must not be blank");
                            }
                            expressionJsons.put(spec.name, expJson);
                        }
                        String poseJson = null;
                        if (plan.includePose) {
                            poseJson = model.exportPoseJson(plan.poseFadeInTime, plan.poseGroups);
                            if (poseJson == null || poseJson.isBlank()) {
                                throw new IllegalArgumentException("Pose JSON must not be blank");
                            }
                        }
                        verify(plan.binding, plan.source, plan.budget);
                        synchronized (this) {
                            job.sourceVerified = true;
                            job.phase = "ENCODING";
                        }
                        return new Exported(
                                plan,
                                export,
                                info.version(),
                                new McpMocPackage.BundledAssets(physicsJson, expressionJsons, poseJson),
                                fidelityReport);
                    }));
            check(job);
            var archive = McpMocPackage.build(
                    exported.export,
                    exported.plan.budget,
                    exported.plan.binding,
                    McpWriteResults.digest(exported.plan.source),
                    exported.mocVersion,
                    exported.assets.physicsJson(),
                    exported.assets.expressions(),
                    exported.assets.poseJson(),
                    exported.fidelityReport);
            check(job);
            McpRequestRegistry.inSession(
                    job.key.session(),
                    () -> execution.ui(() -> {
                        var plan = get(job);
                        verify(plan.binding, plan.source, plan.budget);
                        synchronized (this) {
                            check(job);
                            job.phase = "WRITE_PENDING";
                            job.lease = grants.consume(
                                    job.key.session(), (String) job.request.get("grantId"), UserFileMode.WRITE, "zip");
                            // Grant consumption cannot stop an admitted file operation. Serialize final cancellation
                            // with actual submission and retain the lease/global slot until real completion.
                            check(job);
                            job.manifest = archive.manifest();
                            job.byteLength = archive.bytes().length;
                            job.sha256 = archive.sha256();
                            job.phase = "WRITING";
                            job.writeAdmitted = true;
                            CompletionStage<UserFileWriteResult> stage;
                            try {
                                stage = Objects.requireNonNull(files.writeBytesAtomicBounded(
                                        job.lease.handle(), archive.bytes(), plan.budget.archiveBytes()));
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
        } catch (McpMocPackage.Budget | McpDomainSupport.Budget failure) {
            finish(job, "NOT_WRITTEN", "BUDGET_EXCEEDED");
        } catch (InvalidMoc failure) {
            finish(job, "NOT_WRITTEN", "MOC_VALIDATION_FAILED");
        } catch (FidelityPolicyViolation failure) {
            finish(job, "NOT_WRITTEN", "FIDELITY_LOSS_REJECTED");
        } catch (IOException failure) {
            finish(job, "NOT_WRITTEN", "ENCODING_FAILED");
        } catch (RuntimeException failure) {
            finish(
                    job,
                    job.writeAdmitted ? "OUTCOME_UNKNOWN" : "NOT_WRITTEN",
                    job.writeAdmitted ? "FILE_OUTCOME_UNKNOWN" : code(failure));
        }
    }

    private static void validateMocInfo(MocInfo info, Optional<CubismMocFormat> targetFormat) {
        if (info == null
                || info.version() == null
                || info.version() == MocVersion.UNKNOWN
                || info.consistency() != MocConsistency.CONSISTENT) {
            throw new InvalidMoc();
        }
        if (targetFormat.isPresent() && info.version() != expectedMocVersion(targetFormat.get())) {
            throw new InvalidMoc();
        }
    }

    private static MocVersion expectedMocVersion(CubismMocFormat format) {
        return switch (format) {
            case V3_00_00 -> MocVersion.V3_0;
            case V3_03_00 -> MocVersion.V3_3;
            case V4_00_00 -> MocVersion.V4_0;
            case V4_02_00 -> MocVersion.V4_2;
            case V5_00_00 -> MocVersion.V5_0;
            case V5_03_00 -> MocVersion.V5_3;
        };
    }

    private static CubismMocFormat mocFormatFromVersion(MocVersion version) {
        return switch (version) {
            case V3_0 -> CubismMocFormat.V3_00_00;
            case V3_3 -> CubismMocFormat.V3_03_00;
            case V4_0 -> CubismMocFormat.V4_00_00;
            case V4_2 -> CubismMocFormat.V4_02_00;
            case V5_0 -> CubismMocFormat.V5_00_00;
            case V5_3 -> CubismMocFormat.V5_03_00;
            case UNKNOWN -> throw new InvalidMoc();
        };
    }

    private static CubismMocFormat resolveTargetFormatFromModel(CubismModel model) {
        try {
            var configured = model.targetVersion();
            if (configured != null && configured.isPresent()) {
                return switch (configured.orElseThrow()) {
                    case CUBISM_3_0 -> CubismMocFormat.V3_00_00;
                    case CUBISM_3_3 -> CubismMocFormat.V3_03_00;
                    case CUBISM_4_0 -> CubismMocFormat.V4_00_00;
                    case CUBISM_4_2 -> CubismMocFormat.V4_02_00;
                    case CUBISM_5_0 -> CubismMocFormat.V5_00_00;
                    case CUBISM_5_3, LATEST_NO_SDK -> CubismMocFormat.V5_03_00;
                };
            }
        } catch (UnsupportedOperationException ignored) {
            // Fall through to V5_03_00 default before Core inspection confirms exact version.
        }
        return CubismMocFormat.V5_03_00;
    }

    private static int parseMaxAllowedFidelityRank(Object raw) {
        if (raw == null) {
            return RuntimeExportFidelityHandling.DROPPED.severityRank();
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("maxAllowedFidelityHandling must be a non-blank string");
        }
        String normalized = text.trim().toLowerCase(Locale.ROOT);
        if ("none".equals(normalized)) {
            return 0;
        }
        return RuntimeExportFidelityHandling.fromId(normalized).severityRank();
    }

    private static void enforceFidelityPolicy(Plan plan, RuntimeExportFidelityReport report) {
        if (plan.failOnFidelityLoss && !report.isLossless()) {
            throw new FidelityPolicyViolation();
        }
        int maxRank = plan.maxAllowedFidelityRank;
        for (var loss : report.losses()) {
            if (loss.handling().severityRank() > maxRank) {
                throw new FidelityPolicyViolation();
            }
        }
    }

    private static void validateNizimaPlanPixelBudget(
            Map<String, Object> source, CubismMocExportSettings settings, McpMocPackage.Budgets budget) {
        var rows = (List<?>) source.get("atlases");
        int mainScale = settings.textureScale();
        int previewScale = settings.nizimaPreviewTextureScale();
        long combinedPixels = 0;
        for (Object rowObj : rows) {
            var row = (Map<?, ?>) rowObj;
            int width = ((Number) row.get("width")).intValue();
            int height = ((Number) row.get("height")).intValue();
            int mainWidth = width / mainScale;
            int mainHeight = height / mainScale;
            int previewWidth = width / previewScale;
            int previewHeight = height / previewScale;
            if (mainWidth < 1 || mainHeight < 1 || previewWidth < 1 || previewHeight < 1) {
                throw new IllegalArgumentException();
            }
            combinedPixels += (long) mainWidth * mainHeight + (long) previewWidth * previewHeight;
            if (combinedPixels > budget.pixels() || combinedPixels > McpMocPackage.MAX_PIXELS) {
                throw new McpDomainSupport.Budget();
            }
        }
    }

    private static void validateTextures(
            CubismMocExport export, Map<String, Object> source, McpMocPackage.Budgets budget) {
        var rows = (List<?>) source.get("atlases");
        if (export.textures().size() != rows.size()) throw new IllegalArgumentException();
        int scale = export.settings().textureScale();
        long pixels = 0;
        for (int i = 0; i < rows.size(); i++) {
            var row = (Map<?, ?>) rows.get(i);
            var texture = export.textures().get(i);
            int expectedWidth = ((Number) row.get("width")).intValue() / scale;
            int expectedHeight = ((Number) row.get("height")).intValue() / scale;
            if (expectedWidth < 1
                    || expectedHeight < 1
                    || texture.width() != expectedWidth
                    || texture.height() != expectedHeight) {
                throw new IllegalArgumentException();
            }
            pixels += (long) texture.width() * texture.height();
        }
        if (export.settings().exportType().orElse(CubismMocExportType.SDK) == CubismMocExportType.NIZIMA) {
            var nizimaBundle = export.nizimaBundle().orElseThrow(IllegalArgumentException::new);
            var previewTextures = nizimaBundle.previewTextures();
            if (previewTextures.size() != rows.size()) throw new IllegalArgumentException();
            int previewScale = export.settings().nizimaPreviewTextureScale();
            for (int i = 0; i < rows.size(); i++) {
                var row = (Map<?, ?>) rows.get(i);
                var texture = previewTextures.get(i);
                int expectedWidth = ((Number) row.get("width")).intValue() / previewScale;
                int expectedHeight = ((Number) row.get("height")).intValue() / previewScale;
                if (expectedWidth < 1
                        || expectedHeight < 1
                        || texture.width() != expectedWidth
                        || texture.height() != expectedHeight) {
                    throw new IllegalArgumentException();
                }
                pixels += (long) texture.width() * texture.height();
            }
        }
        if (pixels > budget.pixels() || pixels > McpMocPackage.MAX_PIXELS) throw new McpDomainSupport.Budget();
    }

    private Map<String, Object> source(McpStoredAuthoringDomain.Context current, McpMocPackage.Budgets budget) {
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            McpDomainSupport.text(current.binding().get(key), 4096);
        var atlases = current.model().textures().textureAtlases();
        if (atlases.isEmpty()) throw new EmptyAtlas();
        if (atlases.size() > 32) throw new McpDomainSupport.Budget();
        var rows = new ArrayList<Map<String, Object>>();
        var ids = new HashSet<String>();
        long pixels = 0;
        for (var atlas : atlases) {
            String id = McpDomainSupport.text(atlas.id().value(), 4096);
            if (!ids.add(id)) throw new IllegalArgumentException();
            int width = atlas.width(), height = atlas.height();
            if (width < 1
                    || height < 1
                    || width > 8192
                    || height > 8192
                    || (long) width * height > CubismExportTexture.MAX_PIXELS) throw new McpDomainSupport.Budget();
            pixels += (long) width * height;
            if (pixels > budget.pixels() || pixels > McpMocPackage.MAX_PIXELS) throw new McpDomainSupport.Budget();
            rows.add(Map.of(
                    "id",
                    id,
                    "name",
                    McpDomainSupport.text(atlas.name(), 128),
                    "width",
                    width,
                    "height",
                    height,
                    "atlasVersion",
                    atlas.atlasVersion(),
                    "modelImageCount",
                    atlas.modelImageCount()));
        }
        var source = Map.<String, Object>of("atlases", List.copyOf(rows), "totalPixels", pixels);
        McpAtlasLayout.budget(source);
        return source;
    }

    private void verify(Map<String, Object> binding, Map<String, Object> expected, McpMocPackage.Budgets budget) {
        var current = context.get();
        if (!binding.equals(current.binding())
                || !expected.equals(source(current, budget))
                || !binding.equals(context.get().binding())) throw new McpDomainSupport.Stale();
    }

    private synchronized Plan get(Job job) {
        check(job);
        prune();
        var plan = plans.get(job.request.get("snapshotId"));
        if (plan == null || !plan.session.equals(job.key.session())) throw new NoSuchElementException();
        if (!plan.request.equals(job.request)) throw new IllegalArgumentException();
        return plan;
    }

    private void prune() {
        plans.values().removeIf(plan -> clock.getAsLong() - plan.created >= McpAtlasDomain.TTL);
    }

    private synchronized void check(Job job) {
        if (coordinator.isStopped(job.key, job)) throw new CancellationException();
    }

    private synchronized void complete(Job job, UserFileWriteResult result, Throwable failure) {
        if (failure != null || result == null) finish(job, "OUTCOME_UNKNOWN", "WRITE_COMPLETION_UNKNOWN");
        else if (result.written()) {
            job.fileWriteConfirmed = true;
            finish(job, "WRITTEN", "ATOMIC_WRITE_REPORTED");
        } else finish(job, "NOT_WRITTEN", result.error().orElseThrow().code().name());
    }

    private void finish(Job job, String outcome, String code) {
        final McpJobEvent event;
        synchronized (this) {
            if (job.completedAt != null) return;
            job.outcome = outcome;
            job.code = code;
            job.phase = "TERMINAL";
            job.completedAt = Instant.now().toString();
            job.request = null;
            if (job.lease != null) {
                job.lease.close();
                job.lease = null;
            }
            if (active == job) active = null;
            job.completed.complete(null);
            event = new McpJobEvent(
                    job.key.session(),
                    "export.moc",
                    job.key.id(),
                    job.outcome,
                    job.code,
                    "WRITTEN".equals(job.outcome));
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

    private synchronized Map<String, Object> output(Job job) {
        var out = new LinkedHashMap<String, Object>();
        out.put("ok", Set.of("RUNNING", "WRITTEN").contains(job.outcome));
        out.put("operationId", job.key.id());
        out.put("phase", job.phase);
        out.put("outcome", job.outcome);
        out.put("code", job.code);
        out.put("startedAt", job.startedAt);
        out.put("completedAt", job.completedAt);
        out.put("exportAdmitted", job.exportAdmitted);
        out.put("writeAdmitted", job.writeAdmitted);
        out.put("cancelRequested", job.cancelRequested);
        out.put("hostCancellationConfirmed", false);
        out.put("sourceStateVerified", job.sourceVerified);
        out.put("sourceVerificationScope", "HISTORY_AND_ATLAS_METADATA");
        out.put("fileWriteConfirmed", job.fileWriteConfirmed);
        out.put("archiveBytes", job.byteLength);
        out.put("archiveSha256", job.sha256);
        out.put("manifest", job.manifest);
        out.put("fileReadbackVerified", false);
        out.put("playerLoadVerified", false);
        out.put("fullCharacterDelivery", false);
        return McpWriteResults.envelope(out);
    }

    private static Map<String, Object> error(String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }

    private static String code(RuntimeException failure) {
        if (failure instanceof McpAtlasLayout.Budget) return "BUDGET_EXCEEDED";
        if (failure instanceof EmptyAtlas) return "NO_TEXTURE_ATLAS";
        if (failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) return "UNAVAILABLE";
        return McpDomainSupport.errorCode(failure, "EXPORT_ADMISSION_OR_EXECUTION_FAILED");
    }

    private static double parseFadeTime(Object raw, double defaultValue) {
        if (raw == null) return defaultValue;
        if (!(raw instanceof Number n)) throw new IllegalArgumentException();
        double v = n.doubleValue();
        if (!Double.isFinite(v) || v < 0.0 || v > 3600.0) throw new IllegalArgumentException();
        return v;
    }

    private static List<List<RuntimeAnimationExportSettings.PosePart>> parsePoseGroups(Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> groups) || groups.size() > 64) throw new IllegalArgumentException();
        var parsed = new ArrayList<List<RuntimeAnimationExportSettings.PosePart>>(groups.size());
        for (Object groupObj : groups) {
            if (!(groupObj instanceof List<?> group) || group.isEmpty() || group.size() > 64) {
                throw new IllegalArgumentException();
            }
            var parts = new ArrayList<RuntimeAnimationExportSettings.PosePart>(group.size());
            for (Object partObj : group) {
                if (!(partObj instanceof Map<?, ?> partMap)) throw new IllegalArgumentException();
                String id = McpDomainSupport.text(partMap.get("id"), 128);
                var links = new ArrayList<String>();
                Object rawLinks = partMap.get("link");
                if (rawLinks != null) {
                    if (!(rawLinks instanceof List<?> linkList) || linkList.size() > 64) {
                        throw new IllegalArgumentException();
                    }
                    for (Object linkObj : linkList) {
                        links.add(McpDomainSupport.text(linkObj, 128));
                    }
                }
                parts.add(new RuntimeAnimationExportSettings.PosePart(id, links));
            }
            parsed.add(List.copyOf(parts));
        }
        return List.copyOf(parsed);
    }

    private static List<ExpressionSpec> parseExpressions(Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list) || list.size() > 64) throw new IllegalArgumentException();
        var seen = new HashSet<String>();
        var parsed = new ArrayList<ExpressionSpec>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) throw new IllegalArgumentException();
            if (!(map.get("name") instanceof String rawName)) throw new IllegalArgumentException();
            String name = McpMocPackage.validateExpressionName(rawName);
            if (!seen.add(name)) throw new IllegalArgumentException("Duplicate expression name: " + name);
            double fadeIn = parseFadeTime(map.get("fadeInTime"), 0.5);
            double fadeOut = parseFadeTime(map.get("fadeOutTime"), 0.5);
            var params = new ArrayList<RuntimeAnimationExportSettings.ExpressionParameter>();
            Object rawParams = map.get("parameters");
            if (rawParams != null) {
                if (!(rawParams instanceof List<?> paramList) || paramList.size() > 256) {
                    throw new IllegalArgumentException();
                }
                for (Object paramObj : paramList) {
                    if (!(paramObj instanceof Map<?, ?> paramMap)) throw new IllegalArgumentException();
                    String id = McpDomainSupport.text(paramMap.get("id"), 128);
                    if (!(paramMap.get("value") instanceof Number n) || !Double.isFinite(n.doubleValue())) {
                        throw new IllegalArgumentException();
                    }
                    if (!(paramMap.get("blend") instanceof String blend)) throw new IllegalArgumentException();
                    params.add(new RuntimeAnimationExportSettings.ExpressionParameter(id, n.doubleValue(), blend));
                }
            }
            parsed.add(new ExpressionSpec(name, fadeIn, fadeOut, List.copyOf(params)));
        }
        return List.copyOf(parsed);
    }

    private record ExpressionSpec(
            String name,
            double fadeInTime,
            double fadeOutTime,
            List<RuntimeAnimationExportSettings.ExpressionParameter> parameters) {}

    private record Plan(
            String session,
            Map<String, Object> binding,
            Map<String, Object> source,
            CubismMocExportSettings settings,
            boolean includePhysics,
            boolean usePhysicsSimulator,
            boolean includePhysicsFps,
            boolean includePose,
            double poseFadeInTime,
            List<List<RuntimeAnimationExportSettings.PosePart>> poseGroups,
            List<ExpressionSpec> expressions,
            boolean failOnFidelityLoss,
            int maxAllowedFidelityRank,
            McpMocPackage.Budgets budget,
            Map<String, Object> request,
            long created) {}

    private record Exported(
            Plan plan,
            CubismMocExport export,
            MocVersion mocVersion,
            McpMocPackage.BundledAssets assets,
            RuntimeExportFidelityReport fidelityReport) {}

    private static class EmptyAtlas extends RuntimeException {}

    private static class InvalidMoc extends RuntimeException {}

    private static class FidelityPolicyViolation extends RuntimeException {}

    private static final class Job implements McpAsyncJobState {
        final McpAsyncJobCoordinator.JobKey key;
        final String fingerprint, startedAt = Instant.now().toString();
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        Map<String, Object> request, manifest;
        String phase = "QUEUED", outcome = "RUNNING", code = "QUEUED", completedAt, sha256;
        Integer byteLength;
        boolean exportAdmitted, writeAdmitted, cancelRequested, sourceVerified, fileWriteConfirmed;
        McpFileGrantDomain.Lease lease;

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

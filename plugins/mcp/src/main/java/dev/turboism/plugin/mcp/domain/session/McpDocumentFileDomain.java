package dev.turboism.plugin.mcp.domain.session;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.command.*;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartPackageService;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/** Authorized native file dispatch, explicitly distinct from durable/reopen verification. */
public final class McpDocumentFileDomain {
    /** Cross-package constant or field for save. */
    public static final String SAVE = "turboism.documents.save";
    /** Cross-package constant or field for save as. */
    public static final String SAVE_AS = "turboism.documents.save_as";
    /** Cross-package constant or field for open. */
    public static final String OPEN = "turboism.documents.open";
    /** Cross-package constant or field for import psd. */
    public static final String IMPORT_PSD = "turboism.documents.import_psd";
    /** Cross-package constant or field for reimport psd. */
    public static final String REIMPORT_PSD = "turboism.documents.reimport_psd";
    /** Cross-package constant or field for result. */
    public static final String RESULT = "turboism.documents.file_result";

    /** Constant or field for csv import model ids. */
    public static final String CSV_IMPORT_MODEL_IDS = "turboism.documents.csv_import_model_ids";
    /** Constant or field for csv import parameters. */
    public static final String CSV_IMPORT_PARAMETERS = "turboism.documents.csv_import_parameters";
    /** Constant or field for csv export model ids. */
    public static final String CSV_EXPORT_MODEL_IDS = "turboism.documents.csv_export_model_ids";
    /** Constant or field for csv export parameters. */
    public static final String CSV_EXPORT_PARAMETERS = "turboism.documents.csv_export_parameters";
    /** Constant or field for import scene from animation. */
    public static final String IMPORT_SCENE_FROM_ANIMATION = "turboism.documents.import_scene_from_animation";
    /** Constant or field for export as template. */
    public static final String EXPORT_AS_TEMPLATE = "turboism.documents.export_as_template";
    /** Constant or field for export embedded model. */
    public static final String EXPORT_EMBEDDED_MODEL = "turboism.documents.export_embedded_model";
    /** Constant or field for export motion. */
    public static final String EXPORT_MOTION = "turboism.documents.export_motion";
    /** Constant or field for import motion. */
    public static final String IMPORT_MOTION = "turboism.documents.import_motion";
    /** Constant or field for export physics settings. */
    public static final String EXPORT_PHYSICS_SETTINGS = "turboism.documents.export_physics_settings";
    /** Constant or field for apply modeling template. */
    public static final String APPLY_MODELING_TEMPLATE = "turboism.documents.apply_modeling_template";
    /** Constant or field for replace model. */
    public static final String REPLACE_MODEL = "turboism.documents.replace_model";
    /** Constant or field for replace model resource. */
    public static final String REPLACE_MODEL_RESOURCE = "turboism.documents.replace_model_resource";
    /** Constant or field for export part package. */
    public static final String EXPORT_PART_PACKAGE = "turboism.documents.export_part_package";
    /** Constant or field for import part package. */
    public static final String IMPORT_PART_PACKAGE = "turboism.documents.import_part_package";
    /** Constant or field for inspect part package. */
    public static final String INSPECT_PART_PACKAGE = "turboism.documents.inspect_part_package";
    /** Constant or field for max operations. */
    public static final int MAX_OPERATIONS = 128;

    private static final String PROVIDER_CAPABILITY = "cubism.editor-ui.top-menu";
    private static final Set<String> OPEN_EXTENSIONS = Set.of("cmo3", "psd", "can3");
    private static final Set<String> PSD_EXTENSIONS = Set.of("psd");
    private static final Set<String> SAVE_AS_EXTENSIONS = Set.of("cmo3", "can3");
    private static final Set<String> CSV_EXTENSIONS = Set.of("csv");
    private static final Set<String> CAN3_EXTENSIONS = Set.of("can3");
    private static final Set<String> CMO3_EXTENSIONS = Set.of("cmo3");
    private static final Set<String> CMP3_EXTENSIONS = Set.of("cmp3");
    private static final Set<String> MOC3_EXTENSIONS = Set.of("moc3");
    private static final Set<String> JSON_EXTENSIONS = Set.of("json");
    private static final Set<String> MOTION_IMPORT_EXTENSIONS = Set.of("json", "mtn");

    private final EditorCommandService commands;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<Map<String, Object>> state;
    private final McpDocumentLifecycleDomain documents;
    private final Supplier<PartPackageService> partPackages;
    private final Map<Key, Job> jobs = new HashMap<>();

    /**
     * Creates a new {@code McpDocumentFileDomain} instance.
     *
     * @param commands the commands
     * @param grants the grants
     * @param execution the execution
     * @param state the state
     */
    public McpDocumentFileDomain(
            EditorCommandService commands,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<Map<String, Object>> state) {
        this(commands, grants, execution, state, null, PartPackageService::unavailable);
    }

    /**
     * Creates a new {@code McpDocumentFileDomain} instance.
     *
     * @param commands the commands
     * @param grants the grants
     * @param execution the execution
     * @param state the state
     * @param documents the documents
     */
    public McpDocumentFileDomain(
            EditorCommandService commands,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<Map<String, Object>> state,
            McpDocumentLifecycleDomain documents) {
        this(commands, grants, execution, state, documents, PartPackageService::unavailable);
    }

    /**
     * Creates a new {@code McpDocumentFileDomain} instance.
     *
     * @param commands the commands
     * @param grants the grants
     * @param execution the execution
     * @param state the state
     * @param documents the documents
     * @param partPackages the part packages supplier
     */
    public McpDocumentFileDomain(
            EditorCommandService commands,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<Map<String, Object>> state,
            McpDocumentLifecycleDomain documents,
            Supplier<PartPackageService> partPackages) {
        this.commands = Objects.requireNonNull(commands);
        this.grants = Objects.requireNonNull(grants);
        this.execution = Objects.requireNonNull(execution);
        this.state = Objects.requireNonNull(state);
        this.documents = documents;
        this.partPackages = Objects.requireNonNull(partPackages);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        var saveAs = fileTool(
                SAVE_AS,
                EditorFileCommand.SAVE_AS,
                SAVE_AS_EXTENSIONS,
                "authorized_save_as",
                "Typed WRITE grant Save As for modeling (.cmo3) or animation (.can3) documents; no persistence/reopen proof.");
        final String fileCommandsCap = "cubism.editor-ui.file-commands";
        final List<String> fileCommandVersions = McpVersionMatrix.capability(fileCommandsCap);
        var saveInPlace = McpRegisteredTool.typed(
                        McpDocumentFileSchemas.definition(SAVE),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                fileCommandsCap,
                                fileCommandVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "save_in_place",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        fileCommandVersions,
                                        "Saves the active modeling or animation document in place"))),
                        execution,
                        this::rawSaveInPlace)
                .withPublicHandler(this::saveInPlace);
        var result = McpRegisteredTool.typed(
                McpDocumentFileSchemas.definition(RESULT),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                true,
                McpVersionSupport.exact(
                        fileCommandsCap,
                        fileCommandVersions,
                        List.of(McpVersionSupport.OperationSupport.available(
                                "file_result",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                fileCommandVersions,
                                "Reads status and summary for a document file operation"))),
                execution,
                this::result);
        var open = fileTool(
                OPEN,
                EditorFileCommand.OPEN,
                OPEN_EXTENSIONS,
                "authorized_cmo3_open",
                "Typed READ grant dispatch for .cmo3, .can3, or .psd; no close/reopen, fresh document, or file-content identity proof.");
        var importPsd = fileTool(
                IMPORT_PSD,
                EditorFileCommand.OPEN,
                PSD_EXTENSIONS,
                "authorized_psd_import",
                "Typed READ grant PSD-to-model import without blocking modal dialogs.");
        var reimportPsd = fileTool(
                REIMPORT_PSD,
                EditorFileCommand.REIMPORT_PSD,
                PSD_EXTENSIONS,
                "authorized_psd_reimport",
                "Typed READ grant PSD re-import into the active model (replace matched raw images or add as new layered image) without blocking modal dialogs.");
        var csvImportModelIds = fileTool(
                CSV_IMPORT_MODEL_IDS,
                EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                CSV_EXTENSIONS,
                "authorized_csv_import_model_ids",
                "Typed READ grant CSV model ID/name import; no file-content identity proof.");
        var csvImportParameters = fileTool(
                CSV_IMPORT_PARAMETERS,
                EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                CSV_EXTENSIONS,
                "authorized_csv_import_parameters",
                "Typed READ grant CSV parameter definition import; no file-content identity proof.");
        var csvExportModelIds = fileTool(
                CSV_EXPORT_MODEL_IDS,
                EditorFileCommand.CSV_EXPORT_MODEL_IDS,
                CSV_EXTENSIONS,
                "authorized_csv_export_model_ids",
                "Typed WRITE grant CSV model ID/name export; no disk persistence proof.");
        var csvExportParameters = fileTool(
                CSV_EXPORT_PARAMETERS,
                EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                CSV_EXTENSIONS,
                "authorized_csv_export_parameters",
                "Typed WRITE grant CSV parameter definition export; no disk persistence proof.");
        var importScene = fileTool(
                IMPORT_SCENE_FROM_ANIMATION,
                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                CAN3_EXTENSIONS,
                "authorized_import_scene_from_animation",
                "Typed READ grant scene import from .can3 on Cubism 5.0.03+ with optional scene filtering, tag suffixing, tab opening, and single animation Undo group.");
        var exportAsTemplate = fileTool(
                EXPORT_AS_TEMPLATE,
                EditorFileCommand.EXPORT_AS_TEMPLATE,
                CMO3_EXTENSIONS,
                "authorized_export_as_template",
                "Typed WRITE grant modeling template export on Cubism 5.1.00+; no persistence proof.");
        var exportEmbeddedModel = fileTool(
                EXPORT_EMBEDDED_MODEL,
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                MOC3_EXTENSIONS,
                "authorized_export_embedded_model",
                "Typed bundle-scoped WRITE grant embedded MOC3 export with optional CubismMocExportSettings; no persistence/reopen proof.");
        var exportMotion = fileTool(
                EXPORT_MOTION,
                EditorFileCommand.EXPORT_MOTION,
                JSON_EXTENSIONS,
                "authorized_export_motion",
                "Typed WRITE grant motion3.json export with optional track target and CMotionExporter settings; no persistence proof.");
        var importMotion = fileTool(
                IMPORT_MOTION,
                EditorFileCommand.IMPORT_MOTION,
                MOTION_IMPORT_EXTENSIONS,
                "authorized_import_motion",
                "Typed READ grant .motion3.json or legacy .mtn import onto a Live2D model or MOC3 track without blocking modal dialogs.");
        var exportPhysicsSettings = fileTool(
                EXPORT_PHYSICS_SETTINGS,
                EditorFileCommand.EXPORT_PHYSICS_SETTINGS,
                JSON_EXTENSIONS,
                "authorized_export_physics_settings",
                "Typed WRITE grant physics3.json export; no persistence proof.");
        var applyModelingTemplate = fileTool(
                APPLY_MODELING_TEMPLATE,
                EditorFileCommand.MODELING_TEMPLATE,
                CMO3_EXTENSIONS,
                "authorized_apply_modeling_template",
                "Typed READ grant modeling template application; rediscover model state after execution.");
        var replaceModel = fileTool(
                REPLACE_MODEL,
                EditorFileCommand.REPLACE_MODEL,
                CMO3_EXTENSIONS,
                "authorized_replace_model",
                "Typed READ grant linked model replacement on an animation track; no Undo.");
        var replaceModelResource = fileTool(
                REPLACE_MODEL_RESOURCE,
                EditorFileCommand.REPLACE_MODEL_RESOURCE,
                CMO3_EXTENSIONS,
                "authorized_replace_model_resource",
                "Typed READ grant source model resource replacement on an animation track; no Undo.");
        var exportPartPackage = fileTool(
                EXPORT_PART_PACKAGE,
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE,
                CMP3_EXTENSIONS,
                "authorized_export_part_package",
                "Typed WRITE grant .cmp3 part package export from the active model; no disk persistence proof.");
        var importPartPackage = fileTool(
                IMPORT_PART_PACKAGE,
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                CMP3_EXTENSIONS,
                "authorized_import_part_package",
                "Typed READ grant .cmp3 part package import into the active model under single native Undo without blocking modal dialogs.");
        var inspectPartPackage = McpRegisteredTool.typed(
                McpDocumentFileSchemas.definition(INSPECT_PART_PACKAGE),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.forFileCommand(
                        PROVIDER_CAPABILITY,
                        EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                        "inspect_part_package",
                        McpOperationEffect.READ,
                        "Typed READ grant .cmp3 part package preflight inspection without mutating the model."),
                execution,
                this::inspectPartPackage);

        return McpToolCatalog.of(List.of(
                saveAs,
                saveInPlace,
                open,
                importPsd,
                reimportPsd,
                csvImportModelIds,
                csvImportParameters,
                csvExportModelIds,
                csvExportParameters,
                importScene,
                exportAsTemplate,
                exportEmbeddedModel,
                exportMotion,
                importMotion,
                exportPhysicsSettings,
                applyModelingTemplate,
                replaceModel,
                replaceModelResource,
                exportPartPackage,
                importPartPackage,
                inspectPartPackage,
                result));
    }

    private McpRegisteredTool fileTool(
            String toolName,
            EditorFileCommand command,
            Set<String> allowedExtensions,
            String operationName,
            String reason) {
        McpExecutionAffinity affinity =
                isOffEdtFileCommand(command) ? McpExecutionAffinity.DIRECT : McpExecutionAffinity.UI_THREAD;
        return McpRegisteredTool.typed(
                        McpDocumentFileSchemas.definition(toolName),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        affinity,
                        false,
                        McpVersionSupport.forFileCommand(
                                PROVIDER_CAPABILITY,
                                command,
                                operationName,
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                reason),
                        execution,
                        args -> rawExecute(args, command, allowedExtensions))
                .withPublicHandler(args -> execute(args, command, allowedExtensions));
    }

    private Map<String, Object> rawExecute(
            Map<String, Object> args, EditorFileCommand command, Set<String> allowedExtensions) {
        var job = admit(args, command, allowedExtensions);
        if (job == null) return conflictOrError(args);
        run(job);
        return output(job);
    }

    private Map<String, Object> execute(
            Map<String, Object> args, EditorFileCommand command, Set<String> allowedExtensions) {
        var job = admit(args, command, allowedExtensions);
        if (job == null) return conflictOrError(args);
        return dispatchJob(job);
    }

    private Map<String, Object> rawSaveInPlace(Map<String, Object> args) {
        var job = admitInPlaceSave(args);
        if (job == null) return conflictOrError(args);
        run(job);
        return output(job);
    }

    private Map<String, Object> saveInPlace(Map<String, Object> args) {
        var job = admitInPlaceSave(args);
        if (job == null) return conflictOrError(args);
        return dispatchJob(job);
    }

    private Map<String, Object> dispatchJob(Job job) {
        synchronized (jobs) {
            if (job.claimed) return output(job);
            job.claimed = true;
        }
        try {
            if (isOffEdtFileCommand(job.command)) {
                // Keep file staging and parsing off the Swing EDT; bracket only state admission and
                // readback on the UI thread while VerifiedEditorCommandAdapter bounds native writes.
                return execution.direct(() -> {
                    runOffEdtFileCommand(job);
                    return output(job);
                });
            }
            // Captures caller session/cancellation before crossing the UI queue. After native start,
            // this bridge awaits actual completion; a client timeout must query file_result.
            return execution.ui(() -> {
                run(job);
                return output(job);
            });
        } catch (RuntimeException failure) {
            synchronized (jobs) {
                if (job.outcome.equals("QUEUED")) finish(job, "NOT_APPLIED", "CANCELED_BEFORE_HOST", null, null);
                else if (job.outcome.equals("RUNNING")) finish(job, "OUTCOME_UNKNOWN", "EXECUTION_LOST", null, null);
                return output(job);
            }
        }
    }

    private Job admitInPlaceSave(Map<String, Object> args) {
        String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) return null;
        var key = new Key(session, (String) args.get("operationId"));
        String fingerprint = McpWriteResults.digest(Map.of("command", EditorCommand.SAVE.id(), "arguments", args));
        synchronized (jobs) {
            var old = jobs.get(key);
            if (old != null) return old.fingerprint.equals(fingerprint) ? old : null;
            if (McpWriteResults.sessionEntryCount(jobs, Key::session, session) >= MAX_OPERATIONS) return null;
            var snapshot = new LinkedHashMap<String, Object>(args);
            snapshot.put("expectedState", expected(args));
            var job = new Job(key, fingerprint, Map.copyOf(snapshot), null, Set.of(), Optional.empty(), false);
            jobs.put(key, job);
            return job;
        }
    }

    private Job admit(Map<String, Object> args, EditorFileCommand command, Set<String> allowedExtensions) {
        boolean useDocumentSnapshot = resolveStateMode(command, args);
        Optional<EditorFileCommandOptions> options = parseOptions(command, args);
        String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) return null;
        var key = new Key(session, (String) args.get("operationId"));
        String fingerprint = McpWriteResults.digest(Map.of(
                "command",
                command.id(),
                "extensions",
                allowedExtensions.stream().sorted().toList(),
                "arguments",
                args));
        synchronized (jobs) {
            var old = jobs.get(key);
            if (old != null) return old.fingerprint.equals(fingerprint) ? old : null;
            if (McpWriteResults.sessionEntryCount(jobs, Key::session, session) >= MAX_OPERATIONS) return null;
            var snapshot = new LinkedHashMap<String, Object>(args);
            if (!useDocumentSnapshot) {
                snapshot.put("expectedState", expected(args));
            }
            var job = new Job(
                    key, fingerprint, Map.copyOf(snapshot), command, allowedExtensions, options, useDocumentSnapshot);
            jobs.put(key, job);
            return job;
        }
    }

    private static boolean resolveStateMode(EditorFileCommand command, Map<String, Object> args) {
        if (command == EditorFileCommand.SAVE_AS) {
            boolean hasExpectedState = args.containsKey("expectedState");
            boolean hasDocumentSnapshot = args.containsKey("documentSnapshotId");
            if (hasExpectedState == hasDocumentSnapshot) {
                throw new IllegalArgumentException(
                        "SAVE_AS requires exactly one of expectedState or documentSnapshotId");
            }
            return hasDocumentSnapshot;
        }
        return usesDocumentSnapshot(command);
    }

    private static boolean usesDocumentSnapshot(EditorFileCommand command) {
        return switch (command) {
            case OPEN,
                    IMPORT_SCENE_FROM_ANIMATION,
                    EXPORT_MOTION,
                    IMPORT_MOTION,
                    REPLACE_MODEL,
                    REPLACE_MODEL_RESOURCE -> true;
            default -> false;
        };
    }

    private static boolean isOffEdtFileCommand(EditorFileCommand command) {
        return command == EditorFileCommand.REIMPORT_PSD
                || command == EditorFileCommand.EXPORT_MODEL_PART_PACKAGE
                || command == EditorFileCommand.IMPORT_MODEL_PART_PACKAGE;
    }

    private static boolean expectsUnchangedModelState(EditorFileCommand command, boolean useDocumentSnapshot) {
        if (useDocumentSnapshot) return false;
        return switch (command) {
            case SAVE_AS,
                    CSV_EXPORT_MODEL_IDS,
                    CSV_EXPORT_MODEL_IDS_PARAMETER,
                    EXPORT_AS_TEMPLATE,
                    EXPORT_EMBEDDED_MODEL,
                    EXPORT_PHYSICS_SETTINGS,
                    EXPORT_MODEL_PART_PACKAGE -> true;
            default -> false;
        };
    }

    // Schema-validated MCP file command options carry String-keyed JSON maps.
    @SuppressWarnings("unchecked")
    private static Optional<EditorFileCommandOptions> parseOptions(
            EditorFileCommand command, Map<String, Object> args) {
        return switch (command) {
            case EXPORT_EMBEDDED_MODEL -> {
                if (!args.containsKey("settings")) {
                    yield Optional.empty();
                }
                var raw = (Map<String, Object>) args.get("settings");
                yield Optional.of(new EditorEmbeddedModelExportOptions(parseMocExportSettings(raw)));
            }
            case EXPORT_MOTION -> {
                boolean hasAny = args.containsKey("targetTrack")
                        || args.containsKey("outputWorkArea")
                        || args.containsKey("parameterExportMode")
                        || args.containsKey("partOpacityExportMode")
                        || args.containsKey("modelOpacityExportMode")
                        || args.containsKey("lipSyncExportMode")
                        || args.containsKey("eyeBlinkExportMode")
                        || args.containsKey("exportEvents")
                        || args.containsKey("bakeLipSyncAndEyeBlink")
                        || args.containsKey("applyFrameStepping");
                if (!hasAny) {
                    yield Optional.empty();
                }
                var defaults = EditorMotionExportOptions.defaults();
                var track = args.containsKey("targetTrack")
                        ? parseTrackTarget((Map<String, Object>) args.get("targetTrack"))
                        : defaults.targetTrack();
                yield Optional.of(new EditorMotionExportOptions(
                        track,
                        booleanArg(args, "outputWorkArea", defaults.outputWorkArea()),
                        enumArg(
                                args,
                                "parameterExportMode",
                                EditorMotionExportOptions.ParameterExportMode.class,
                                defaults.parameterExportMode()),
                        enumArg(
                                args,
                                "partOpacityExportMode",
                                EditorMotionExportOptions.PartOpacityExportMode.class,
                                defaults.partOpacityExportMode()),
                        enumArg(
                                args,
                                "modelOpacityExportMode",
                                EditorMotionExportOptions.CurveExportMode.class,
                                defaults.modelOpacityExportMode()),
                        enumArg(
                                args,
                                "lipSyncExportMode",
                                EditorMotionExportOptions.CurveExportMode.class,
                                defaults.lipSyncExportMode()),
                        enumArg(
                                args,
                                "eyeBlinkExportMode",
                                EditorMotionExportOptions.CurveExportMode.class,
                                defaults.eyeBlinkExportMode()),
                        booleanArg(args, "exportEvents", defaults.exportEvents()),
                        booleanArg(args, "bakeLipSyncAndEyeBlink", defaults.bakeLipSyncAndEyeBlink()),
                        booleanArg(args, "applyFrameStepping", defaults.applyFrameStepping())));
            }
            case IMPORT_MOTION -> {
                boolean hasAny = args.containsKey("targetTrack")
                        || args.containsKey("overwriteExistingKeyframes")
                        || args.containsKey("mtnSimplificationThreshold")
                        || args.containsKey("versionMismatchPolicy");
                if (!hasAny) {
                    yield Optional.empty();
                }
                var defaults = EditorMotionImportOptions.defaults();
                var track = args.containsKey("targetTrack")
                        ? parseTrackTarget((Map<String, Object>) args.get("targetTrack"))
                        : defaults.targetTrack();
                var versionPolicy = args.containsKey("versionMismatchPolicy")
                        ? EditorMotionImportOptions.VersionMismatchPolicy.valueOf(
                                (String) args.get("versionMismatchPolicy"))
                        : defaults.versionMismatchPolicy();
                double threshold = dev.turboism.sdk.cubism.command.MtnMotionNormalizer.validateSimplificationThreshold(
                        doubleArg(args, "mtnSimplificationThreshold", defaults.mtnSimplificationThreshold()));
                yield Optional.of(new EditorMotionImportOptions(
                        track,
                        booleanArg(args, "overwriteExistingKeyframes", defaults.overwriteExistingKeyframes()),
                        threshold,
                        versionPolicy));
            }
            case REPLACE_MODEL, REPLACE_MODEL_RESOURCE -> {
                if (!args.containsKey("targetTrack")) {
                    yield Optional.empty();
                }
                yield Optional.of(new EditorModelTrackSelectionOptions(
                        parseTrackTarget((Map<String, Object>) args.get("targetTrack"))));
            }
            case OPEN -> {
                boolean hasPolicy = args.containsKey("blendModePolicy") && args.get("blendModePolicy") != null;
                boolean hasRatio =
                        args.containsKey("previewReductionRatio") && args.get("previewReductionRatio") != null;
                if (!hasPolicy && !hasRatio) {
                    yield Optional.empty();
                }
                var policy = hasPolicy
                        ? PsdBlendModePolicy.valueOf((String) args.get("blendModePolicy"))
                        : PsdBlendModePolicy.FOLLOW_TARGET_VERSION;
                var ratio = hasRatio
                        ? OptionalInt.of(((Number) args.get("previewReductionRatio")).intValue())
                        : OptionalInt.empty();
                yield Optional.of(new EditorPsdImportOptions(policy, ratio));
            }
            case REIMPORT_PSD -> {
                var mode = EditorPsdReimportOptions.Mode.valueOf((String) args.get("mode"));
                List<RawImageId> rawImageIds = List.of();
                if (args.containsKey("rawImageIds") && args.get("rawImageIds") != null) {
                    var rawList = (List<Object>) args.get("rawImageIds");
                    rawImageIds = rawList.stream()
                            .map(id -> new RawImageId((String) id))
                            .toList();
                }
                var policy = args.containsKey("blendModePolicy") && args.get("blendModePolicy") != null
                        ? PsdBlendModePolicy.valueOf((String) args.get("blendModePolicy"))
                        : PsdBlendModePolicy.FOLLOW_TARGET_VERSION;
                yield Optional.of(new EditorPsdReimportOptions(mode, rawImageIds, policy));
            }
            case EXPORT_MODEL_PART_PACKAGE -> {
                var rawList = (List<Object>) args.get("partIds");
                if (rawList == null || rawList.isEmpty()) {
                    throw new IllegalArgumentException("partIds must be non-empty");
                }
                List<PartId> partIds =
                        rawList.stream().map(id -> new PartId((String) id)).toList();
                boolean includeDescendants = booleanArg(args, "includeDescendants", true);
                yield Optional.of(new EditorModelPartPackageExportOptions(partIds, includeDescendants));
            }
            case IMPORT_MODEL_PART_PACKAGE -> {
                Optional<PartId> targetParentPartId =
                        args.containsKey("targetParentPartId") && args.get("targetParentPartId") != null
                                ? Optional.of(new PartId((String) args.get("targetParentPartId")))
                                : Optional.empty();
                var policy = args.containsKey("conflictPolicy") && args.get("conflictPolicy") != null
                        ? EditorModelPartPackageImportOptions.ConflictPolicy.valueOf(
                                (String) args.get("conflictPolicy"))
                        : EditorModelPartPackageImportOptions.ConflictPolicy.MERGE_COMPATIBLE;
                yield Optional.of(new EditorModelPartPackageImportOptions(targetParentPartId, policy));
            }
            case IMPORT_SCENE_FROM_ANIMATION -> {
                boolean hasSceneNames = args.containsKey("sceneNames") && args.get("sceneNames") != null;
                boolean hasSceneGuids = args.containsKey("sceneGuids") && args.get("sceneGuids") != null;
                boolean hasTagSuffix = args.containsKey("tagSuffix") && args.get("tagSuffix") != null;
                boolean hasOpenImportedScenes =
                        args.containsKey("openImportedScenes") && args.get("openImportedScenes") != null;
                if (!hasSceneNames && !hasSceneGuids && !hasTagSuffix && !hasOpenImportedScenes) {
                    yield Optional.empty();
                }
                List<String> sceneNames = hasSceneNames ? stringListArg(args, "sceneNames") : List.of();
                List<String> sceneGuids = hasSceneGuids ? stringListArg(args, "sceneGuids") : List.of();
                Optional<String> tagSuffix =
                        hasTagSuffix ? Optional.of((String) args.get("tagSuffix")) : Optional.empty();
                boolean openImportedScenes = booleanArg(args, "openImportedScenes", false);
                yield Optional.of(new EditorSceneImportOptions(sceneNames, sceneGuids, tagSuffix, openImportedScenes));
            }
            case CSV_EXPORT_MODEL_IDS -> {
                boolean hasAny = args.containsKey("includeParts")
                        || args.containsKey("includeArtMeshes")
                        || args.containsKey("includeArtPaths")
                        || args.containsKey("includeWarpDeformers")
                        || args.containsKey("includeRotationDeformers")
                        || args.containsKey("includeGlues")
                        || args.containsKey("includeAliases")
                        || args.containsKey("encoding");
                if (!hasAny) {
                    yield Optional.empty();
                }
                var defaults = EditorCsvModelIdsExportOptions.defaults();
                var encoding = parseCsvEncoding(args, defaults.encoding());
                yield Optional.of(new EditorCsvModelIdsExportOptions(
                        booleanArg(args, "includeParts", defaults.includeParts()),
                        booleanArg(args, "includeArtMeshes", defaults.includeArtMeshes()),
                        booleanArg(args, "includeArtPaths", defaults.includeArtPaths()),
                        booleanArg(args, "includeWarpDeformers", defaults.includeWarpDeformers()),
                        booleanArg(args, "includeRotationDeformers", defaults.includeRotationDeformers()),
                        booleanArg(args, "includeGlues", defaults.includeGlues()),
                        booleanArg(args, "includeAliases", defaults.includeAliases()),
                        encoding));
            }
            case CSV_IMPORT_MODEL_IDS -> {
                if (!args.containsKey("encoding") || args.get("encoding") == null) {
                    yield Optional.empty();
                }
                yield Optional.of(new EditorCsvModelIdsImportOptions(parseCsvEncoding(args, EditorCsvEncoding.UTF_8)));
            }
            case CSV_EXPORT_MODEL_IDS_PARAMETER -> {
                if (!args.containsKey("encoding") || args.get("encoding") == null) {
                    yield Optional.empty();
                }
                yield Optional.of(new EditorCsvParameterExportOptions(parseCsvEncoding(args, EditorCsvEncoding.UTF_8)));
            }
            case CSV_IMPORT_MODEL_IDS_PARAMETER -> {
                if (!args.containsKey("encoding") || args.get("encoding") == null) {
                    yield Optional.empty();
                }
                yield Optional.of(new EditorCsvParameterImportOptions(parseCsvEncoding(args, EditorCsvEncoding.UTF_8)));
            }
            default -> Optional.empty();
        };
    }

    private static EditorCsvEncoding parseCsvEncoding(Map<String, Object> args, EditorCsvEncoding fallback) {
        if (!args.containsKey("encoding") || args.get("encoding") == null) {
            return fallback;
        }
        return EditorCsvEncoding.valueOf(((String) args.get("encoding")).trim());
    }

    private static CubismMocExportSettings parseMocExportSettings(Map<String, Object> raw) {
        float originX = floatArg(raw, "originX", 0f);
        float originY = floatArg(raw, "originY", 0f);
        float pixelsPerUnit = floatArg(raw, "pixelsPerUnit", 100f);
        boolean includeInvisibleParts = booleanArg(raw, "includeInvisibleParts", false);
        boolean includeSketchParts = booleanArg(raw, "includeSketchParts", false);
        boolean includeInvisibleMeshes = booleanArg(raw, "includeInvisibleMeshes", false);
        boolean includeInvisibleAliases = booleanArg(raw, "includeInvisibleAliases", false);
        boolean extendEdgeColors = booleanArg(raw, "extendEdgeColors", true);
        boolean includeArtMeshDisplayInfo = booleanArg(raw, "includeArtMeshDisplayInfo", true);
        Optional<CubismMocFormat> targetFormat = raw.containsKey("targetFormat")
                ? Optional.of(CubismMocFormat.valueOf((String) raw.get("targetFormat")))
                : Optional.empty();
        boolean includeModelJson = booleanArg(raw, "includeModelJson", true);
        boolean includePhysicsJson = booleanArg(raw, "includePhysicsJson", true);
        return new CubismMocExportSettings(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                targetFormat,
                includeModelJson,
                includePhysicsJson);
    }

    private static EditorModelTrackTarget parseTrackTarget(Map<String, Object> raw) {
        boolean hasIndex = raw.containsKey("trackIndex");
        boolean hasId = raw.containsKey("trackId");
        if (hasIndex && hasId) {
            throw new IllegalArgumentException("specify at most one of trackIndex or trackId");
        }
        if (hasIndex) {
            return EditorModelTrackTarget.byIndex(((Number) raw.get("trackIndex")).intValue());
        }
        if (hasId) {
            return EditorModelTrackTarget.byId((String) raw.get("trackId"));
        }
        return EditorModelTrackTarget.first();
    }

    private static boolean booleanArg(Map<String, Object> map, String key, boolean defaultValue) {
        return map.containsKey(key) ? (Boolean) map.get(key) : defaultValue;
    }

    private static <E extends Enum<E>> E enumArg(
            Map<String, Object> map, String key, Class<E> enumType, E defaultValue) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return defaultValue;
        }
        Object raw = map.get(key);
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string enum name");
        }
        try {
            return Enum.valueOf(enumType, text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(
                    "Invalid " + key + " value '" + text + "'; expected one of "
                            + java.util.Arrays.toString(enumType.getEnumConstants()),
                    invalid);
        }
    }

    private static int intArg(Map<String, Object> map, String key, int defaultValue) {
        return map.containsKey(key) ? ((Number) map.get(key)).intValue() : defaultValue;
    }

    private static float floatArg(Map<String, Object> map, String key, float defaultValue) {
        return map.containsKey(key) ? ((Number) map.get(key)).floatValue() : defaultValue;
    }

    private static double doubleArg(Map<String, Object> map, String key, double defaultValue) {
        return map.containsKey(key) ? ((Number) map.get(key)).doubleValue() : defaultValue;
    }

    private static List<String> stringListArg(Map<String, Object> map, String key) {
        Object raw = map.get(key);
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(key + " must be a list of strings");
        }
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text)) {
                throw new IllegalArgumentException(key + " entries must be strings");
            }
            result.add(text);
        }
        return List.copyOf(result);
    }

    private Map<String, Object> conflictOrError(Map<String, Object> args) {
        String session = McpRequestRegistry.currentSessionId();
        synchronized (jobs) {
            String code = session.isBlank()
                    ? "SESSION_REQUIRED"
                    : jobs.containsKey(new Key(session, (String) args.get("operationId")))
                            ? "OPERATION_ID_CONFLICT"
                            : "RESULT_STORE_FULL";
            return McpWriteResults.envelope(Map.of("ok", false, "error", code));
        }
    }

    private void run(Job job) {
        synchronized (jobs) {
            if (!job.outcome.equals("QUEUED")) return;
            job.outcome = "RUNNING";
        }
        boolean nativeStarted = false;
        try {
            if (job.command == null) {
                runInPlaceSave(job);
                return;
            }
            boolean useSnapshot = job.useDocumentSnapshot;
            if (useSnapshot && documents == null) {
                finish(job, "NOT_APPLIED", "UNAVAILABLE", null, null);
                return;
            }
            var expected = useSnapshot
                    ? documents.expectedSnapshot((String) job.args.get("documentSnapshotId"))
                    : expected(job.args);
            var before = useSnapshot ? documents.capture() : state.get();
            // Snapshot hostObserved means an observed project/document, not command-service
            // availability. OPEN must also work when the last task document has been closed.
            if (!before.equals(expected)) {
                finish(job, "NOT_APPLIED", "STALE_STATE", null, null);
                return;
            }
            if (job.command == EditorFileCommand.OPEN) McpDocumentLifecycleDomain.checkCapacity(before);
            if (!commands.isAvailable()) {
                finish(job, "NOT_APPLIED", "UNAVAILABLE", null, null);
                return;
            }
            boolean requireBundle = job.command == EditorFileCommand.EXPORT_EMBEDDED_MODEL;
            UserFileMode mode = job.command.mode();
            try (var grant = grants.consume(
                    job.key.session, (String) job.args.get("grantId"), mode, job.allowedExtensions, requireBundle)) {
                EditorOverwritePolicy policy = mode == UserFileMode.READ
                        ? EditorOverwritePolicy.REJECT_EXISTING
                        : EditorOverwritePolicy.valueOf((String) job.args.get("overwritePolicy"));
                var request = new EditorFileCommandRequest(job.command, grant.handle(), policy, job.options);
                if (useSnapshot) documents.expectedSnapshot((String) job.args.get("documentSnapshotId"));
                if (!(useSnapshot ? documents.capture() : state.get()).equals(expected)) {
                    finish(job, "NOT_APPLIED", "STALE_STATE", null, null);
                    return;
                }
                McpRequestRegistry.throwIfCancelled();
                nativeStarted = true;
                var result = commands.execute(request);
                if (result == null || !result.commandId().equals(job.command.id())) {
                    finish(job, "OUTCOME_UNKNOWN", "RESULT_COMMAND_MISMATCH", null, null);
                    return;
                }
                Map<String, Object> after = null;
                try {
                    after = Map.copyOf(state.get());
                } catch (RuntimeException ignored) {
                }
                finishFileCommandResult(job, result, expected, useSnapshot, after);
            }
        } catch (CancellationException canceled) {
            finish(job, nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED", "CANCELED", null, null);
        } catch (RuntimeException failure) {
            finish(
                    job,
                    nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED",
                    nativeStarted ? "NATIVE_EXCEPTION" : "ADMISSION_REJECTED",
                    null,
                    null);
        }
    }

    /** Executes an off-EDT-capable file command with short UI-thread state admission and readback. */
    private void runOffEdtFileCommand(Job job) {
        synchronized (jobs) {
            if (!job.outcome.equals("QUEUED")) return;
            job.outcome = "RUNNING";
        }
        boolean nativeStarted = false;
        try {
            boolean useSnapshot = job.useDocumentSnapshot;
            if (useSnapshot && documents == null) {
                finish(job, "NOT_APPLIED", "UNAVAILABLE", null, null);
                return;
            }
            var expected = useSnapshot
                    ? documents.expectedSnapshot((String) job.args.get("documentSnapshotId"))
                    : expected(job.args);
            String preCheckError = execution.ui(() -> {
                var before = useSnapshot ? documents.capture() : state.get();
                if (!before.equals(expected)) {
                    return "STALE_STATE";
                }
                return commands.isAvailable() ? null : "UNAVAILABLE";
            });
            if (preCheckError != null) {
                finish(job, "NOT_APPLIED", preCheckError, null, null);
                return;
            }
            boolean requireBundle = job.command == EditorFileCommand.EXPORT_EMBEDDED_MODEL;
            UserFileMode mode = job.command.mode();
            try (var grant = grants.consume(
                    job.key.session, (String) job.args.get("grantId"), mode, job.allowedExtensions, requireBundle)) {
                EditorOverwritePolicy policy = mode == UserFileMode.READ
                        ? EditorOverwritePolicy.REJECT_EXISTING
                        : EditorOverwritePolicy.valueOf((String) job.args.get("overwritePolicy"));
                var request = new EditorFileCommandRequest(job.command, grant.handle(), policy, job.options);
                boolean stateStillMatches = execution.ui(() -> {
                    if (useSnapshot) documents.expectedSnapshot((String) job.args.get("documentSnapshotId"));
                    return (useSnapshot ? documents.capture() : state.get()).equals(expected);
                });
                if (!stateStillMatches) {
                    finish(job, "NOT_APPLIED", "STALE_STATE", null, null);
                    return;
                }
                McpRequestRegistry.throwIfCancelled();
                nativeStarted = true;
                var result = commands.execute(request);
                if (result == null || !result.commandId().equals(job.command.id())) {
                    finish(job, "OUTCOME_UNKNOWN", "RESULT_COMMAND_MISMATCH", null, null);
                    return;
                }
                Map<String, Object> after = null;
                try {
                    after = execution.ui(() -> Map.copyOf(state.get()));
                } catch (RuntimeException ignored) {
                }
                finishFileCommandResult(job, result, expected, useSnapshot, after);
            }
        } catch (CancellationException canceled) {
            finish(job, nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED", "CANCELED", null, null);
        } catch (RuntimeException failure) {
            finish(
                    job,
                    nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED",
                    nativeStarted ? "NATIVE_EXCEPTION" : "ADMISSION_REJECTED",
                    null,
                    null);
        }
    }

    private void finishFileCommandResult(
            Job job,
            EditorCommandResult result,
            Map<String, Object> expected,
            boolean useSnapshot,
            Map<String, Object> after) {
        if (result.executed()) {
            String successCode;
            if (job.command == EditorFileCommand.OPEN) {
                successCode = "NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS";
            } else if (job.command == EditorFileCommand.SAVE_AS) {
                successCode = (!useSnapshot && (after == null || !after.equals(expected)))
                        ? "STATE_READBACK_WARNING"
                        : "NATIVE_SAVE_REPORTED";
            } else if (expectsUnchangedModelState(job.command, useSnapshot)
                    && (after == null || !after.equals(expected))) {
                successCode = "STATE_READBACK_WARNING";
            } else {
                successCode = "NATIVE_FILE_COMMAND_REPORTED";
            }
            finish(job, "EXECUTED", successCode, result.status().name(), after);
        } else if (result.status() == EditorCommandResult.Status.FAILED) {
            finish(job, "OUTCOME_UNKNOWN", "NATIVE_FAILED", result.status().name(), after);
        } else {
            finish(job, "NOT_APPLIED", result.status().name(), result.status().name(), after);
        }
    }

    private void runInPlaceSave(Job job) {
        boolean nativeStarted = false;
        try {
            var expected = expected(job.args);
            var before = state.get();
            if (!before.equals(expected)) {
                finish(job, "NOT_APPLIED", "STALE_STATE", null, null);
                return;
            }
            var available = commands.isAvailable() ? commands.available() : null;
            if (available == null || !available.contains(EditorCommand.SAVE)) {
                finish(job, "NOT_APPLIED", "UNAVAILABLE", null, null);
                return;
            }
            if (!state.get().equals(expected)) {
                finish(job, "NOT_APPLIED", "STALE_STATE", null, null);
                return;
            }
            McpRequestRegistry.throwIfCancelled();
            nativeStarted = true;
            var result = commands.execute(EditorCommand.SAVE);
            if (result == null || !EditorCommand.SAVE.id().equals(result.commandId())) {
                finish(job, "OUTCOME_UNKNOWN", "RESULT_COMMAND_MISMATCH", null, null);
                return;
            }
            Map<String, Object> after = null;
            try {
                after = Map.copyOf(state.get());
            } catch (RuntimeException ignored) {
            }
            if (result.executed()) {
                finish(
                        job,
                        "EXECUTED",
                        after == null || !after.equals(expected) ? "STATE_READBACK_WARNING" : "NATIVE_SAVE_REPORTED",
                        result.status().name(),
                        after);
            } else if (result.status() == EditorCommandResult.Status.FAILED) {
                finish(job, "OUTCOME_UNKNOWN", "NATIVE_FAILED", result.status().name(), after);
            } else {
                finish(
                        job,
                        "NOT_APPLIED",
                        result.status().name(),
                        result.status().name(),
                        after);
            }
        } catch (CancellationException canceled) {
            finish(job, nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED", "CANCELED", null, null);
        } catch (RuntimeException failure) {
            finish(
                    job,
                    nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED",
                    nativeStarted ? "NATIVE_EXCEPTION" : "ADMISSION_REJECTED",
                    null,
                    null);
        }
    }

    // Schema-validated expectedState argument is always a Map<String, Object>.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> expected(Map<String, Object> args) {
        var value = (Map<String, Object>) args.get("expectedState");
        var map = new LinkedHashMap<String, Object>(value);
        for (String key : List.of("historyGeneration", "historyRevision"))
            map.put(key, ((Number) map.get(key)).longValue());
        return Map.copyOf(map);
    }

    /**
     * Releases every retained file operation of a closed or expired session.
     *
     * @param session the session
     */
    public void dropSession(String session) {
        synchronized (jobs) {
            jobs.keySet().removeIf(key -> key.session().equals(session));
        }
    }

    private void finish(Job job, String outcome, String code, String nativeStatus, Map<String, Object> after) {
        synchronized (jobs) {
            job.outcome = outcome;
            job.code = code;
            job.nativeStatus = nativeStatus;
            job.after = after;
        }
    }

    private Map<String, Object> inspectPartPackage(Map<String, Object> args) {
        String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) {
            return McpWriteResults.envelope(Map.of("ok", false, "error", "SESSION_REQUIRED"));
        }
        PartPackageService service = partPackages.get();
        if (service == null || !service.isAvailable()) {
            return McpWriteResults.envelope(Map.of("ok", false, "error", "UNAVAILABLE"));
        }
        try (var grant =
                grants.consume(session, (String) args.get("grantId"), UserFileMode.READ, CMP3_EXTENSIONS, false)) {
            PartPackageSummary summary = service.inspect(grant.handle());
            var data = new LinkedHashMap<String, Object>();
            data.put("ok", true);
            data.put("formatBuildVersion", summary.formatBuildVersion());
            data.put("hostFormatBuildVersion", summary.hostFormatBuildVersion());
            data.put("compatibleWithHost", summary.compatibleWithHost());
            data.put("objectCount", summary.objectCount());
            data.put("partCount", summary.partCount());
            data.put("deformerCount", summary.deformerCount());
            data.put("parameterCount", summary.parameterCount());
            data.put("modelImageCount", summary.modelImageCount());
            data.put("rawImageCount", summary.rawImageCount());
            data.put("textureAtlasCount", summary.textureAtlasCount());
            data.put("brushCount", summary.brushCount());
            data.put("partIds", summary.partIds().stream().map(PartId::value).toList());
            data.put("parameterIds", summary.parameterIds());
            return McpWriteResults.envelope(data);
        } catch (IllegalArgumentException | UnsupportedOperationException failure) {
            return McpWriteResults.envelope(Map.of("ok", false, "error", "ADMISSION_REJECTED"));
        } catch (RuntimeException failure) {
            return McpWriteResults.envelope(Map.of("ok", false, "error", "INSPECT_FAILED"));
        }
    }

    private Map<String, Object> result(Map<String, Object> args) {
        synchronized (jobs) {
            var job = jobs.get(new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId")));
            return job == null
                    ? McpWriteResults.envelope(Map.of("ok", false, "error", "OUTCOME_UNKNOWN"))
                    : output(job);
        }
    }

    private Map<String, Object> output(Job job) {
        synchronized (jobs) {
            var data = new LinkedHashMap<String, Object>();
            data.put("ok", Set.of("QUEUED", "RUNNING", "EXECUTED").contains(job.outcome));
            data.put("operationId", job.key.operation);
            data.put("outcome", job.outcome);
            data.put("code", job.code);
            data.put("nativeStatus", job.nativeStatus);
            data.put("afterState", job.after);
            data.put("persistenceVerified", false);
            data.put("reopenVerified", false);
            data.put("retrySafe", false);
            return McpWriteResults.envelope(data);
        }
    }

    private record Key(String session, String operation) {}

    private static final class Job {
        final Key key;
        final String fingerprint;
        final Map<String, Object> args;
        final EditorFileCommand command;
        final Set<String> allowedExtensions;
        final Optional<EditorFileCommandOptions> options;
        final boolean useDocumentSnapshot;
        boolean claimed;
        String outcome = "QUEUED", code = "QUEUED", nativeStatus;
        Map<String, Object> after;

        Job(
                Key key,
                String fingerprint,
                Map<String, Object> args,
                EditorFileCommand command,
                Set<String> allowedExtensions,
                Optional<EditorFileCommandOptions> options,
                boolean useDocumentSnapshot) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.args = args;
            this.command = command;
            this.allowedExtensions = allowedExtensions;
            this.options = options;
            this.useDocumentSnapshot = useDocumentSnapshot;
        }
    }
}

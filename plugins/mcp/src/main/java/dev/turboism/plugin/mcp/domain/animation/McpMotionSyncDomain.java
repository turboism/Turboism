package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncCodec.*;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncSchemas.*;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.unsupportedError;
import static dev.turboism.plugin.mcp.support.McpExpectedState.matchesOptionalBindingWave1State;
import static dev.turboism.plugin.mcp.support.McpExpectedState.parseOptionalBindingWave1State;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism 5.0.00+ MotionSync settings inspection, transaction-eligible modeling settings
 * replacement, and non-dialog programmatic animation timeline baking through cohesive MCP tools.
 *
 * <p>Modeling-versus-animation Undo boundary: {@link #OP_REPLACE} mutates the active model's
 * {@code CMotionSyncSettings} on the modeling {@code EditMode} and joins ambient modeling
 * transactions, whereas {@link #OP_BAKE} mutates an animation scene timeline on the animation
 * document's {@code ACEditMode} / {@code AnimationBakingBridge} and therefore remains a standalone
 * Undo operation ({@code transactionEligible = false}).
 */
public final class McpMotionSyncDomain {

    /** Constant or field for read. */
    public static final String READ = "turboism.motion_sync.read";
    /** Constant or field for apply. */
    public static final String APPLY = "turboism.motion_sync.apply";
    /** Constant or field for presets. */
    public static final String PRESETS = "turboism.motion_sync.presets";
    /** Constant or field for io. */
    public static final String IO = "turboism.motion_sync.io";
    /** Constant or field for ow preview. */
    public static final String OW_PREVIEW = "turboism.motion_sync.ow_preview";
    /** Constant or field for headless audio analysis. */
    public static final String ANALYZE_HEADLESS = "turboism.motion_sync.analyze_headless";

    /** Constant or field for op replace. */
    public static final String OP_REPLACE = "replace";
    /** Constant or field for op bake. */
    public static final String OP_BAKE = "bake";
    /** Constant or field for op presets list. */
    public static final String OP_PRESETS_LIST = "list";
    /** Constant or field for op presets get. */
    public static final String OP_PRESETS_GET = "get";
    /** Constant or field for op presets create. */
    public static final String OP_PRESETS_CREATE = "create";
    /** Constant or field for op presets rename. */
    public static final String OP_PRESETS_RENAME = "rename";
    /** Constant or field for op presets delete. */
    public static final String OP_PRESETS_DELETE = "delete";
    /** Constant or field for op presets export xml. */
    public static final String OP_PRESETS_EXPORT_XML = "export_xml";
    /** Constant or field for op presets export json. */
    public static final String OP_PRESETS_EXPORT_JSON = "export_json";
    /** Constant or field for op presets save. */
    public static final String OP_PRESETS_SAVE = "save";
    /** Constant or field for op presets reset. */
    public static final String OP_PRESETS_RESET = "reset";
    /** Constant or field for op io export json. */
    public static final String OP_IO_EXPORT_JSON = "export_json";
    /** Constant or field for op io import json. */
    public static final String OP_IO_IMPORT_JSON = "import_json";
    /** Constant or field for op ow state. */
    public static final String OP_OW_STATE = "state";
    /** Constant or field for op ow load audio. */
    public static final String OP_OW_LOAD_AUDIO = "load_audio";
    /** Constant or field for op ow control. */
    public static final String OP_OW_CONTROL = "control";
    /** Constant or field for op ow analyzed result. */
    public static final String OP_OW_ANALYZED_RESULT = "analyzed_result";
    /** Constant or field for op headless engine info. */
    public static final String OP_HEADLESS_ENGINE_INFO = "engine_info";
    /** Constant or field for op headless analyze. */
    public static final String OP_HEADLESS_ANALYZE = "analyze";

    static final List<String> OPERATIONS = List.of(OP_REPLACE, OP_BAKE);
    static final List<String> PRESET_OPERATIONS = List.of(
            OP_PRESETS_LIST,
            OP_PRESETS_GET,
            OP_PRESETS_CREATE,
            OP_PRESETS_RENAME,
            OP_PRESETS_DELETE,
            OP_PRESETS_EXPORT_XML,
            OP_PRESETS_EXPORT_JSON,
            OP_PRESETS_SAVE,
            OP_PRESETS_RESET);
    static final List<String> IO_OPERATIONS = List.of(OP_IO_EXPORT_JSON, OP_IO_IMPORT_JSON);
    static final List<String> OW_OPERATIONS =
            List.of(OP_OW_STATE, OP_OW_LOAD_AUDIO, OP_OW_CONTROL, OP_OW_ANALYZED_RESULT);
    static final List<String> HEADLESS_OPERATIONS = List.of(OP_HEADLESS_ENGINE_INFO, OP_HEADLESS_ANALYZE);
    static final List<String> OW_CONTROL_ACTIONS =
            List.of("RESTART", "RESUME", "STOP", "CLOSE_CLIP", "RESET_POSITION", "CLEAR", "SYNC_STATE");

    static final int MAX_ID_LENGTH = 256;
    static final int MAX_SETTINGS = 64;
    static final int MAX_ITEMS = 128;
    static final int MAX_AUDIO_BYTES = 64 * 1024 * 1024;
    static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    static final int MAX_XML_BYTES = 8 * 1024 * 1024;
    static final Set<String> READ_KEYS = Set.of();
    static final Set<String> APPLY_KEYS = Set.of(
            "expectedState",
            "operation",
            "settings",
            "settingId",
            "audioGrantId",
            "framesPerSecond",
            "startFrame",
            "options",
            "target");
    private static final Set<String> PRESETS_KEYS = Set.of(
            "operation",
            "idOrName",
            "id",
            "name",
            "mapping",
            "presetId",
            "newName",
            "presetIds",
            "settings",
            "outputGrantId");
    private static final Set<String> IO_KEYS =
            Set.of("expectedState", "operation", "outputGrantId", "inputGrantId", "json");
    private static final Set<String> OW_PREVIEW_KEYS =
            Set.of("operation", "audioGrantId", "action", "repeat", "selectedSettingId");
    private static final Set<String> ANALYZE_HEADLESS_KEYS = Set.of(
            "operation",
            "audioGrantId",
            "pcmSamples",
            "sampleRate",
            "settingId",
            "setting",
            "mapping",
            "framesPerSecond",
            "startFrame",
            "endFrame",
            "frameStep",
            "audioLevelEffectRatio");

    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;
    private final Supplier<MotionSyncService> motionSyncSupplier;

    /**
     * Creates a new {@code McpMotionSyncDomain} instance.
     *
     * @param userFiles the user files
     * @param grants the grants
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpMotionSyncDomain(
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this(userFiles, grants, execution, contextSupplier, MotionSyncService::unavailable);
    }

    /**
     * Creates a new {@code McpMotionSyncDomain} instance.
     *
     * @param userFiles the user files
     * @param grants the grants
     * @param execution the execution
     * @param contextSupplier the context supplier
     * @param motionSyncSupplier the motion sync supplier
     */
    public McpMotionSyncDomain(
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier,
            final Supplier<MotionSyncService> motionSyncSupplier) {
        this.userFiles = Objects.requireNonNull(userFiles, "userFiles");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.motionSyncSupplier = Objects.requireNonNull(motionSyncSupplier, "motionSyncSupplier");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> allVersions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final List<String> analyzedVersions =
                ReviewedVersions.since("5.2.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typedUiSnapshot(
                        readDefinition(),
                        McpOperationEffect.READ,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.motion-sync.read",
                                allVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Reads active model MotionSync settings on Cubism 5.0.00+ with a fresh state token."))),
                        execution,
                        this::prepareRead,
                        this::snapshotRead,
                        this::computeRead),
                McpRegisteredTool.typed(
                                applyDefinition(),
                                McpOperationEffect.UNDOABLE_WRITE,
                                McpExecutionAffinity.UI_THREAD,
                                true,
                                McpVersionSupport.exact(
                                        "cubism.editor-model.motion-sync.write",
                                        allVersions,
                                        List.of(
                                                McpVersionSupport.OperationSupport.available(
                                                        OP_REPLACE,
                                                        McpOperationEffect.UNDOABLE_WRITE,
                                                        true,
                                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                        allVersions,
                                                        "Replaces active model MotionSync settings and joins active authoring transactions."),
                                                McpVersionSupport.OperationSupport.available(
                                                        OP_BAKE,
                                                        McpOperationEffect.UNDOABLE_WRITE,
                                                        false,
                                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                        allVersions,
                                                        "Analyzes an authorized WAV audio grant with Cubism's MotionSync engine and "
                                                                + "optionally bakes curves into an animation scene without opening UI dialogs. "
                                                                + "Standalone animation-timeline Undo write (not modeling-transaction eligible: "
                                                                + "targets the animation scene ACEditMode rather than the modeling EditMode)."))),
                                execution,
                                this::applyInProcess)
                        .withHandlers(this::applyStandalone, this::applyInProcess),
                McpRegisteredTool.typed(
                        presetsDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.motionsync.presets",
                                allVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_LIST,
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Lists built-in and user MotionSync presets."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_GET,
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Reads a single MotionSync preset by ID or display name."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_CREATE,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Creates a user MotionSync preset and persists the external preset store."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_RENAME,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Renames a MotionSync preset and persists the external preset store."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_DELETE,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Deletes user MotionSync presets without confirmation dialogs while preserving defaults."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_EXPORT_XML,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Exports merged MotionSync presets XML inline or through an authorized write grant."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_EXPORT_JSON,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Exports supplied MotionSync settings in .motionsync3.json format inline or via write grant."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_SAVE,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Persists user MotionSync presets to disk."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PRESETS_RESET,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Resets user MotionSync presets back to Cubism factory defaults."))),
                        execution,
                        this::presets),
                McpRegisteredTool.typed(
                                ioDefinition(),
                                McpOperationEffect.UNDOABLE_WRITE,
                                McpExecutionAffinity.UI_THREAD,
                                true,
                                McpVersionSupport.exact(
                                        "cubism.motionsync.io",
                                        allVersions,
                                        List.of(
                                                McpVersionSupport.OperationSupport.available(
                                                        OP_IO_EXPORT_JSON,
                                                        McpOperationEffect.READ,
                                                        false,
                                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                        allVersions,
                                                        "Exports active model MotionSync settings as standalone .motionsync3.json without MOC3 export."),
                                                McpVersionSupport.OperationSupport.available(
                                                        OP_IO_IMPORT_JSON,
                                                        McpOperationEffect.UNDOABLE_WRITE,
                                                        true,
                                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                        allVersions,
                                                        "Imports standalone .motionsync3.json into the active model inside a modeling Undo transaction."))),
                                execution,
                                this::ioInProcess)
                        .withHandlers(this::ioStandalone, this::ioInProcess),
                McpRegisteredTool.typed(
                        owPreviewDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.motionsync.ow_preview",
                                allVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_OW_STATE,
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Reads event-driven OWViewer OWData_MotionSync audio preview state."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_OW_LOAD_AUDIO,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Loads an authorized WAV audio grant into OWData_MotionSync for live preview."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_OW_CONTROL,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Controls OWData_MotionSync playback, repeat, and active setting selection."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_OW_ANALYZED_RESULT,
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                analyzedVersions,
                                                "Reads structured OWData_MotionSync#getAnalyzedResult frame samples on Cubism 5.2.00+."))),
                        execution,
                        this::owPreview),
                McpRegisteredTool.typed(
                        analyzeHeadlessDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.motionsync.analyze_headless",
                                allVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_HEADLESS_ENGINE_INFO,
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Queries availability and version metadata for the headless native MotionSync CRI engine on Cubism 5.0.00+."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_HEADLESS_ANALYZE,
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                allVersions,
                                                "Runs headless native MotionSync audio analysis off-EDT from an authorized WAV grant or mono PCM samples without opening OWViewer."))),
                        execution,
                        this::analyzeHeadless)));
    }

    private McpRegisteredTool.PrepareResult<Boolean> prepareRead(final Map<String, Object> args) {
        if (!READ_KEYS.containsAll(args.keySet())) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    unsupportedError(new IllegalArgumentException("Unknown argument in motion_sync.read")));
        }
        return new McpRegisteredTool.PrepareResult.Ready<>(Boolean.TRUE);
    }

    private ReadSnapshot snapshotRead(final Boolean unused) {
        try {
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final MotionSyncSettings settings = active.model().motionSyncSettings();
            return new ReadSnapshot(active.binding(), settings, null);
        } catch (RuntimeException failure) {
            return new ReadSnapshot(null, null, failure);
        }
    }

    private Map<String, Object> computeRead(final ReadSnapshot snapshot) {
        if (snapshot.failure() != null) {
            return unsupportedError(snapshot.failure());
        }
        try {
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", snapshot.binding());
            output.put("settingCount", snapshot.settings().settings().size());
            output.put("settings", projectSettings(snapshot.settings().settings()));
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    private Map<String, Object> applyStandalone(final Map<String, Object> args) {
        try {
            McpRequestRegistry.throwIfCancelled();
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.apply");
            }
            final Map<String, Object> expectedState = parseOptionalBindingWave1State(args.get("expectedState"));
            final String operation = requiredText(args, "operation");
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }
            if (OP_REPLACE.equals(operation)) {
                final List<MotionSyncSettings.Setting> parsed = parseSettings(args.get("settings"));
                final ReplaceSnapshot snapshot = execution.ui(() -> {
                    final McpStoredAuthoringDomain.Context active = contextSupplier.get();
                    if (!matchesOptionalBindingWave1State(expectedState, active.binding())) {
                        return ReplaceSnapshot.staleState();
                    }
                    final MotionSyncSettings updated =
                            active.model().replaceMotionSyncSettings(new MotionSyncSettings.DocumentSpec(parsed));
                    return readbackReplace(updated);
                });
                McpRequestRegistry.throwIfCancelled();
                if (snapshot.stale()) {
                    return staleStateError();
                }
                return projectReplaceOutput(snapshot.updated(), snapshot.state(), snapshot.readbackUnavailable());
            }
            // OP_BAKE: stage authorized WAV payload and temp file off-EDT; hop to EDT only for host bake.
            final BakeInputs inputs = parseBakeInputs(args);
            final byte[] wavBytes = readAuthorizedBytes(inputs.audioGrantId(), "wav", MAX_AUDIO_BYTES);
            try {
                return PluginAtomicFiles.withTempFile("turboism-motionsync-", ".wav", wavBytes, stagedAudio -> {
                    final BakeSnapshot snapshot = execution.ui(() -> {
                        final McpStoredAuthoringDomain.Context active = contextSupplier.get();
                        if (!matchesOptionalBindingWave1State(expectedState, active.binding())) {
                            return BakeSnapshot.staleState();
                        }
                        final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                                inputs.settingId(),
                                stagedAudio,
                                inputs.framesPerSecond(),
                                inputs.startFrame(),
                                inputs.options(),
                                inputs.target());
                        final MotionSyncSettings.BakeResult result =
                                active.model().bakeMotionSync(request);
                        return readbackBake(result);
                    });
                    McpRequestRegistry.throwIfCancelled();
                    if (snapshot.stale()) {
                        return staleStateError();
                    }
                    return projectBakeOutput(snapshot.result(), snapshot.state(), snapshot.readbackUnavailable());
                });
            } catch (IOException io) {
                throw new IllegalStateException("Failed to stage authorized WAV audio for MotionSync baking", io);
            }
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    private Map<String, Object> applyInProcess(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.apply");
            }
            final Map<String, Object> expectedState = parseOptionalBindingWave1State(args.get("expectedState"));
            final String operation = requiredText(args, "operation");
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesOptionalBindingWave1State(expectedState, active.binding())) {
                return staleStateError();
            }

            final CubismModel model = active.model();
            if (OP_REPLACE.equals(operation)) {
                return applyReplaceInProcess(model, args);
            }
            return applyBakeInProcess(model, args);
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    private Map<String, Object> applyReplaceInProcess(final CubismModel model, final Map<String, Object> args) {
        final List<MotionSyncSettings.Setting> parsed = parseSettings(args.get("settings"));
        final MotionSyncSettings updated = model.replaceMotionSyncSettings(new MotionSyncSettings.DocumentSpec(parsed));
        final ReplaceSnapshot snapshot = readbackReplace(updated);
        return projectReplaceOutput(snapshot.updated(), snapshot.state(), snapshot.readbackUnavailable());
    }

    private Map<String, Object> applyBakeInProcess(final CubismModel model, final Map<String, Object> args) {
        final BakeInputs inputs = parseBakeInputs(args);
        final byte[] wavBytes = readAuthorizedBytes(inputs.audioGrantId(), "wav", MAX_AUDIO_BYTES);

        try {
            return PluginAtomicFiles.withTempFile("turboism-motionsync-", ".wav", wavBytes, tempAudio -> {
                final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                        inputs.settingId(),
                        tempAudio,
                        inputs.framesPerSecond(),
                        inputs.startFrame(),
                        inputs.options(),
                        inputs.target());
                final MotionSyncSettings.BakeResult result = model.bakeMotionSync(request);
                final BakeSnapshot snapshot = readbackBake(result);
                return projectBakeOutput(snapshot.result(), snapshot.state(), snapshot.readbackUnavailable());
            });
        } catch (IOException io) {
            throw new IllegalStateException("Failed to stage authorized WAV audio for MotionSync baking", io);
        }
    }

    private ReplaceSnapshot readbackReplace(final MotionSyncSettings updated) {
        try {
            return new ReplaceSnapshot(false, updated, contextSupplier.get().binding(), false);
        } catch (RuntimeException readbackFailure) {
            return new ReplaceSnapshot(false, updated, null, true);
        }
    }

    private BakeSnapshot readbackBake(final MotionSyncSettings.BakeResult result) {
        try {
            return new BakeSnapshot(false, result, contextSupplier.get().binding(), false);
        } catch (RuntimeException readbackFailure) {
            return new BakeSnapshot(false, result, null, true);
        }
    }

    // -------------------------------------------------------------------------
    // Presets tool (turboism.motion_sync.presets)
    // -------------------------------------------------------------------------

    private Map<String, Object> presets(final Map<String, Object> args) {
        try {
            if (!PRESETS_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.presets");
            }
            final String operation = requiredText(args, "operation");
            if (!PRESET_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", PRESET_OPERATIONS));
            }
            final MotionSyncService service = motionSyncSupplier.get();
            return switch (operation) {
                case OP_PRESETS_LIST -> {
                    final MotionSyncService.PresetCatalog catalog = execution.ui(service::listPresets);
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("available", catalog.available()),
                            entry("hasCustomizedPresets", catalog.hasCustomizedPresets()),
                            entry("presetCount", catalog.presets().size()),
                            entry("presets", projectPresets(catalog.presets()))));
                }
                case OP_PRESETS_GET -> {
                    final String idOrName = requiredText(args, "idOrName");
                    final Optional<MotionSyncService.PresetEntry> found = execution.ui(() -> service.preset(idOrName));
                    final Map<String, Object> output = new LinkedHashMap<>();
                    output.put("ok", true);
                    output.put("operation", operation);
                    output.put("found", found.isPresent());
                    found.ifPresent(entry -> output.put("preset", projectPreset(entry)));
                    yield envelope(Collections.unmodifiableMap(output));
                }
                case OP_PRESETS_CREATE -> {
                    final String id = requiredText(args, "id");
                    final String name = requiredText(args, "name");
                    final Optional<MotionSyncSettings.Mapping> mapping = args.get("mapping") == null
                            ? Optional.empty()
                            : Optional.of(parseMapping(args.get("mapping")));
                    final MotionSyncService.CreatePresetRequest request =
                            new MotionSyncService.CreatePresetRequest(id, name, mapping);
                    final MotionSyncService.PresetEntry created = execution.ui(() -> service.createPreset(request));
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE"),
                            entry("preset", projectPreset(created))));
                }
                case OP_PRESETS_RENAME -> {
                    final String presetId = requiredText(args, "presetId");
                    final String newName = requiredText(args, "newName");
                    final MotionSyncService.PresetEntry updated =
                            execution.ui(() -> service.renamePreset(presetId, newName));
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE"),
                            entry("preset", projectPreset(updated))));
                }
                case OP_PRESETS_DELETE -> {
                    final List<String> ids = parseStringList(args.get("presetIds"), "presetIds");
                    final MotionSyncService.DeletePresetsResult result = execution.ui(() -> service.deletePresets(ids));
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE"),
                            entry("deletedIds", result.deletedIds()),
                            entry("skippedDefaultIds", result.skippedDefaultIds())));
                }
                case OP_PRESETS_EXPORT_XML -> {
                    final String outputGrantId =
                            McpToolArgParsers.optionalRawString(args, "outputGrantId", MAX_ID_LENGTH, "");
                    // NativeMotionSyncServiceBridge stages/reads/deletes its temp XML file on the
                    // calling worker thread and dispatches only the host export call to EDT.
                    final byte[] xmlBytes = service.exportPresetsXml();
                    final Map<String, Object> output = new LinkedHashMap<>();
                    output.put("ok", true);
                    output.put("operation", operation);
                    output.put("byteLength", xmlBytes.length);
                    if (!outputGrantId.isBlank()) {
                        writeAuthorizedBytes(outputGrantId, "xml", xmlBytes, MAX_XML_BYTES);
                        output.put("undoEnvelope", "EXTERNAL_FILE_WRITE");
                        output.put("writtenToGrant", true);
                    } else {
                        output.put("xml", new String(xmlBytes, StandardCharsets.UTF_8));
                    }
                    yield envelope(Collections.unmodifiableMap(output));
                }
                case OP_PRESETS_EXPORT_JSON -> {
                    final List<MotionSyncSettings.Setting> settings = parseSettings(args.get("settings"));
                    final String outputGrantId =
                            McpToolArgParsers.optionalRawString(args, "outputGrantId", MAX_ID_LENGTH, "");
                    // NativeMotionSyncServiceBridge stages/reads/validates/deletes its temp JSON
                    // file on the calling worker thread and dispatches only the host export to EDT.
                    final MotionSyncService.MotionSyncJsonExportResult result = service.exportPresetsJson(settings);
                    final Map<String, Object> output = new LinkedHashMap<>();
                    output.put("ok", true);
                    output.put("operation", operation);
                    output.put("available", result.available());
                    output.put("settingCount", result.settingCount());
                    if (!outputGrantId.isBlank()) {
                        writeAuthorizedBytes(outputGrantId, "json", result.utf8Bytes(), MAX_JSON_BYTES);
                        output.put("undoEnvelope", "EXTERNAL_FILE_WRITE");
                        output.put("writtenToGrant", true);
                    } else {
                        output.put("json", result.json());
                    }
                    yield envelope(Collections.unmodifiableMap(output));
                }
                case OP_PRESETS_SAVE -> {
                    execution.ui(() -> {
                        service.savePresets();
                        return null;
                    });
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE")));
                }
                case OP_PRESETS_RESET -> {
                    final MotionSyncService.PresetCatalog catalog = execution.ui(service::resetPresets);
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE"),
                            entry("available", catalog.available()),
                            entry("hasCustomizedPresets", catalog.hasCustomizedPresets()),
                            entry("presetCount", catalog.presets().size()),
                            entry("presets", projectPresets(catalog.presets()))));
                }
                default -> throw new IllegalArgumentException("Unsupported presets operation: " + operation);
            };
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Standalone .motionsync3.json I/O tool (turboism.motion_sync.io)
    // -------------------------------------------------------------------------

    private Map<String, Object> ioStandalone(final Map<String, Object> args) {
        try {
            McpRequestRegistry.throwIfCancelled();
            if (!IO_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.io");
            }
            final String operation = requiredText(args, "operation");
            if (!IO_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", IO_OPERATIONS));
            }
            final MotionSyncService service = motionSyncSupplier.get();
            if (OP_IO_EXPORT_JSON.equals(operation)) {
                final String outputGrantId =
                        McpToolArgParsers.optionalRawString(args, "outputGrantId", MAX_ID_LENGTH, "");
                final MotionSyncService.MotionSyncJsonExportResult result = execution.ui(service::exportMotionSyncJson);
                McpRequestRegistry.throwIfCancelled();
                if (!outputGrantId.isBlank()) {
                    writeAuthorizedBytes(outputGrantId, "json", result.utf8Bytes(), MAX_JSON_BYTES);
                    return projectIoExportOutput(operation, result, true);
                }
                return projectIoExportOutput(operation, result, false);
            }
            // OP_IO_IMPORT_JSON: read authorized grant / inline bytes and stage temp file off-EDT.
            final Map<String, Object> expectedState = parseOptionalBindingWave1State(args.get("expectedState"));
            final byte[] jsonBytes = readIoImportBytes(args);
            try {
                return PluginAtomicFiles.withTempFile(
                        "turboism-motionsync-import-", ".motionsync3.json", jsonBytes, stagedJson -> {
                            final IoImportSnapshot snapshot = execution.ui(() -> {
                                final McpStoredAuthoringDomain.Context active = contextSupplier.get();
                                if (!matchesOptionalBindingWave1State(expectedState, active.binding())) {
                                    return IoImportSnapshot.staleState();
                                }
                                final MotionSyncService.MotionSyncJsonImportResult imported =
                                        service.importMotionSyncJson(stagedJson);
                                return readbackIoImport(imported);
                            });
                            McpRequestRegistry.throwIfCancelled();
                            if (snapshot.stale()) {
                                return staleStateError();
                            }
                            return projectIoImportOutput(
                                    operation, snapshot.imported(), snapshot.state(), snapshot.readbackUnavailable());
                        });
            } catch (IOException io) {
                throw new IllegalStateException("Failed to stage standalone .motionsync3.json for import", io);
            }
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    private Map<String, Object> ioInProcess(final Map<String, Object> args) {
        try {
            if (!IO_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.io");
            }
            final String operation = requiredText(args, "operation");
            if (!IO_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", IO_OPERATIONS));
            }
            final MotionSyncService service = motionSyncSupplier.get();
            if (OP_IO_EXPORT_JSON.equals(operation)) {
                final MotionSyncService.MotionSyncJsonExportResult result = service.exportMotionSyncJson();
                final String outputGrantId =
                        McpToolArgParsers.optionalRawString(args, "outputGrantId", MAX_ID_LENGTH, "");
                if (!outputGrantId.isBlank()) {
                    writeAuthorizedBytes(outputGrantId, "json", result.utf8Bytes(), MAX_JSON_BYTES);
                    return projectIoExportOutput(operation, result, true);
                }
                return projectIoExportOutput(operation, result, false);
            }
            // OP_IO_IMPORT_JSON
            final Map<String, Object> expectedState = parseOptionalBindingWave1State(args.get("expectedState"));
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesOptionalBindingWave1State(expectedState, active.binding())) {
                return staleStateError();
            }
            final byte[] jsonBytes = readIoImportBytes(args);
            final MotionSyncService.MotionSyncJsonImportResult imported = service.importMotionSyncJson(jsonBytes);
            final IoImportSnapshot snapshot = readbackIoImport(imported);
            return projectIoImportOutput(
                    operation, snapshot.imported(), snapshot.state(), snapshot.readbackUnavailable());
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    private byte[] readIoImportBytes(final Map<String, Object> args) {
        final String inputGrantId = McpToolArgParsers.optionalRawString(args, "inputGrantId", MAX_ID_LENGTH, "");
        final byte[] jsonBytes;
        if (!inputGrantId.isBlank()) {
            jsonBytes = readAuthorizedBytes(inputGrantId, "json", MAX_JSON_BYTES);
        } else if (args.get("json") instanceof String inlineJson && !inlineJson.isBlank()) {
            jsonBytes = inlineJson.getBytes(StandardCharsets.UTF_8);
        } else {
            throw new IllegalArgumentException("import_json requires either inputGrantId or a non-blank json payload.");
        }
        if (jsonBytes.length == 0) {
            throw new IllegalArgumentException("MotionSync JSON payload must not be empty.");
        }
        if (jsonBytes.length > MAX_JSON_BYTES) {
            throw new IllegalArgumentException(
                    "MotionSync JSON payload exceeds maximum size of " + MAX_JSON_BYTES + " bytes.");
        }
        return jsonBytes;
    }

    private IoImportSnapshot readbackIoImport(final MotionSyncService.MotionSyncJsonImportResult imported) {
        try {
            return new IoImportSnapshot(false, imported, contextSupplier.get().binding(), false);
        } catch (RuntimeException readbackFailure) {
            return new IoImportSnapshot(false, imported, null, true);
        }
    }
    // -------------------------------------------------------------------------
    // OWViewer Audio Preview tool (turboism.motion_sync.ow_preview)
    // -------------------------------------------------------------------------

    private Map<String, Object> owPreview(final Map<String, Object> args) {
        try {
            if (!OW_PREVIEW_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.ow_preview");
            }
            final String operation = requiredText(args, "operation");
            if (!OW_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OW_OPERATIONS));
            }
            final MotionSyncService service = motionSyncSupplier.get();
            return switch (operation) {
                case OP_OW_STATE -> {
                    final MotionSyncService.OwAudioPreviewState state = execution.ui(service::owAudioState);
                    yield envelope(projectOwState(operation, null, state));
                }
                case OP_OW_LOAD_AUDIO -> {
                    final String audioGrantId = requiredText(args, "audioGrantId");
                    final byte[] wavBytes = readAuthorizedBytes(audioGrantId, "wav", MAX_AUDIO_BYTES);
                    try {
                        yield PluginAtomicFiles.withTempFile(
                                "turboism-ow-motionsync-", ".wav", wavBytes, stagedAudio -> {
                                    final MotionSyncService.OwAudioPreviewState updated =
                                            execution.ui(() -> service.loadOwAudio(stagedAudio));
                                    return envelope(projectOwState(operation, "LIVE_PREVIEW_SESSION", updated));
                                });
                    } catch (IOException io) {
                        throw new IllegalStateException(
                                "Failed to stage authorized WAV audio for OWViewer preview", io);
                    }
                }
                case OP_OW_CONTROL -> {
                    final String rawAction = McpToolArgParsers.optionalRawString(args, "action", MAX_ID_LENGTH, "");
                    final MotionSyncService.OwAudioControlAction action = rawAction.isBlank()
                            ? null
                            : MotionSyncService.OwAudioControlAction.valueOf(rawAction.toUpperCase(Locale.ROOT));
                    final Boolean repeat = args.get("repeat") instanceof Boolean b ? b : null;
                    if (args.containsKey("repeat") && args.get("repeat") != null && repeat == null) {
                        throw new IllegalArgumentException("repeat must be a boolean");
                    }
                    final String selectedSettingId =
                            McpToolArgParsers.optionalRawString(args, "selectedSettingId", MAX_ID_LENGTH, "");
                    final MotionSyncService.OwAudioControlRequest request = new MotionSyncService.OwAudioControlRequest(
                            action, repeat, selectedSettingId.isBlank() ? null : selectedSettingId);
                    final MotionSyncService.OwAudioPreviewState updated =
                            execution.ui(() -> service.controlOwAudio(request));
                    yield envelope(projectOwState(operation, "LIVE_PREVIEW_SESSION", updated));
                }
                case OP_OW_ANALYZED_RESULT -> {
                    final OwAnalyzedSnapshot snapshot = execution.ui(() -> {
                        final MotionSyncService.OwAudioPreviewState state = service.owAudioState();
                        final Optional<MotionSyncService.OwAnalyzedResult> analyzed =
                                state.analyzedResultSupported() ? service.owAnalyzedResult() : Optional.empty();
                        return new OwAnalyzedSnapshot(state, analyzed);
                    });
                    final MotionSyncService.OwAudioPreviewState state = snapshot.state();
                    final Map<String, Object> output = new LinkedHashMap<>();
                    output.put("ok", true);
                    output.put("operation", operation);
                    output.put("available", state.available());
                    output.put("viewerOpen", state.viewerOpen());
                    output.put("analyzedResultSupported", state.analyzedResultSupported());
                    output.put("capabilityNote", state.capabilityNote());
                    snapshot.analyzed().ifPresent(res -> output.put("analyzedResult", projectAnalyzedResult(res)));
                    yield envelope(Collections.unmodifiableMap(output));
                }
                default -> throw new IllegalArgumentException("Unsupported ow_preview operation: " + operation);
            };
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Headless Native Audio Analysis tool (turboism.motion_sync.analyze_headless)
    // -------------------------------------------------------------------------

    private Map<String, Object> analyzeHeadless(final Map<String, Object> args) {
        try {
            McpRequestRegistry.throwIfCancelled();
            if (!ANALYZE_HEADLESS_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.analyze_headless");
            }
            final String operation = requiredText(args, "operation");
            if (!HEADLESS_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException(
                        "operation must be one of " + String.join(", ", HEADLESS_OPERATIONS));
            }
            final MotionSyncService service = motionSyncSupplier.get();
            if (OP_HEADLESS_ENGINE_INFO.equals(operation)) {
                final MotionSyncService.HeadlessEngineInfo info = service.headlessEngineInfo();
                return envelope(projectHeadlessEngineInfo(operation, info));
            }
            final HeadlessAnalyzeInputs inputs = parseHeadlessAnalyzeInputs(args);
            final MotionSyncService.HeadlessAnalysisResult result;
            if (inputs.audioGrantId().isPresent()) {
                final byte[] wavBytes =
                        readAuthorizedBytes(inputs.audioGrantId().get(), "wav", MAX_AUDIO_BYTES);
                try {
                    result = PluginAtomicFiles.withTempFile(
                            "turboism-headless-motionsync-", ".wav", wavBytes, stagedAudio -> {
                                final MotionSyncService.HeadlessAnalysisRequest request =
                                        new MotionSyncService.HeadlessAnalysisRequest(
                                                Optional.of(stagedAudio),
                                                Optional.empty(),
                                                Optional.empty(),
                                                inputs.settingId(),
                                                inputs.setting(),
                                                inputs.mapping(),
                                                inputs.framesPerSecond(),
                                                inputs.startFrame(),
                                                inputs.endFrame(),
                                                inputs.frameStep(),
                                                inputs.audioLevelEffectRatio());
                                return service.analyzeAudioHeadless(request);
                            });
                } catch (IOException io) {
                    throw new IllegalStateException(
                            "Failed to stage authorized WAV audio for headless MotionSync analysis", io);
                }
            } else {
                final MotionSyncService.HeadlessAnalysisRequest request = new MotionSyncService.HeadlessAnalysisRequest(
                        Optional.empty(),
                        Optional.empty(),
                        inputs.pcmAudio(),
                        inputs.settingId(),
                        inputs.setting(),
                        inputs.mapping(),
                        inputs.framesPerSecond(),
                        inputs.startFrame(),
                        inputs.endFrame(),
                        inputs.frameStep(),
                        inputs.audioLevelEffectRatio());
                result = service.analyzeAudioHeadless(request);
            }
            return envelope(projectHeadlessAnalysisResult(operation, result));
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    record HeadlessAnalyzeInputs(
            Optional<String> audioGrantId,
            Optional<MotionSyncService.PcmAudioBuffer> pcmAudio,
            Optional<String> settingId,
            Optional<MotionSyncSettings.Setting> setting,
            Optional<MotionSyncSettings.Mapping> mapping,
            double framesPerSecond,
            int startFrame,
            Optional<Integer> endFrame,
            int frameStep,
            float audioLevelEffectRatio) {}

    private record ReadSnapshot(Map<String, Object> binding, MotionSyncSettings settings, RuntimeException failure) {}

    record BakeInputs(
            String settingId,
            String audioGrantId,
            double framesPerSecond,
            int startFrame,
            MotionSyncSettings.BakeOptions options,
            Optional<MotionSyncSettings.BakeTarget> target) {}

    private record ReplaceSnapshot(
            boolean stale, MotionSyncSettings updated, Map<String, Object> state, boolean readbackUnavailable) {
        static ReplaceSnapshot staleState() {
            return new ReplaceSnapshot(true, null, null, false);
        }
    }

    private record BakeSnapshot(
            boolean stale,
            MotionSyncSettings.BakeResult result,
            Map<String, Object> state,
            boolean readbackUnavailable) {
        static BakeSnapshot staleState() {
            return new BakeSnapshot(true, null, null, false);
        }
    }

    private record IoImportSnapshot(
            boolean stale,
            MotionSyncService.MotionSyncJsonImportResult imported,
            Map<String, Object> state,
            boolean readbackUnavailable) {
        static IoImportSnapshot staleState() {
            return new IoImportSnapshot(true, null, null, false);
        }
    }

    private record OwAnalyzedSnapshot(
            MotionSyncService.OwAudioPreviewState state, Optional<MotionSyncService.OwAnalyzedResult> analyzed) {}

    private byte[] readAuthorizedBytes(final String grantId, final String extension, final int maxBytes) {
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease = grants.consume(session, grantId, UserFileMode.READ, extension)) {
            final UserFileReadResult<byte[]> read =
                    execution.stage(() -> userFiles.readBytesBounded(lease.handle(), maxBytes));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                throw new IllegalArgumentException("Failed to read authorized " + extension + " payload");
            }
            return read.value().get();
        }
    }

    private void writeAuthorizedBytes(
            final String grantId, final String extension, final byte[] bytes, final int maxBytes) {
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease = grants.consume(session, grantId, UserFileMode.WRITE, extension)) {
            execution.stage(() -> userFiles.writeBytesAtomicBounded(lease.handle(), bytes, maxBytes));
        }
    }
}

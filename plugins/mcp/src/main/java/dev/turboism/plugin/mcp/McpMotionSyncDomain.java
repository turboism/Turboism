package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpDomainSupport.optionalBoolean;
import static dev.turboism.plugin.mcp.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.McpDomainSupport.unsupportedError;
import static dev.turboism.plugin.mcp.McpExpectedState.matchesOptionalBindingWave1State;
import static dev.turboism.plugin.mcp.McpExpectedState.optionalBindingWave1Schema;
import static dev.turboism.plugin.mcp.McpExpectedState.parseOptionalBindingWave1State;
import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * Exposes Cubism 5.1+ MotionSync settings inspection, transaction-eligible modeling settings
 * replacement, and non-dialog programmatic animation timeline baking through cohesive MCP tools.
 *
 * <p>Modeling-versus-animation Undo boundary: {@link #OP_REPLACE} mutates the active model's
 * {@code CMotionSyncSettings} on the modeling {@code EditMode} and joins ambient modeling
 * transactions, whereas {@link #OP_BAKE} mutates an animation scene timeline on the animation
 * document's {@code ACEditMode} / {@code AnimationBakingBridge} and therefore remains a standalone
 * Undo operation ({@code transactionEligible = false}).
 */
final class McpMotionSyncDomain {

    static final String READ = "turboism.motion_sync.read";
    static final String APPLY = "turboism.motion_sync.apply";
    static final String PRESETS = "turboism.motion_sync.presets";
    static final String IO = "turboism.motion_sync.io";
    static final String OW_PREVIEW = "turboism.motion_sync.ow_preview";

    static final String OP_REPLACE = "replace";
    static final String OP_BAKE = "bake";
    static final String OP_PRESETS_LIST = "list";
    static final String OP_PRESETS_GET = "get";
    static final String OP_PRESETS_CREATE = "create";
    static final String OP_PRESETS_RENAME = "rename";
    static final String OP_PRESETS_DELETE = "delete";
    static final String OP_PRESETS_EXPORT_XML = "export_xml";
    static final String OP_PRESETS_EXPORT_JSON = "export_json";
    static final String OP_PRESETS_SAVE = "save";
    static final String OP_PRESETS_RESET = "reset";
    static final String OP_IO_EXPORT_JSON = "export_json";
    static final String OP_IO_IMPORT_JSON = "import_json";
    static final String OP_OW_STATE = "state";
    static final String OP_OW_LOAD_AUDIO = "load_audio";
    static final String OP_OW_CONTROL = "control";
    static final String OP_OW_ANALYZED_RESULT = "analyzed_result";

    private static final List<String> OPERATIONS = List.of(OP_REPLACE, OP_BAKE);
    private static final List<String> PRESET_OPERATIONS = List.of(
            OP_PRESETS_LIST,
            OP_PRESETS_GET,
            OP_PRESETS_CREATE,
            OP_PRESETS_RENAME,
            OP_PRESETS_DELETE,
            OP_PRESETS_EXPORT_XML,
            OP_PRESETS_EXPORT_JSON,
            OP_PRESETS_SAVE,
            OP_PRESETS_RESET);
    private static final List<String> IO_OPERATIONS = List.of(OP_IO_EXPORT_JSON, OP_IO_IMPORT_JSON);
    private static final List<String> OW_OPERATIONS =
            List.of(OP_OW_STATE, OP_OW_LOAD_AUDIO, OP_OW_CONTROL, OP_OW_ANALYZED_RESULT);
    private static final List<String> OW_CONTROL_ACTIONS =
            List.of("RESTART", "RESUME", "STOP", "CLOSE_CLIP", "RESET_POSITION", "CLEAR", "SYNC_STATE");

    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_SETTINGS = 64;
    private static final int MAX_ITEMS = 128;
    private static final int MAX_AUDIO_BYTES = 64 * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    private static final int MAX_XML_BYTES = 8 * 1024 * 1024;
    private static final Set<String> READ_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS = Set.of(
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

    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;
    private final Supplier<MotionSyncService> motionSyncSupplier;

    McpMotionSyncDomain(
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this(userFiles, grants, execution, contextSupplier, MotionSyncService::unavailable);
    }

    McpMotionSyncDomain(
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

    McpToolCatalog tools() {
        final List<String> allVersions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final List<String> versions =
                ReviewedVersions.since("5.1.00").stream().sorted().toList();
        final List<String> analyzedVersions =
                ReviewedVersions.since("5.2.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.motion-sync.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads active model MotionSync settings on Cubism 5.1.00+ with a fresh state token."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.motion-sync.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REPLACE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Replaces active model MotionSync settings and joins active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_BAKE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Analyzes an authorized WAV audio grant with Cubism's MotionSync engine and "
                                                        + "optionally bakes curves into an animation scene without opening UI dialogs. "
                                                        + "Standalone animation-timeline Undo write (not modeling-transaction eligible: "
                                                        + "targets the animation scene ACEditMode rather than the modeling EditMode)."))),
                        execution,
                        this::apply),
                McpRegisteredTool.typed(
                        presetsDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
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
                        this::io),
                McpRegisteredTool.typed(
                        owPreviewDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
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
                        this::owPreview)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!READ_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.read");
            }
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final MotionSyncSettings settings = active.model().motionSyncSettings();
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            output.put("settingCount", settings.settings().size());
            output.put("settings", projectSettings(settings.settings()));
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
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
                return unsupportedError(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; "
                                + "re-read motion_sync.read.");
            }

            final CubismModel model = active.model();
            if (OP_REPLACE.equals(operation)) {
                return applyReplace(model, args);
            }
            return applyBake(model, args);
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    private Map<String, Object> applyReplace(final CubismModel model, final Map<String, Object> args) {
        final List<MotionSyncSettings.Setting> parsed = parseSettings(args.get("settings"));
        final MotionSyncSettings updated = model.replaceMotionSyncSettings(new MotionSyncSettings.DocumentSpec(parsed));
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", OP_REPLACE);
        output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
        output.put("settingCount", updated.settings().size());
        output.put("settings", projectSettings(updated.settings()));
        try {
            output.put("state", contextSupplier.get().binding());
        } catch (RuntimeException readbackFailure) {
            output.put("readbackUnavailable", true);
        }
        return envelope(Collections.unmodifiableMap(output));
    }

    private Map<String, Object> applyBake(final CubismModel model, final Map<String, Object> args) {
        final String settingId = requiredText(args, "settingId");
        final String audioGrantId = requiredText(args, "audioGrantId");
        final double framesPerSecond =
                args.containsKey("framesPerSecond") ? requiredDouble(args, "framesPerSecond") : 30.0;
        final int startFrame = args.containsKey("startFrame") ? requiredInt(args, "startFrame") : 0;
        final MotionSyncSettings.BakeOptions options = parseBakeOptions(args.get("options"));
        final Optional<MotionSyncSettings.BakeTarget> target = parseBakeTarget(args.get("target"));

        final String session = McpRequestRegistry.currentSessionId();
        final byte[] wavBytes;
        try (McpFileGrantDomain.Lease lease = grants.consume(session, audioGrantId, UserFileMode.READ, "wav")) {
            final UserFileReadResult<byte[]> read =
                    execution.stage(() -> userFiles.readBytesBounded(lease.handle(), MAX_AUDIO_BYTES));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                throw new IllegalArgumentException("Failed to read authorized wav audio payload");
            }
            wavBytes = read.value().get();
        }

        Path tempAudio = null;
        try {
            tempAudio = Files.createTempFile("turboism-motionsync-", ".wav");
            Files.write(tempAudio, wavBytes);
            final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                    settingId, tempAudio, framesPerSecond, startFrame, options, target);
            final MotionSyncSettings.BakeResult result = model.bakeMotionSync(request);
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_BAKE);
            output.put("undoEnvelope", result.keyframesWritten() > 0 ? "STANDALONE_NATIVE_UNDO" : "READ_ONLY_ANALYSIS");
            output.put("settingId", result.settingId());
            output.put("framesPerSecond", result.framesPerSecond());
            output.put("startFrame", result.startFrame());
            output.put("frameCount", result.frameCount());
            output.put("keyframesWritten", result.keyframesWritten());
            output.put(
                    "bakedParameterIds",
                    result.parameterKeyframes().keySet().stream()
                            .map(ParameterId::value)
                            .toList());
            final List<Map<String, Object>> curves =
                    new ArrayList<>(result.parameterKeyframes().size());
            for (final Map.Entry<ParameterId, List<MotionSyncSettings.BakedKeyframe>> entry :
                    result.parameterKeyframes().entrySet()) {
                final List<Map<String, Object>> keyframes =
                        new ArrayList<>(entry.getValue().size());
                for (final MotionSyncSettings.BakedKeyframe kf : entry.getValue()) {
                    keyframes.add(linked(entry("frame", kf.frame()), entry("value", kf.value())));
                }
                curves.add(linked(
                        entry("parameterId", entry.getKey().value()),
                        entry("keyframes", Collections.unmodifiableList(keyframes))));
            }
            output.put("parameterKeyframes", Collections.unmodifiableList(curves));
            try {
                output.put("state", contextSupplier.get().binding());
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (IOException io) {
            throw new IllegalStateException("Failed to stage authorized WAV audio for MotionSync baking", io);
        } finally {
            if (tempAudio != null) {
                try {
                    Files.deleteIfExists(tempAudio);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp staging file.
                }
            }
        }
    }

    private static List<Map<String, Object>> projectSettings(final List<MotionSyncSettings.Setting> settings) {
        final List<Map<String, Object>> rows = new ArrayList<>(settings.size());
        for (final MotionSyncSettings.Setting setting : settings) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", setting.id());
            row.put("name", setting.name());
            row.put("readyForAnalyze", setting.readyForAnalyze());
            final MotionSyncSettings.PostProcessing pp = setting.postProcessing();
            row.put(
                    "postProcessing",
                    linked(
                            entry("blendPercentage", pp.blendPercentage()),
                            entry("smoothAmount", pp.smoothAmount()),
                            entry("sampleRate", pp.sampleRate())));
            final MotionSyncSettings.Mapping mapping = setting.mapping();
            final List<Map<String, Object>> cubismParams =
                    new ArrayList<>(mapping.cubismParameters().size());
            for (final MotionSyncSettings.CubismParameter p : mapping.cubismParameters()) {
                cubismParams.add(linked(
                        entry("parameterId", p.parameterId().value()),
                        entry("name", p.name()),
                        entry("min", p.min()),
                        entry("max", p.max()),
                        entry("damper", p.damper()),
                        entry("smooth", p.smooth())));
            }
            final List<Map<String, Object>> audioParams =
                    new ArrayList<>(mapping.audioParameters().size());
            for (final MotionSyncSettings.AudioParameter a : mapping.audioParameters()) {
                final Map<String, Object> audioMap = new LinkedHashMap<>();
                audioMap.put("audioId", a.audioId());
                audioMap.put("name", a.name());
                a.min().ifPresent(v -> audioMap.put("min", v));
                a.max().ifPresent(v -> audioMap.put("max", v));
                audioMap.put("scale", a.scale());
                audioMap.put("enabled", a.enabled());
                audioParams.add(Collections.unmodifiableMap(audioMap));
            }
            final List<Map<String, Object>> mappingItems =
                    new ArrayList<>(mapping.mappingItems().size());
            for (final Map.Entry<String, MotionSyncSettings.MappingItem> entry :
                    mapping.mappingItems().entrySet()) {
                final MotionSyncSettings.MappingItem item = entry.getValue();
                final List<Map<String, Object>> detailsList =
                        new ArrayList<>(item.details().size());
                for (final Map.Entry<ParameterId, MotionSyncSettings.MappingDetail> dEntry :
                        item.details().entrySet()) {
                    final Map<String, Object> detailObj = new LinkedHashMap<>();
                    detailObj.put("parameterId", dEntry.getKey().value());
                    if (dEntry.getValue() instanceof MotionSyncSettings.ShapeDetail shape) {
                        detailObj.put("type", "SHAPE");
                        detailObj.put("audioId", shape.audioId());
                        detailObj.put("target", shape.target());
                    } else if (dEntry.getValue() instanceof MotionSyncSettings.InfluencyDetail inf) {
                        detailObj.put("type", "INFLUENCY");
                        detailObj.put("audioId", inf.audioId());
                        detailObj.put("influence", inf.influence());
                        detailObj.put("scale", inf.scale());
                        detailObj.put("reverse", inf.reverse());
                    }
                    detailsList.add(Collections.unmodifiableMap(detailObj));
                }
                mappingItems.add(linked(
                        entry("audioId", item.audioId()),
                        entry("type", item.type().name()),
                        entry("details", Collections.unmodifiableList(detailsList))));
            }
            row.put(
                    "mapping",
                    linked(
                            entry("syncType", mapping.syncType().name()),
                            entry("useCase", mapping.useCase().name()),
                            entry("cubismParameters", cubismParams),
                            entry("audioParameters", audioParams),
                            entry("mappingItems", Collections.unmodifiableList(mappingItems))));
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static List<MotionSyncSettings.Setting> parseSettings(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("settings must be an array");
        }
        if (list.size() > MAX_SETTINGS) {
            throw new IllegalArgumentException("settings exceeds maximum size " + MAX_SETTINGS);
        }
        final List<MotionSyncSettings.Setting> result = new ArrayList<>(list.size());
        for (final Object item : list) {
            final Map<String, Object> map = asMap(item, "setting");
            final String id = requiredText(map, "id");
            final String name = optionalText(map, "name", "");
            final Map<String, Object> ppMap = asMap(map.get("postProcessing"), "postProcessing");
            final MotionSyncSettings.PostProcessing pp = new MotionSyncSettings.PostProcessing(
                    requiredFloat(ppMap, "blendPercentage"),
                    requiredInt(ppMap, "smoothAmount"),
                    requiredFloat(ppMap, "sampleRate"));
            final Map<String, Object> mMap = asMap(map.get("mapping"), "mapping");
            final MotionSyncSettings.SyncType syncType =
                    MotionSyncSettings.SyncType.valueOf(optionalText(mMap, "syncType", "CRI"));
            final MotionSyncSettings.UseCaseType useCase =
                    MotionSyncSettings.UseCaseType.valueOf(optionalText(mMap, "useCase", "MOUTH"));
            final List<MotionSyncSettings.CubismParameter> cubismParams =
                    parseCubismParameters(mMap.get("cubismParameters"));
            final List<MotionSyncSettings.AudioParameter> audioParams =
                    parseAudioParameters(mMap.get("audioParameters"));
            final Map<String, MotionSyncSettings.MappingItem> mappingItems =
                    parseMappingItems(mMap.get("mappingItems"));
            final MotionSyncSettings.Mapping mapping =
                    new MotionSyncSettings.Mapping(syncType, useCase, cubismParams, audioParams, mappingItems);
            result.add(new MotionSyncSettings.Setting(id, name, true, pp, mapping));
        }
        return result;
    }

    private static List<MotionSyncSettings.CubismParameter> parseCubismParameters(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("cubismParameters must be an array up to " + MAX_ITEMS + " entries");
        }
        final List<MotionSyncSettings.CubismParameter> result = new ArrayList<>(list.size());
        for (final Object entry : list) {
            final Map<String, Object> map = asMap(entry, "cubismParameter");
            result.add(new MotionSyncSettings.CubismParameter(
                    new ParameterId(requiredText(map, "parameterId")),
                    optionalText(map, "name", ""),
                    requiredFloat(map, "min"),
                    requiredFloat(map, "max"),
                    requiredFloat(map, "damper"),
                    requiredInt(map, "smooth")));
        }
        return result;
    }

    private static List<MotionSyncSettings.AudioParameter> parseAudioParameters(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("audioParameters must be an array up to " + MAX_ITEMS + " entries");
        }
        final List<MotionSyncSettings.AudioParameter> result = new ArrayList<>(list.size());
        for (final Object entry : list) {
            final Map<String, Object> map = asMap(entry, "audioParameter");
            result.add(new MotionSyncSettings.AudioParameter(
                    requiredText(map, "audioId"),
                    optionalText(map, "name", ""),
                    optionalFloat(map, "min"),
                    optionalFloat(map, "max"),
                    requiredFloat(map, "scale"),
                    optionalBoolean(map, "enabled", true)));
        }
        return result;
    }

    private static Map<String, MotionSyncSettings.MappingItem> parseMappingItems(final Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("mappingItems must be an array up to " + MAX_ITEMS + " entries");
        }
        final Map<String, MotionSyncSettings.MappingItem> result = new LinkedHashMap<>(list.size());
        for (final Object entry : list) {
            final Map<String, Object> itemMap = asMap(entry, "mappingItem");
            final String audioId = requiredText(itemMap, "audioId");
            final MotionSyncSettings.MappingType type =
                    MotionSyncSettings.MappingType.valueOf(requiredText(itemMap, "type"));
            final Object detailsRawObj = itemMap.get("details");
            if (!(detailsRawObj instanceof List<?> detailsList) || detailsList.size() > MAX_ITEMS) {
                throw new IllegalArgumentException("details must be an array up to " + MAX_ITEMS + " entries");
            }
            final Map<ParameterId, MotionSyncSettings.MappingDetail> details = new LinkedHashMap<>(detailsList.size());
            for (final Object detailEntry : detailsList) {
                final Map<String, Object> dMap = asMap(detailEntry, "detail");
                final ParameterId paramId = new ParameterId(requiredText(dMap, "parameterId"));
                final String detailAudioId = optionalText(dMap, "audioId", audioId);
                final MotionSyncSettings.MappingDetail detail =
                        switch (type) {
                            case SHAPE ->
                                new MotionSyncSettings.ShapeDetail(detailAudioId, requiredFloat(dMap, "target"));
                            case INFLUENCY ->
                                new MotionSyncSettings.InfluencyDetail(
                                        detailAudioId,
                                        requiredFloat(dMap, "influence"),
                                        requiredFloat(dMap, "scale"),
                                        optionalBoolean(dMap, "reverse", false));
                        };
                details.put(paramId, detail);
            }
            result.put(audioId, new MotionSyncSettings.MappingItem(audioId, type, details));
        }
        return result;
    }

    private static MotionSyncSettings.BakeOptions parseBakeOptions(final Object raw) {
        if (raw == null) {
            return MotionSyncSettings.BakeOptions.defaults();
        }
        final Map<String, Object> map = asMap(raw, "options");
        final boolean makingCurve = optionalBoolean(map, "makingCurve", true);
        final boolean adjustTrackLength = optionalBoolean(map, "adjustTrackLength", false);
        final float audioLevelLimit = map.containsKey("audioLevelLimit") ? requiredFloat(map, "audioLevelLimit") : 0.0f;
        final float audioLevelEffectRatio =
                map.containsKey("audioLevelEffectRatio") ? requiredFloat(map, "audioLevelEffectRatio") : 1.0f;
        return new MotionSyncSettings.BakeOptions(
                makingCurve, adjustTrackLength, audioLevelLimit, audioLevelEffectRatio);
    }

    private static Optional<MotionSyncSettings.BakeTarget> parseBakeTarget(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        final Map<String, Object> map = asMap(raw, "target");
        return Optional.of(new MotionSyncSettings.BakeTarget(
                requiredText(map, "animationName"), requiredText(map, "sceneGuid"), requiredText(map, "trackGuid")));
    }

    private static Map<String, Object> asMap(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(name + " keys must be strings");
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static String optionalText(final Map<String, Object> map, final String key, final String fallback) {
        final Object raw = map.get(key);
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof String text) || text.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException(key + " must be a string up to " + MAX_ID_LENGTH + " chars");
        }
        return text;
    }

    private static float requiredFloat(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return value;
    }

    private static Optional<Float> optionalFloat(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return Optional.of(value);
    }

    private static double requiredDouble(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        final double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return value;
    }

    private static int requiredInt(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return number.intValue();
    }

    private static Map<String, Object> settingSchema() {
        final Map<String, Object> postProcSchema = object(
                linked(
                        entry("blendPercentage", Map.of("type", "number")),
                        entry("smoothAmount", nonNegativeInteger()),
                        entry("sampleRate", Map.of("type", "number"))),
                List.of("blendPercentage", "smoothAmount", "sampleRate"));
        final Map<String, Object> cubismParamSchema = object(
                linked(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("min", Map.of("type", "number")),
                        entry("max", Map.of("type", "number")),
                        entry("damper", Map.of("type", "number")),
                        entry("smooth", nonNegativeInteger())),
                List.of("parameterId", "name", "min", "max", "damper", "smooth"));
        final Map<String, Object> audioParamSchema = object(
                linked(
                        entry("audioId", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("min", Map.of("type", "number")),
                        entry("max", Map.of("type", "number")),
                        entry("scale", Map.of("type", "number")),
                        entry("enabled", Map.of("type", "boolean"))),
                List.of("audioId", "name", "scale", "enabled"));
        final Map<String, Object> detailSchema = object(
                linked(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("type", Map.of("type", "string", "enum", List.of("SHAPE", "INFLUENCY"))),
                        entry("audioId", text(MAX_ID_LENGTH)),
                        entry("target", Map.of("type", "number")),
                        entry("influence", Map.of("type", "number")),
                        entry("scale", Map.of("type", "number")),
                        entry("reverse", Map.of("type", "boolean"))),
                List.of("parameterId", "type", "audioId"));
        final Map<String, Object> mappingItemSchema = object(
                linked(
                        entry("audioId", text(MAX_ID_LENGTH)),
                        entry("type", Map.of("type", "string", "enum", List.of("SHAPE", "INFLUENCY"))),
                        entry("details", Map.of("type", "array", "items", detailSchema))),
                List.of("audioId", "type", "details"));
        final Map<String, Object> mappingSchema = object(
                linked(
                        entry("syncType", Map.of("type", "string", "enum", List.of("CRI"))),
                        entry("useCase", Map.of("type", "string", "enum", List.of("MOUTH", "COMMON"))),
                        entry("cubismParameters", Map.of("type", "array", "items", cubismParamSchema)),
                        entry("audioParameters", Map.of("type", "array", "items", audioParamSchema)),
                        entry("mappingItems", Map.of("type", "array", "items", mappingItemSchema))),
                List.of("syncType", "useCase", "cubismParameters", "audioParameters", "mappingItems"));
        return object(
                linked(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("readyForAnalyze", Map.of("type", "boolean")),
                        entry("postProcessing", postProcSchema),
                        entry("mapping", mappingSchema)),
                List.of("id", "name", "readyForAnalyze", "postProcessing", "mapping"));
    }

    private static Map<String, Object> readOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", optionalBindingWave1Schema()),
                        entry("settingCount", nonNegativeInteger()),
                        entry("settings", Map.of("type", "array", "items", settingSchema())),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        final Map<String, Object> keyframeSchema = object(
                linked(entry("frame", nonNegativeInteger()), entry("value", Map.of("type", "number"))),
                List.of("frame", "value"));
        final Map<String, Object> parameterCurveSchema = object(
                linked(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("keyframes", Map.of("type", "array", "items", keyframeSchema))),
                List.of("parameterId", "keyframes"));
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", optionalBindingWave1Schema()),
                        entry("settingCount", nonNegativeInteger()),
                        entry("settings", Map.of("type", "array", "items", settingSchema())),
                        entry("settingId", text(MAX_ID_LENGTH)),
                        entry("framesPerSecond", Map.of("type", "number")),
                        entry("startFrame", nonNegativeInteger()),
                        entry("frameCount", nonNegativeInteger()),
                        entry("keyframesWritten", nonNegativeInteger()),
                        entry("bakedParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("parameterKeyframes", Map.of("type", "array", "items", parameterCurveSchema)),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> readDefinition() {
        return readToolDefinition(
                READ,
                "Read MotionSync Settings",
                "Reads the active model's MotionSync settings (CMotionSyncSettingSourceSet) on Cubism "
                        + "5.1.00–5.3.05 and returns a fresh state token for turboism.motion_sync.apply.",
                object(Map.of(), List.of()),
                readOutputSchema());
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", optionalBindingWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("settings", Map.of("type", "array", "items", Map.of("type", "object"))),
                        entry("settingId", text(MAX_ID_LENGTH)),
                        entry("audioGrantId", text(MAX_ID_LENGTH)),
                        entry("framesPerSecond", Map.of("type", "number")),
                        entry("startFrame", nonNegativeInteger()),
                        entry("options", Map.of("type", "object")),
                        entry("target", Map.of("type", "object"))),
                List.of("expectedState", "operation"));
        return writeToolDefinition(
                APPLY,
                "Replace or Bake MotionSync Settings",
                "Replaces MotionSync settings (operation='replace') or runs non-dialog MotionSync analysis "
                        + "and curve baking from an authorized WAV grant (operation='bake') on Cubism "
                        + "5.1.00–5.3.05. All parameter IDs are validated against the active model before "
                        + "mutation. Requires a fresh expectedState token from turboism.motion_sync.read.",
                inputSchema,
                applyOutputSchema());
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
                    final MotionSyncService.PresetCatalog catalog = service.listPresets();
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
                    final Optional<MotionSyncService.PresetEntry> found = service.preset(idOrName);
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
                    final MotionSyncService.PresetEntry created =
                            service.createPreset(new MotionSyncService.CreatePresetRequest(id, name, mapping));
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE"),
                            entry("preset", projectPreset(created))));
                }
                case OP_PRESETS_RENAME -> {
                    final String presetId = requiredText(args, "presetId");
                    final String newName = requiredText(args, "newName");
                    final MotionSyncService.PresetEntry updated = service.renamePreset(presetId, newName);
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE"),
                            entry("preset", projectPreset(updated))));
                }
                case OP_PRESETS_DELETE -> {
                    final List<String> ids = parseStringList(args.get("presetIds"), "presetIds");
                    final MotionSyncService.DeletePresetsResult result = service.deletePresets(ids);
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE"),
                            entry("deletedIds", result.deletedIds()),
                            entry("skippedDefaultIds", result.skippedDefaultIds())));
                }
                case OP_PRESETS_EXPORT_XML -> {
                    final byte[] xmlBytes = service.exportPresetsXml();
                    final String outputGrantId = optionalText(args, "outputGrantId", "");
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
                    final MotionSyncService.MotionSyncJsonExportResult result = service.exportPresetsJson(settings);
                    final String outputGrantId = optionalText(args, "outputGrantId", "");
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
                    service.savePresets();
                    yield envelope(linked(
                            entry("ok", true),
                            entry("operation", operation),
                            entry("undoEnvelope", "EXTERNAL_PRESET_STORE")));
                }
                case OP_PRESETS_RESET -> {
                    final MotionSyncService.PresetCatalog catalog = service.resetPresets();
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

    private Map<String, Object> io(final Map<String, Object> args) {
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
                final String outputGrantId = optionalText(args, "outputGrantId", "");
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
                return envelope(Collections.unmodifiableMap(output));
            }
            // OP_IO_IMPORT_JSON
            final Map<String, Object> expectedState = parseOptionalBindingWave1State(args.get("expectedState"));
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesOptionalBindingWave1State(expectedState, active.binding())) {
                return unsupportedError(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; "
                                + "re-read motion_sync.read.");
            }
            final String inputGrantId = optionalText(args, "inputGrantId", "");
            final byte[] jsonBytes;
            if (!inputGrantId.isBlank()) {
                jsonBytes = readAuthorizedBytes(inputGrantId, "json", MAX_JSON_BYTES);
            } else if (args.get("json") instanceof String inlineJson && !inlineJson.isBlank()) {
                jsonBytes = inlineJson.getBytes(StandardCharsets.UTF_8);
            } else {
                throw new IllegalArgumentException(
                        "import_json requires either inputGrantId or a non-blank json payload.");
            }
            final MotionSyncService.MotionSyncJsonImportResult imported = service.importMotionSyncJson(jsonBytes);
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", operation);
            output.put("available", imported.available());
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            output.put("importedSettingCount", imported.importedSettingCount());
            output.put(
                    "settings",
                    imported.settings() == null
                            ? List.of()
                            : projectSettings(imported.settings().settings()));
            try {
                output.put("state", contextSupplier.get().binding());
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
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
                    final MotionSyncService.OwAudioPreviewState state = service.owAudioState();
                    yield envelope(projectOwState(operation, null, state));
                }
                case OP_OW_LOAD_AUDIO -> {
                    final String audioGrantId = requiredText(args, "audioGrantId");
                    final byte[] wavBytes = readAuthorizedBytes(audioGrantId, "wav", MAX_AUDIO_BYTES);
                    Path tempAudio = null;
                    try {
                        tempAudio = Files.createTempFile("turboism-ow-motionsync-", ".wav");
                        Files.write(tempAudio, wavBytes);
                        final MotionSyncService.OwAudioPreviewState updated = service.loadOwAudio(tempAudio);
                        yield envelope(projectOwState(operation, "LIVE_PREVIEW_SESSION", updated));
                    } catch (IOException io) {
                        throw new IllegalStateException(
                                "Failed to stage authorized WAV audio for OWViewer preview", io);
                    } finally {
                        if (tempAudio != null) {
                            try {
                                Files.deleteIfExists(tempAudio);
                            } catch (IOException ignored) {
                                // Best-effort cleanup of temp staging file.
                            }
                        }
                    }
                }
                case OP_OW_CONTROL -> {
                    final String rawAction = optionalText(args, "action", "");
                    final MotionSyncService.OwAudioControlAction action = rawAction.isBlank()
                            ? null
                            : MotionSyncService.OwAudioControlAction.valueOf(rawAction.toUpperCase(Locale.ROOT));
                    final Boolean repeat = args.get("repeat") instanceof Boolean b ? b : null;
                    if (args.containsKey("repeat") && args.get("repeat") != null && repeat == null) {
                        throw new IllegalArgumentException("repeat must be a boolean");
                    }
                    final String selectedSettingId = optionalText(args, "selectedSettingId", "");
                    final MotionSyncService.OwAudioControlRequest request = new MotionSyncService.OwAudioControlRequest(
                            action, repeat, selectedSettingId.isBlank() ? null : selectedSettingId);
                    final MotionSyncService.OwAudioPreviewState updated = service.controlOwAudio(request);
                    yield envelope(projectOwState(operation, "LIVE_PREVIEW_SESSION", updated));
                }
                case OP_OW_ANALYZED_RESULT -> {
                    final MotionSyncService.OwAudioPreviewState state = service.owAudioState();
                    final Optional<MotionSyncService.OwAnalyzedResult> analyzed =
                            state.analyzedResultSupported() ? service.owAnalyzedResult() : Optional.empty();
                    final Map<String, Object> output = new LinkedHashMap<>();
                    output.put("ok", true);
                    output.put("operation", operation);
                    output.put("available", state.available());
                    output.put("viewerOpen", state.viewerOpen());
                    output.put("analyzedResultSupported", state.analyzedResultSupported());
                    output.put("capabilityNote", state.capabilityNote());
                    analyzed.ifPresent(res -> output.put("analyzedResult", projectAnalyzedResult(res)));
                    yield envelope(Collections.unmodifiableMap(output));
                }
                default -> throw new IllegalArgumentException("Unsupported ow_preview operation: " + operation);
            };
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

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

    private static MotionSyncSettings.Mapping parseMapping(final Object raw) {
        final Map<String, Object> mMap = asMap(raw, "mapping");
        final MotionSyncSettings.SyncType syncType =
                MotionSyncSettings.SyncType.valueOf(optionalText(mMap, "syncType", "CRI"));
        final MotionSyncSettings.UseCaseType useCase =
                MotionSyncSettings.UseCaseType.valueOf(optionalText(mMap, "useCase", "MOUTH"));
        final List<MotionSyncSettings.CubismParameter> cubismParams =
                parseCubismParameters(mMap.get("cubismParameters"));
        final List<MotionSyncSettings.AudioParameter> audioParams = parseAudioParameters(mMap.get("audioParameters"));
        final Map<String, MotionSyncSettings.MappingItem> mappingItems = parseMappingItems(mMap.get("mappingItems"));
        return new MotionSyncSettings.Mapping(syncType, useCase, cubismParams, audioParams, mappingItems);
    }

    private static List<String> parseStringList(final Object raw, final String name) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException(name + " must be an array up to " + MAX_ITEMS + " entries");
        }
        final List<String> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(name + " entries must be non-blank strings");
            }
            out.add(text);
        }
        return out;
    }

    private static List<Map<String, Object>> projectPresets(final List<MotionSyncService.PresetEntry> presets) {
        final List<Map<String, Object>> rows = new ArrayList<>(presets.size());
        for (final MotionSyncService.PresetEntry entry : presets) {
            rows.add(projectPreset(entry));
        }
        return Collections.unmodifiableList(rows);
    }

    private static Map<String, Object> projectPreset(final MotionSyncService.PresetEntry entry) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", entry.id());
        map.put("name", entry.name());
        map.put("guid", entry.guid());
        map.put("builtIn", entry.builtIn());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> projectOwState(
            final String operation, final String undoEnvelope, final MotionSyncService.OwAudioPreviewState state) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", operation);
        if (undoEnvelope != null) {
            output.put("undoEnvelope", undoEnvelope);
        }
        output.put("available", state.available());
        output.put("viewerOpen", state.viewerOpen());
        output.put("audioLoaded", state.audioLoaded());
        output.put("audioFileName", state.audioFileName());
        output.put("playing", state.playing());
        output.put("repeat", state.repeat());
        output.put("positionMicroSec", state.positionMicroSec());
        output.put("selectedSettingId", state.selectedSettingId());
        output.put("analyzedResultSupported", state.analyzedResultSupported());
        output.put("capabilityNote", state.capabilityNote());
        state.analyzedResult().ifPresent(res -> output.put("analyzedResult", projectAnalyzedResult(res)));
        return Collections.unmodifiableMap(output);
    }

    private static Map<String, Object> projectAnalyzedResult(final MotionSyncService.OwAnalyzedResult result) {
        final List<Map<String, Object>> samples =
                new ArrayList<>(result.samples().size());
        for (final MotionSyncService.OwAnalyzedFrameSample sample : result.samples()) {
            samples.add(linked(
                    entry("frameIndex", sample.frameIndex()), entry("parameterValues", sample.parameterValues())));
        }
        return linked(
                entry("frameCount", result.frameCount()),
                entry("empty", result.empty()),
                entry("parameterIds", result.parameterIds()),
                entry("samples", Collections.unmodifiableList(samples)));
    }

    private static Map<String, Object> presetsDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("operation", Map.of("type", "string", "enum", PRESET_OPERATIONS)),
                        entry("idOrName", text(MAX_ID_LENGTH)),
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("mapping", Map.of("type", "object")),
                        entry("presetId", text(MAX_ID_LENGTH)),
                        entry("newName", text(MAX_ID_LENGTH)),
                        entry("presetIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("settings", Map.of("type", "array", "items", Map.of("type", "object"))),
                        entry("outputGrantId", text(MAX_ID_LENGTH))),
                List.of("operation"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", PRESET_OPERATIONS)),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("available", Map.of("type", "boolean")),
                        entry("hasCustomizedPresets", Map.of("type", "boolean")),
                        entry("presetCount", nonNegativeInteger()),
                        entry("presets", Map.of("type", "array", "items", Map.of("type", "object"))),
                        entry("found", Map.of("type", "boolean")),
                        entry("preset", Map.of("type", "object")),
                        entry("deletedIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("skippedDefaultIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("byteLength", nonNegativeInteger()),
                        entry("settingCount", nonNegativeInteger()),
                        entry("writtenToGrant", Map.of("type", "boolean")),
                        entry("xml", Map.of("type", "string")),
                        entry("json", Map.of("type", "string")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
        return writeToolDefinition(
                PRESETS,
                "Manage MotionSync Presets",
                "Lists, reads, creates, renames, deletes (preserving defaults without modal dialogs), "
                        + "exports (XML/JSON), saves, and resets Cubism MotionSync presets via MotionSyncPresetManager.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> ioDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", optionalBindingWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", IO_OPERATIONS)),
                        entry("outputGrantId", text(MAX_ID_LENGTH)),
                        entry("inputGrantId", text(MAX_ID_LENGTH)),
                        entry("json", Map.of("type", "string"))),
                List.of("operation"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", IO_OPERATIONS)),
                        entry("available", Map.of("type", "boolean")),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("settingCount", nonNegativeInteger()),
                        entry("importedSettingCount", nonNegativeInteger()),
                        entry("writtenToGrant", Map.of("type", "boolean")),
                        entry("json", Map.of("type", "string")),
                        entry("settings", Map.of("type", "array", "items", settingSchema())),
                        entry("state", optionalBindingWave1Schema()),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
        return writeToolDefinition(
                IO,
                "Standalone MotionSync JSON Import and Export",
                "Exports the active model's standalone .motionsync3.json without triggering a full MOC3 export "
                        + "(operation='export_json') or imports standalone .motionsync3.json inside a modeling Undo "
                        + "transaction (operation='import_json'). File I/O uses authorized UserFileAccessService grants.",
                inputSchema,
                outputSchema);
    }

    private static Map<String, Object> owPreviewDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("operation", Map.of("type", "string", "enum", OW_OPERATIONS)),
                        entry("audioGrantId", text(MAX_ID_LENGTH)),
                        entry("action", Map.of("type", "string", "enum", OW_CONTROL_ACTIONS)),
                        entry("repeat", Map.of("type", "boolean")),
                        entry("selectedSettingId", text(MAX_ID_LENGTH))),
                List.of("operation"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OW_OPERATIONS)),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("available", Map.of("type", "boolean")),
                        entry("viewerOpen", Map.of("type", "boolean")),
                        entry("audioLoaded", Map.of("type", "boolean")),
                        entry("audioFileName", Map.of("type", "string")),
                        entry("playing", Map.of("type", "boolean")),
                        entry("repeat", Map.of("type", "boolean")),
                        entry("positionMicroSec", nonNegativeInteger()),
                        entry("selectedSettingId", Map.of("type", "string")),
                        entry("analyzedResultSupported", Map.of("type", "boolean")),
                        entry("capabilityNote", Map.of("type", "string")),
                        entry("analyzedResult", Map.of("type", "object")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
        return writeToolDefinition(
                OW_PREVIEW,
                "Original Workflow Viewer MotionSync Audio Preview",
                "Inspects and controls event-driven OWViewer OWData_MotionSync audio playback and analysis "
                        + "(state, load_audio via authorized WAV grant, control, and 5.2.00+ analyzed_result).",
                inputSchema,
                outputSchema);
    }
}

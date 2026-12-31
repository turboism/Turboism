package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.ANALYZE_HEADLESS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.APPLY;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.HEADLESS_OPERATIONS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.IO;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.IO_OPERATIONS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.MAX_ID_LENGTH;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OPERATIONS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OW_CONTROL_ACTIONS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OW_OPERATIONS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OW_PREVIEW;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.PRESETS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.PRESET_OPERATIONS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.READ;
import static dev.turboism.plugin.mcp.support.McpExpectedState.optionalBindingWave1Schema;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.List;
import java.util.Map;

/**
 * JSON schema definitions and tool descriptors for {@link McpMotionSyncDomain}.
 */
final class McpMotionSyncSchemas {

    private McpMotionSyncSchemas() {}

    static Map<String, Object> settingSchema() {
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

    static Map<String, Object> readOutputSchema() {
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

    static Map<String, Object> applyOutputSchema() {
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

    static Map<String, Object> readDefinition() {
        return readToolDefinition(
                READ,
                "Read MotionSync Settings",
                "Reads the active model's MotionSync settings (CMotionSyncSettingSourceSet) on Cubism "
                        + "5.0.00–5.3.05 and returns a fresh state token for turboism.motion_sync.apply.",
                object(Map.of(), List.of()),
                readOutputSchema());
    }

    static Map<String, Object> applyDefinition() {
        final Map<String, Object> bakeOptionsSchema = object(
                linked(
                        entry("makingCurve", Map.of("type", "boolean")),
                        entry("adjustTrackLength", Map.of("type", "boolean")),
                        entry("audioLevelLimit", Map.of("type", "number")),
                        entry("audioLevelEffectRatio", Map.of("type", "number"))),
                List.of());
        final Map<String, Object> bakeTargetSchema = object(
                linked(
                        entry("animationName", text(MAX_ID_LENGTH)),
                        entry("sceneGuid", text(MAX_ID_LENGTH)),
                        entry("trackGuid", text(MAX_ID_LENGTH))),
                List.of("animationName", "sceneGuid", "trackGuid"));
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", optionalBindingWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("settings", Map.of("type", "array", "items", Map.of("type", "object"))),
                        entry("settingId", text(MAX_ID_LENGTH)),
                        entry("audioGrantId", text(MAX_ID_LENGTH)),
                        entry("framesPerSecond", Map.of("type", "number")),
                        entry("startFrame", nonNegativeInteger()),
                        entry("options", bakeOptionsSchema),
                        entry("target", bakeTargetSchema)),
                List.of("expectedState", "operation"));
        return writeToolDefinition(
                APPLY,
                "Replace or Bake MotionSync Settings",
                "Replaces MotionSync settings (operation='replace') or runs non-dialog MotionSync analysis "
                        + "and curve baking from an authorized WAV grant (operation='bake') on Cubism "
                        + "5.0.00–5.3.05, applying native curve fitting (makingCurve=true) or linear simplification "
                        + "(makingCurve=false) and synchronizing track/scene/work-area bounds when adjustTrackLength=true. "
                        + "All parameter IDs are validated against the active model before mutation. "
                        + "Requires a fresh expectedState token from turboism.motion_sync.read.",
                inputSchema,
                applyOutputSchema());
    }

    static Map<String, Object> presetsDefinition() {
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

    static Map<String, Object> ioDefinition() {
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

    static Map<String, Object> owPreviewDefinition() {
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

    static Map<String, Object> analyzeHeadlessDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("operation", Map.of("type", "string", "enum", HEADLESS_OPERATIONS)),
                        entry("audioGrantId", text(MAX_ID_LENGTH)),
                        entry("pcmSamples", Map.of("type", "array", "items", Map.of("type", "number"))),
                        entry("sampleRate", Map.of("type", "integer", "minimum", 1)),
                        entry("settingId", text(MAX_ID_LENGTH)),
                        entry("setting", Map.of("type", "object")),
                        entry("mapping", Map.of("type", "object")),
                        entry("framesPerSecond", Map.of("type", "number")),
                        entry("startFrame", nonNegativeInteger()),
                        entry("endFrame", nonNegativeInteger()),
                        entry("frameStep", Map.of("type", "integer", "minimum", 1)),
                        entry("audioLevelEffectRatio", Map.of("type", "number"))),
                List.of("operation"));
        final Map<String, Object> engineVersionSchema = object(
                linked(
                        entry("major", nonNegativeInteger()),
                        entry("minor", nonNegativeInteger()),
                        entry("patch", nonNegativeInteger()),
                        entry("versionNumber", nonNegativeInteger()),
                        entry("displayString", Map.of("type", "string"))),
                List.of("major", "minor", "patch", "versionNumber", "displayString"));
        final Map<String, Object> analyzedFrameSchema = object(
                linked(entry("frameIndex", nonNegativeInteger()), entry("parameterValues", Map.of("type", "object"))),
                List.of("frameIndex", "parameterValues"));
        final Map<String, Object> outputSchema = object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", HEADLESS_OPERATIONS)),
                        entry("available", Map.of("type", "boolean")),
                        entry("engineName", Map.of("type", "string")),
                        entry("engineType", Map.of("type", "string")),
                        entry("engineVersion", engineVersionSchema),
                        entry("engineLoaded", Map.of("type", "boolean")),
                        entry("sampleRate", nonNegativeInteger()),
                        entry("bitDepth", nonNegativeInteger()),
                        entry("framesPerSecond", Map.of("type", "number")),
                        entry("totalFrameCount", nonNegativeInteger()),
                        entry("startFrame", nonNegativeInteger()),
                        entry("frameStep", Map.of("type", "integer", "minimum", 1)),
                        entry("parameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("frames", Map.of("type", "array", "items", analyzedFrameSchema)),
                        entry("capabilityNote", Map.of("type", "string")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
        return readToolDefinition(
                ANALYZE_HEADLESS,
                "Headless Native MotionSync Audio Analysis",
                "Queries native CRI MotionSync engine metadata (operation='engine_info') or performs "
                        + "stateless headless audio analysis off-EDT (operation='analyze') from an authorized "
                        + "WAV grant or mono PCM samples on Cubism 5.0.00–5.3.05 without opening OWViewer.",
                inputSchema,
                outputSchema);
    }
}

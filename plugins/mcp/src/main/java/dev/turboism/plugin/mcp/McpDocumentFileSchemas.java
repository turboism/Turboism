package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import dev.turboism.sdk.cubism.command.EditorPsdReimportOptions;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.util.*;

final class McpDocumentFileSchemas {
    static Map<String, Object> state() {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            fields.put(key, text(4096));
        for (String key : List.of("historyGeneration", "historyRevision"))
            fields.put(key, Map.of("type", "integer", "minimum", 0));
        return object(fields);
    }

    static Map<String, Object> targetTrack() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("trackIndex", nonNegativeInteger());
        fields.put("trackId", text(4096));
        return object(fields, List.of());
    }

    static Map<String, Object> embeddedModelSettings() {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("originX", "originY")) {
            fields.put(key, Map.of("type", "number", "minimum", -Float.MAX_VALUE, "maximum", Float.MAX_VALUE));
        }
        fields.put("pixelsPerUnit", Map.of("type", "number", "exclusiveMinimum", 0, "maximum", Float.MAX_VALUE));
        for (String key : List.of(
                "includeInvisibleParts",
                "includeSketchParts",
                "includeInvisibleMeshes",
                "includeInvisibleAliases",
                "extendEdgeColors",
                "includeArtMeshDisplayInfo",
                "includeModelJson",
                "includePhysicsJson")) {
            fields.put(key, booleanSchema());
        }
        fields.put(
                "targetFormat",
                enumSchema(
                        Arrays.stream(CubismMocFormat.values()).map(Enum::name).toList()));
        return object(fields, List.of());
    }

    static Map<String, Object> definition(String name) {
        var input = new LinkedHashMap<String, Object>();
        var required = new ArrayList<String>();
        input.put("operationId", text(128));
        required.add("operationId");

        boolean readOnly = name.equals(McpDocumentFileDomain.RESULT);
        String title;
        String description;

        switch (name) {
            case McpDocumentFileDomain.SAVE_AS -> {
                input.put("grantId", text(128));
                input.put("overwritePolicy", overwritePolicy());
                input.put("expectedState", state());
                input.put("documentSnapshotId", text(128));
                required.addAll(List.of("grantId", "overwritePolicy"));
                title = "Save model or animation scene to authorized destination";
                description =
                        "Invokes typed native SAVE_AS using a same-session one-use WRITE grant restricted to allowedExtensions=[cmo3] or [can3]. Provide exactly one of expectedState (six-field modeling state for .cmo3) or documentSnapshotId (documents.read snapshot for .can3 animation scenes). Validates state before grant consumption and immediately before native dispatch. Supports REJECT_EXISTING or explicit REPLACE_EXISTING. EXTERNAL_SIDE_EFFECT, no Undo, no authoring transaction. Exact operationId replay returns retained outcome without another save; after timeout query documents.file_result. EXECUTED means native command reported success, not verified disk persistence or reopen proof. No paths or native handles.";
            }
            case McpDocumentFileDomain.SAVE -> {
                input.put("expectedState", state());
                required.add("expectedState");
                title = "Save active model in place";
                description =
                        "Invokes native SAVE on the expected active model document in place without requiring a file chooser grant. expectedState is the six-field stored-authoring state, verified before dispatch. Use documents.save_as for unsaved documents or new destinations. EXTERNAL_SIDE_EFFECT, no Undo, no authoring transaction. Exact operationId replay returns retained outcome without another save; after timeout query documents.file_result.";
            }
            case McpDocumentFileDomain.OPEN -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Open authorized CMO3, CAN3, or PSD";
                description =
                        "Dispatch typed OPEN for CMO3, CAN3, or PSD on reviewed Cubism releases. Requires a same-session one-use READ grant with allowedExtensions=[cmo3], [can3], or [psd], plus a current documents.read snapshot; works with an empty document inventory. Rechecks declared document metadata and active authoring binding before grant consumption and immediately before dispatch. Does not close existing documents, save, or bypass chooser approval. EXECUTED only means native open returned; rediscover documents and geometry. Uncertain native errors/timeouts require file_result, never replay. No raw paths/handles.";
            }
            case McpDocumentFileDomain.IMPORT_PSD -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Import authorized PSD into a new model";
                description =
                        "Import an authorized PSD file directly into a new Cubism modeling document without blocking modal dialogs. Requires a same-session one-use READ grant with allowedExtensions=[psd] and a current documents.read snapshot. Automatically selects the recommended preview reduction ratio for large PSDs, creates Parts, ArtMeshes, default meshes, clipping masks, and standard parameters, and opens the new model document. Rediscover documents and spatial summary after EXECUTED.";
            }
            case McpDocumentFileDomain.REIMPORT_PSD -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put(
                        "mode",
                        enumSchema(Arrays.stream(EditorPsdReimportOptions.Mode.values())
                                .map(Enum::name)
                                .toList()));
                input.put(
                        "rawImageIds",
                        Map.of(
                                "type",
                                "array",
                                "items",
                                text(4096),
                                "minItems",
                                1,
                                "maxItems",
                                256,
                                "uniqueItems",
                                true));
                required.addAll(List.of("grantId", "expectedState", "mode"));
                title = "Re-import authorized PSD into active model";
                description =
                        "Re-imports an authorized external PSD file into the expected active Cubism modeling document without blocking modal dialogs. Requires a same-session one-use READ grant with allowedExtensions=[psd], expectedState (six-field modeling state), and mode (REPLACE_RAW_IMAGES with target rawImageIds, or ADD_AS_NEW_LAYERED_IMAGE to add layers into the active model under Undo). Validates expectedState before grant consumption and immediately before dispatch. Exact operationId replay returns retained outcome without re-running; query documents.file_result on timeout. No raw paths/handles.";
            }
            case McpDocumentFileDomain.CSV_IMPORT_MODEL_IDS -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                required.addAll(List.of("grantId", "expectedState"));
                title = "Import model object IDs and names from CSV";
                description =
                        "Invokes typed CSV_IMPORT_MODEL_IDS on the expected active modeling document using a same-session one-use READ grant restricted to allowedExtensions=[csv]. Validates expectedState before grant consumption and immediately before dispatch. EXTERNAL_SIDE_EFFECT; query documents.file_result on timeout. No raw paths/handles.";
            }
            case McpDocumentFileDomain.CSV_IMPORT_PARAMETERS -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                required.addAll(List.of("grantId", "expectedState"));
                title = "Import parameter definitions from CSV";
                description =
                        "Invokes typed CSV_IMPORT_MODEL_IDS_PARAMETER on the expected active modeling document using a same-session one-use READ grant restricted to allowedExtensions=[csv]. Validates expectedState before grant consumption and immediately before dispatch. EXTERNAL_SIDE_EFFECT; query documents.file_result on timeout. No raw paths/handles.";
            }
            case McpDocumentFileDomain.CSV_EXPORT_MODEL_IDS -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy"));
                title = "Export model object IDs and names to CSV";
                description =
                        "Invokes typed CSV_EXPORT_MODEL_IDS on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[csv]. Validates expectedState before grant consumption and immediately before dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.CSV_EXPORT_PARAMETERS -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy"));
                title = "Export parameter definitions to CSV";
                description =
                        "Invokes typed CSV_EXPORT_MODEL_IDS_PARAMETER on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[csv]. Validates expectedState before grant consumption and immediately before dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Import animation scenes from authorized CAN3";
                description =
                        "Invokes typed IMPORT_SCENE_FROM_ANIMATION on the active animation document (Cubism 5.0.03+) using a same-session one-use READ grant restricted to allowedExtensions=[can3] and a current documents.read snapshot. EXTERNAL_SIDE_EFFECT, no Undo. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_AS_TEMPLATE -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy"));
                title = "Export active model as modeling template";
                description =
                        "Invokes typed EXPORT_AS_TEMPLATE on the expected active modeling document (Cubism 5.1.00+) using a same-session one-use WRITE grant restricted to allowedExtensions=[cmo3]. Validates expectedState before grant consumption and dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_EMBEDDED_MODEL -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                input.put("settings", embeddedModelSettings());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy"));
                title = "Export embedded MOC3 bundle with optional settings";
                description =
                        "Invokes typed EXPORT_EMBEDDED_MODEL on the expected active modeling document using a same-session one-use bundle-scoped WRITE grant (bundleScoped=true, allowedExtensions=[moc3]). Writes .moc3, texture PNGs, and companion JSON files strictly inside the authorized bundle directory. Optional settings configure CubismMocExportSettings. EXTERNAL_SIDE_EFFECT, no Undo, no persistence/reopen proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_MOTION -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("overwritePolicy", overwritePolicy());
                input.put("targetTrack", targetTrack());
                input.put("bakeAnimation", booleanSchema());
                input.put("startFrame", nonNegativeInteger());
                input.put("endFrame", nonNegativeInteger());
                input.put("fps", nonNegativeInteger());
                input.put("valueDecimalPlaces", nonNegativeInteger());
                input.put("timeDecimalPlaces", nonNegativeInteger());
                input.put("useBezier", booleanSchema());
                input.put("loop", booleanSchema());
                input.put("exportUserData", booleanSchema());
                required.addAll(List.of("grantId", "documentSnapshotId", "overwritePolicy"));
                title = "Export motion3.json from active animation scene";
                description =
                        "Invokes typed EXPORT_MOTION on the active animation document using a same-session one-use WRITE grant restricted to allowedExtensions=[json] and a current documents.read snapshot. Optional targetTrack selects a specific Live2D model track by zero-based trackIndex or trackId (GUID/name), and optional exporter flags configure the 9 CMotionExporter parameters. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_PHYSICS_SETTINGS -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy"));
                title = "Export physics3.json from active model";
                description =
                        "Invokes typed EXPORT_PHYSICS_SETTINGS on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[json]. Validates expectedState before grant consumption and dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.APPLY_MODELING_TEMPLATE -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                required.addAll(List.of("grantId", "expectedState"));
                title = "Apply authorized modeling template to active model";
                description =
                        "Invokes typed MODELING_TEMPLATE on the expected active modeling document using a same-session one-use READ grant restricted to allowedExtensions=[cmo3]. Validates expectedState before grant consumption and dispatch. EXTERNAL_SIDE_EFFECT; rediscover model state after EXECUTED. No raw paths/handles.";
            }
            case McpDocumentFileDomain.REPLACE_MODEL -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("targetTrack", targetTrack());
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Replace linked model on an animation track";
                description =
                        "Invokes typed REPLACE_MODEL on the active animation document using a same-session one-use READ grant restricted to allowedExtensions=[cmo3] and a current documents.read snapshot. Optional targetTrack selects a specific Live2D model track by zero-based trackIndex or trackId (GUID/name). EXTERNAL_SIDE_EFFECT, no Undo. No raw paths/handles.";
            }
            case McpDocumentFileDomain.REPLACE_MODEL_RESOURCE -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("targetTrack", targetTrack());
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Replace source model resource on an animation track";
                description =
                        "Invokes typed REPLACE_MODEL_RESOURCE on the active animation document using a same-session one-use READ grant restricted to allowedExtensions=[cmo3] and a current documents.read snapshot. Optional targetTrack selects a specific Live2D model track by zero-based trackIndex or trackId (GUID/name). EXTERNAL_SIDE_EFFECT, no Undo. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_SCENE_VIDEO -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("overwritePolicy", overwritePolicy());
                input.put("width", nonNegativeInteger());
                input.put("height", nonNegativeInteger());
                input.put("fps", Map.of("type", "number", "minimum", 0));
                input.put("startFrame", nonNegativeInteger());
                input.put("endFrame", nonNegativeInteger());
                input.put("transparentBackground", booleanSchema());
                input.put("quality", integer(1, 100));
                input.put("includeAudio", booleanSchema());
                input.put("format", enumSchema(List.of("MP4", "MOV", "WEBM")));
                required.addAll(List.of("grantId", "documentSnapshotId", "overwritePolicy"));
                title = "Export active animation scene as video";
                description =
                        "Invokes typed EXPORT_VIDEO on the active animation document using a same-session one-use WRITE grant restricted to allowedExtensions=[mp4, mov, webm] and a current documents.read snapshot. Optional fields configure EditorVideoExportOptions. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_SCENE_GIF -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("overwritePolicy", overwritePolicy());
                input.put("width", nonNegativeInteger());
                input.put("height", nonNegativeInteger());
                input.put("fps", Map.of("type", "number", "minimum", 0));
                input.put("startFrame", nonNegativeInteger());
                input.put("endFrame", nonNegativeInteger());
                input.put("transparentBackground", booleanSchema());
                input.put("loop", booleanSchema());
                input.put("quality", integer(1, 100));
                required.addAll(List.of("grantId", "documentSnapshotId", "overwritePolicy"));
                title = "Export active animation scene as animated GIF";
                description =
                        "Invokes typed EXPORT_ANIMATED_GIF on the active animation document using a same-session one-use WRITE grant restricted to allowedExtensions=[gif] and a current documents.read snapshot. Optional fields configure EditorAnimatedGifExportOptions. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_SCENE_PNG_SEQUENCE -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("overwritePolicy", overwritePolicy());
                input.put("width", nonNegativeInteger());
                input.put("height", nonNegativeInteger());
                input.put("fps", Map.of("type", "number", "minimum", 0));
                input.put("startFrame", nonNegativeInteger());
                input.put("endFrame", nonNegativeInteger());
                input.put("transparentBackground", booleanSchema());
                input.put("quality", integer(1, 100));
                input.put("zeroPadDigits", integer(1, 8));
                required.addAll(List.of("grantId", "documentSnapshotId", "overwritePolicy"));
                title = "Export active animation scene as PNG image sequence";
                description =
                        "Invokes typed EXPORT_PNG_SEQUENCE on the active animation document using a same-session one-use WRITE grant restricted to allowedExtensions=[png] and a current documents.read snapshot. Optional fields configure EditorPngSequenceExportOptions. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            default -> {
                title = "Read document file operation result";
                description =
                        "Read same-session process-local file operation without waiting for UI. QUEUED/RUNNING/EXECUTED/NOT_APPLIED/OUTCOME_UNKNOWN are distinct. Missing result does not prove no filesystem effects. Native command completion does not prove persistence/reopen; recovery across sessions/restarts is not provided.";
            }
        }

        var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("type", "boolean"));
        output.put("operationId", text(128));
        output.put(
                "outcome", Map.of("enum", List.of("QUEUED", "RUNNING", "EXECUTED", "NOT_APPLIED", "OUTCOME_UNKNOWN")));
        output.put("code", text(128));
        output.put("nativeStatus", Map.of("type", List.of("string", "null")));
        output.put("afterState", Map.of("oneOf", List.of(state(), Map.of("type", "null"))));
        for (String key : List.of("persistenceVerified", "reopenVerified", "retrySafe"))
            output.put(key, Map.of("const", false));
        return Map.of(
                "name",
                name,
                "title",
                title,
                "description",
                description,
                "inputSchema",
                object(input, required),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(object(output), object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        readOnly,
                        "destructiveHint",
                        !readOnly,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> overwritePolicy() {
        return Map.of("enum", List.of("REJECT_EXISTING", "REPLACE_EXISTING"));
    }
}

package dev.turboism.plugin.mcp.domain.session.document;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.command.EditorPsdReimportOptions;
import dev.turboism.sdk.cubism.command.PsdBlendModePolicy;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.util.*;

/** McpDocumentFileSchemas definition for mcp document file schemas. */
public final class McpDocumentFileSchemas {
    /**
     * Handles state.
     *
     * @return result of state
     */
    public static Map<String, Object> state() {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            fields.put(key, text(4096));
        for (String key : List.of("historyGeneration", "historyRevision"))
            fields.put(key, Map.of("type", "integer", "minimum", 0));
        return object(fields);
    }

    /**
     * Handles target track.
     *
     * @return result of target track
     */
    public static Map<String, Object> targetTrack() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("trackIndex", nonNegativeInteger());
        fields.put("trackId", text(4096));
        return object(fields, List.of());
    }

    /**
     * Handles embedded model settings.
     *
     * @return result of embedded model settings
     */
    public static Map<String, Object> embeddedModelSettings() {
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

    /**
     * Handles definition.
     *
     * @param name name
     * @return result of definition
     */
    public static Map<String, Object> definition(String name) {
        if (name.equals(McpDocumentFileDomain.INSPECT_PART_PACKAGE)) {
            return inspectPartPackageDefinition();
        }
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
                input.put(
                        "blendModePolicy",
                        enumSchema(Arrays.stream(PsdBlendModePolicy.values())
                                .map(Enum::name)
                                .toList()));
                input.put("previewReductionRatio", Map.of("type", "integer", "enum", List.of(1, 2, 4, 8)));
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Import authorized PSD into a new model";
                description =
                        "Import an authorized PSD file directly into a new Cubism modeling document without blocking modal dialogs. Requires a same-session one-use READ grant with allowedExtensions=[psd] and a current documents.read snapshot. Optional blendModePolicy selects FOLLOW_TARGET_VERSION (default) or FORCE_5_2_EARLIER (Cubism 5.3.01+ only); optional previewReductionRatio overrides the automatic preview ratio with 1, 2, 4, or 8. Creates Parts, ArtMeshes, default meshes, clipping masks, and standard parameters, and opens the new model document. Rediscover documents and spatial summary after EXECUTED.";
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
                input.put(
                        "blendModePolicy",
                        enumSchema(Arrays.stream(PsdBlendModePolicy.values())
                                .map(Enum::name)
                                .toList()));
                required.addAll(List.of("grantId", "expectedState", "mode"));
                title = "Re-import authorized PSD into active model";
                description =
                        "Re-imports an authorized external PSD file into the expected active Cubism modeling document without blocking modal dialogs. Requires a same-session one-use READ grant with allowedExtensions=[psd], expectedState (six-field modeling state), and mode (REPLACE_RAW_IMAGES with target rawImageIds, or ADD_AS_NEW_LAYERED_IMAGE to add layers into the active model under Undo). Optional blendModePolicy selects FOLLOW_TARGET_VERSION (default) or FORCE_5_2_EARLIER (ADD_AS_NEW_LAYERED_IMAGE on Cubism 5.3.01+ only). Validates expectedState before grant consumption and immediately before dispatch. Exact operationId replay returns retained outcome without re-running; query documents.file_result on timeout. No raw paths/handles.";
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
                input.put("replaceExisting", booleanSchema());
                required.addAll(List.of("grantId", "expectedState"));
                title = "Import parameter definitions from CSV";
                description =
                        "Invokes typed CSV_IMPORT_MODEL_IDS_PARAMETER on the expected active modeling document using a same-session one-use READ grant restricted to allowedExtensions=[csv]. Optional replaceExisting (boolean, default false) ignores CSV GUIDs and atomically replaces all existing parameters and non-root parameter groups in a single native Undo group when true, or performs incremental GUID merge when false. Validates expectedState before grant consumption and immediately before dispatch. EXTERNAL_SIDE_EFFECT; query documents.file_result on timeout. No raw paths/handles.";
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
                input.put("emptyGuid", booleanSchema());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy"));
                title = "Export parameter definitions to CSV";
                description =
                        "Invokes typed CSV_EXPORT_MODEL_IDS_PARAMETER on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[csv]. Optional emptyGuid (boolean, default false) writes an empty GUID column across all parameter and parameter-group rows to produce a cross-model reusable template CSV when true. Validates expectedState before grant consumption and immediately before dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.IMPORT_SCENE_FROM_ANIMATION -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put(
                        "sceneNames",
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
                input.put(
                        "sceneGuids",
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
                input.put("tagSuffix", text(256));
                input.put("openImportedScenes", booleanSchema());
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Import animation scenes from authorized CAN3";
                description =
                        "Invokes typed IMPORT_SCENE_FROM_ANIMATION on the active animation document (Cubism 5.0.03+) using a same-session one-use READ grant restricted to allowedExtensions=[can3] and a current documents.read snapshot. Optional sceneNames and sceneGuids filter source scenes (failing without mutation on zero or unmatched criteria), optional tagSuffix appends a space-delimited tag suffix, and openImportedScenes controls whether imported scene tabs open automatically. Wraps the import in a single animation-document Undo group (Undo deletes all imported scenes and refreshes the scene list and dirty state; Redo re-adds them). No raw paths/handles.";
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
                        "Invokes typed EXPORT_EMBEDDED_MODEL on the expected active modeling document using a same-session one-use bundle-scoped WRITE grant (bundleScoped=true, allowedExtensions=[moc3]). Writes .moc3, texture PNGs, and companion JSON files in SDK mode, or export.zip, preview.zip, and original.zip in NIZIMA mode, strictly inside the authorized bundle directory. Optional settings configure CubismMocExportSettings. EXTERNAL_SIDE_EFFECT, no Undo, no persistence/reopen proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_MOTION -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("overwritePolicy", overwritePolicy());
                input.put("targetTrack", targetTrack());
                input.put("outputWorkArea", booleanSchema());
                input.put(
                        "parameterExportMode",
                        Map.of(
                                "enum",
                                List.of(
                                        "ALL_PARAMETERS",
                                        "PARAMETERS_WITH_TRANSITION",
                                        "KEYED_PARAMETERS",
                                        "NON_SHY_PARAMETERS",
                                        "NON_FREEZE_PARAMETERS",
                                        "NOT_OUTPUT")));
                input.put(
                        "partOpacityExportMode",
                        Map.of(
                                "enum",
                                List.of(
                                        "ALL_PARTS",
                                        "PARTS_WITH_TRANSITION",
                                        "KEYED_PARTS",
                                        "NON_SHY_PARTS",
                                        "NOT_OUTPUT")));
                input.put(
                        "modelOpacityExportMode",
                        Map.of("enum", List.of("EXPORT", "ONLY_WHEN_KEY_EXISTS", "NOT_OUTPUT")));
                input.put("lipSyncExportMode", Map.of("enum", List.of("EXPORT", "ONLY_WHEN_KEY_EXISTS", "NOT_OUTPUT")));
                input.put(
                        "eyeBlinkExportMode", Map.of("enum", List.of("EXPORT", "ONLY_WHEN_KEY_EXISTS", "NOT_OUTPUT")));
                input.put("exportEvents", booleanSchema());
                input.put("bakeLipSyncAndEyeBlink", booleanSchema());
                input.put("applyFrameStepping", booleanSchema());
                required.addAll(List.of("grantId", "documentSnapshotId", "overwritePolicy"));
                title = "Export motion3.json from active animation scene";
                description =
                        "Invokes typed EXPORT_MOTION on the active animation document using a same-session one-use WRITE grant restricted to allowedExtensions=[json] and a current documents.read snapshot. Optional targetTrack selects a specific motion-exportable track (LIVE2D_MODEL or MOC3) in scene order by zero-based trackIndex or trackId (GUID/name), and optional exporter flags configure the 9 native Cubism motion exporter dialog parameters (defaults: outputWorkArea=false, parameterExportMode=ALL_PARAMETERS, partOpacityExportMode=ALL_PARTS, modelOpacityExportMode=EXPORT, lipSyncExportMode=EXPORT, eyeBlinkExportMode=EXPORT, exportEvents=true, bakeLipSyncAndEyeBlink=false, applyFrameStepping=false). EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.IMPORT_MOTION -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("targetTrack", targetTrack());
                input.put("overwriteExistingKeyframes", booleanSchema());
                input.put("mtnSimplificationThreshold", Map.of("type", "number", "minimum", 0));
                input.put("versionMismatchPolicy", Map.of("enum", List.of("REJECT", "ALLOW")));
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Import motion3.json or legacy .mtn into active animation scene";
                description =
                        "Invokes typed IMPORT_MOTION on the active animation document using a same-session one-use READ grant restricted to allowedExtensions=[json, mtn] and a current documents.read snapshot. Normalizes legacy .mtn files via pure-SDK MtnMotionNormalizer and dispatches through the host's non-modal .motion3.json importer with host Undo recording, timeline UI refresh, and scene AreBeziersRestricted synchronization always enabled. Optional targetTrack selects a specific motion-exportable track (LIVE2D_MODEL or MOC3) in scene order by zero-based trackIndex or trackId (GUID/name). Optional overwriteExistingKeyframes (default true) replaces existing track keyframes when true, or performs a lossless overlay merge (preserving uninvolved curves and merging non-overlapping keyframes/segments with incoming precedence on timestamp collisions) when false. EXTERNAL_SIDE_EFFECT; rediscover animation state after EXECUTED. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_PHYSICS_SETTINGS -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                input.put("ignorePhysicsFps", booleanSchema());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy"));
                title = "Export physics3.json from active model";
                description =
                        "Invokes typed EXPORT_PHYSICS_SETTINGS on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[json]. Optional ignorePhysicsFps (boolean, default false) omits model physics FPS settings from the exported .physics3.json when true. Validates expectedState before grant consumption and dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_MODEL_AS_PNG -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                input.put("widthPixels", exportDimensionPixels());
                input.put("heightPixels", exportDimensionPixels());
                input.put("backgroundColor", backgroundColorSchema());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy", "widthPixels", "heightPixels"));
                title = "Export active model preview as PNG";
                description =
                        "Invokes typed EXPORT_MODEL_AS_PNG on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[png]. Optional backgroundColor accepts #RRGGBB, #RRGGBBAA, or normalized RGBA {red, green, blue, alpha?} in [0.0, 1.0] (default transparent). Validates expectedState before grant consumption and dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_MODEL_AS_PSD -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                input.put("widthPixels", exportDimensionPixels());
                input.put("heightPixels", exportDimensionPixels());
                input.put("backgroundColor", backgroundColorSchema());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy", "widthPixels", "heightPixels"));
                title = "Export active model as layered PSD";
                description =
                        "Invokes typed EXPORT_MODEL_AS_PSD on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[psd]. Optional backgroundColor accepts #RRGGBB, #RRGGBBAA, or normalized RGBA {red, green, blue, alpha?} in [0.0, 1.0] (default transparent). Validates expectedState before grant consumption and dispatch. EXTERNAL_SIDE_EFFECT, no Undo, no persistence proof. No raw paths/handles.";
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
                        "Invokes typed REPLACE_MODEL on the active animation document using a same-session one-use READ grant restricted to allowedExtensions=[cmo3] and a current documents.read snapshot. Requires cubism.write permission. Optional targetTrack selects a specific Live2D model track by zero-based trackIndex or trackId (GUID/name). Synchronizes CResourceManager/rootGroup, reloads model cache, and wraps changes in a native Undo transaction. No raw paths/handles.";
            }
            case McpDocumentFileDomain.REPLACE_MODEL_RESOURCE -> {
                input.put("grantId", text(128));
                input.put("documentSnapshotId", text(128));
                input.put("targetTrack", targetTrack());
                required.addAll(List.of("grantId", "documentSnapshotId"));
                title = "Replace source model resource on an animation track";
                description =
                        "Invokes typed REPLACE_MODEL_RESOURCE on the active animation document using a same-session one-use READ grant restricted to allowedExtensions=[cmo3] and a current documents.read snapshot. Requires cubism.write permission. Optional targetTrack selects a specific Live2D model track by zero-based trackIndex or trackId (GUID/name). Updates srcFile, triggers native model cache reload, synchronizes resource map, and wraps changes in a native Undo transaction. No raw paths/handles.";
            }
            case McpDocumentFileDomain.EXPORT_PART_PACKAGE -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("overwritePolicy", overwritePolicy());
                input.put(
                        "partIds",
                        Map.of(
                                "type",
                                "array",
                                "items",
                                text(4096),
                                "minItems",
                                1,
                                "maxItems",
                                512,
                                "uniqueItems",
                                true));
                input.put("includeDescendants", booleanSchema());
                required.addAll(List.of("grantId", "expectedState", "overwritePolicy", "partIds"));
                title = "Export selected parts as a reusable .cmp3 part package";
                description =
                        "Invokes typed EXPORT_MODEL_PART_PACKAGE on the expected active modeling document using a same-session one-use WRITE grant restricted to allowedExtensions=[cmp3] and six-field expectedState. Exports the requested partIds (and their descendants by default) into a native Cubism .cmp3 part package without blocking modal dialogs. EXTERNAL_SIDE_EFFECT, no Undo, no disk persistence proof. Exact operationId replay returns retained outcome; query documents.file_result on timeout. No raw paths/handles.";
            }
            case McpDocumentFileDomain.IMPORT_PART_PACKAGE -> {
                input.put("grantId", text(128));
                input.put("expectedState", state());
                input.put("targetParentPartId", text(4096));
                input.put(
                        "conflictPolicy",
                        enumSchema(Arrays.stream(EditorModelPartPackageImportOptions.ConflictPolicy.values())
                                .map(Enum::name)
                                .toList()));
                required.addAll(List.of("grantId", "expectedState"));
                title = "Import a reusable .cmp3 part package into the active model";
                description =
                        "Invokes typed IMPORT_MODEL_PART_PACKAGE on the expected active modeling document using a same-session one-use READ grant restricted to allowedExtensions=[cmp3] and six-field expectedState. Preflights the .cmp3 format build version off the EDT and validates ArtMesh model image bindings (and Part, Parameter, ArtMesh, and Deformer ID conflicts under FAIL_ON_ID_CONFLICT) before mutating. Imports under a single native GroupUndo without blocking modal dialogs, rolls back atomically on failure, and resets texture inputs. Optional targetParentPartId sets the parent Part and conflictPolicy selects MERGE_COMPATIBLE or FAIL_ON_ID_CONFLICT. Exact operationId replay returns retained outcome; query documents.file_result on timeout. No raw paths/handles.";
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

    private static Map<String, Object> inspectPartPackageDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("grantId", text(128));
        var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("const", true));
        output.put("formatBuildVersion", Map.of("type", "integer", "minimum", -1));
        output.put("hostFormatBuildVersion", Map.of("type", "integer", "minimum", 0));
        output.put("compatibleWithHost", booleanSchema());
        output.put("objectCount", nonNegativeInteger());
        output.put("partCount", nonNegativeInteger());
        output.put("deformerCount", nonNegativeInteger());
        output.put("parameterCount", nonNegativeInteger());
        output.put("modelImageCount", nonNegativeInteger());
        output.put("rawImageCount", nonNegativeInteger());
        output.put("textureAtlasCount", nonNegativeInteger());
        output.put("brushCount", nonNegativeInteger());
        output.put("partIds", Map.of("type", "array", "items", text(4096)));
        output.put("parameterIds", Map.of("type", "array", "items", text(4096)));
        return Map.of(
                "name",
                McpDocumentFileDomain.INSPECT_PART_PACKAGE,
                "title",
                "Inspect an authorized .cmp3 part package without mutating the model",
                "description",
                "Read-only preflight inspection of an authorized .cmp3 part package using a same-session one-use READ grant restricted to allowedExtensions=[cmp3]. Reports formatBuildVersion, hostFormatBuildVersion, compatibleWithHost, object/resource counts, partIds, and parameterIds without mutating the active model or triggering modal dialogs. No raw paths/handles.",
                "inputSchema",
                object(input, List.of("grantId")),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(object(output), object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        true,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> overwritePolicy() {
        return Map.of("enum", List.of("REJECT_EXISTING", "REPLACE_EXISTING"));
    }

    private static Map<String, Object> exportDimensionPixels() {
        return Map.of(
                "type",
                "integer",
                "minimum",
                EditorExportModelAsPngRequest.MIN_DIMENSION_PIXELS,
                "maximum",
                EditorExportModelAsPngRequest.MAX_DIMENSION_PIXELS);
    }

    private static Map<String, Object> backgroundColorSchema() {
        var unit = Map.<String, Object>of("type", "number", "minimum", 0, "maximum", 1);
        var rgbaFields = new LinkedHashMap<String, Object>();
        rgbaFields.put("red", unit);
        rgbaFields.put("green", unit);
        rgbaFields.put("blue", unit);
        rgbaFields.put("alpha", unit);
        var rgbaObject = object(rgbaFields, List.of("red", "green", "blue"));
        var hexString = Map.<String, Object>of("type", "string", "minLength", 7, "maxLength", 9);
        return oneOf(hexString, rgbaObject);
    }
}

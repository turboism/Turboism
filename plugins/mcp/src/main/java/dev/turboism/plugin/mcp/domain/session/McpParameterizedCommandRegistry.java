package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorAddParameterForRotationDeformerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoCreateDeformersRequest;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorCreateSceneFromSoundsRequest;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest;
import dev.turboism.sdk.cubism.command.EditorEditExtensionInterpolationRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorExternalAppSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.command.EditorGridSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorNewAnimationRequest;
import dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterBookmarkSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterDetailedSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Metadata-driven registry of MCP-safe typed {@link EditorParameterizedRequest} contracts.
 *
 * <p>All MCP tool schemas, resource capability listings ({@code turboism://host/editor-commands}),
 * and argument-to-request dispatching derive from this single registry. Only commands whose
 * {@link EditorParameterizedCommand#availability()} is
 * {@link EditorParameterizedCommand.Availability#TYPED_CONTRACT_VERIFIED} and that have a runtime
 * executor are registered. File-grant requests (requiring {@code UserFileHandle}) and fail-closed
 * unavailable requests are intentionally excluded from MCP.</p>
 */
final class McpParameterizedCommandRegistry {

    private static final int MAX_ARGUMENT_STRING_LENGTH = 256;

    /**
     * Parameterized request types requiring a {@code UserFileHandle} grant and therefore
     * intentionally excluded from {@code turboism.editor_commands.execute}.
     */
    public static final Set<Class<? extends EditorParameterizedRequest>> EXCLUDED_FILE_GRANT_REQUESTS = Set.of(
            EditorCreateSceneFromSoundsRequest.class,
            EditorExportModelAsPngRequest.class,
            EditorExportModelAsPsdRequest.class);

    /**
     * Parameterized request types that remain fail-closed ({@code EVIDENCE_REQUIRED} /
     * {@code UNAVAILABLE}) without a verified runtime executor and are therefore excluded from MCP.
     */
    public static final Set<Class<? extends EditorParameterizedRequest>> EXCLUDED_UNAVAILABLE_REQUESTS = Set.of();

    /**
     * Governance record for a pure-UI or preference dialog command that intentionally remains
     * fail-closed ({@code EVIDENCE_REQUIRED} / {@code UNAVAILABLE}) in headless MCP execution.
     */
    record NonHeadlessUiEntry(EditorParameterizedCommand command, String category, String reason, String alternative) {
        NonHeadlessUiEntry {
            command = Objects.requireNonNull(command, "command");
            category = Objects.requireNonNull(category, "category");
            reason = Objects.requireNonNull(reason, "reason");
            alternative = Objects.requireNonNull(alternative, "alternative");
        }

        Map<String, Object> toResourceEntry() {
            return immutableMap(
                    entry("command", command.name()),
                    entry("commandId", command.id()),
                    entry("status", command.availability().name()),
                    entry("category", category),
                    entry("reason", reason),
                    entry("alternative", alternative));
        }
    }

    /**
     * Explicit governance catalog of the 19 pure-UI / preference dialog commands that remain
     * fail-closed and are intentionally excluded from headless MCP execution.
     */
    public static final List<NonHeadlessUiEntry> NON_HEADLESS_UI_COMMANDS = List.of(
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.ART_PATH_BRUSH_DIALOG,
                    "PREFERENCE_DIALOG",
                    "Interactive ArtPath brush editor dialog; no headless persistence contract.",
                    "Use ArtPaths#setBrushGuid for binding existing brushes."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.COLLECTION,
                    "PURE_UI_DIALOG",
                    "Interactive asset collection browser dialog; no headless execution contract.",
                    "None (UI-only browser)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.CREATE_ROTATION_DEFORMER,
                    "INTERACTIVE_CREATION_DIALOG",
                    "Interactive rotation-deformer creation dialog; superseded by canonical SDK domain API.",
                    "Use ModelObjects#createRotationDeformer / turboism.model.objects."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.CREATE_WARP_DEFORMER,
                    "INTERACTIVE_CREATION_DIALOG",
                    "Interactive warp-deformer creation dialog; superseded by canonical SDK domain API.",
                    "Use ModelObjects#createWarpDeformer / turboism.model.objects."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.FIND_OBJECT_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive Swing object-search dialog; no headless state mutation.",
                    "Use CubismModel read collections or turboism.model.snapshot."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.KEYBOARD_SHORTCUT_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive keyboard-shortcut binding dialog; UI-only preference surface.",
                    "None (UI-only preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.OPEN_LINE_INFO_PICK_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive viewport line-info picker dialog requiring pointer interaction.",
                    "None (interactive viewport tool)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.OPEN_MOTIONPATH_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive timeline motion-path display preference dialog.",
                    "None (UI-only display preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.OPEN_ONIONSKIN_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive viewport onion-skin display preference dialog.",
                    "None (UI-only display preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SETTING_GUIDES_MODELING_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive modeling guide-line overlay preference dialog.",
                    "None (UI-only overlay preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_ANIMATION_PREVIEW_SETTING_DIALOG,
                    "PREFERENCE_DIALOG",
                    "Interactive animation preview window preference dialog.",
                    "None (UI-only preview preference)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_CONFIG_DIALOG,
                    "PREFERENCE_DIALOG",
                    "Interactive global application preferences dialog.",
                    "None (UI-only application settings)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_EFFECT_SETTING_DIALOG,
                    "INTERACTIVE_SETTINGS_DIALOG",
                    "Interactive effect-parameter-group dialog; superseded by canonical SDK domain API.",
                    "Use CubismModel#effectParameterGroups / EffectParameterGroups."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_LABEL_COPY_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive timeline label-copy dialog requiring user selection.",
                    "Use turboism.animation.bookmark.write with action=copyLabels."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_MOTION_SYNC_SETTING_DAILOG,
                    "INTERACTIVE_SETTINGS_DIALOG",
                    "Interactive MotionSync configuration dialog; superseded by canonical SDK domain API.",
                    "Use CubismModel#motionSyncSettings / MotionSyncSettings."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_ROTATE3D_SETTING_DIALOG,
                    "PURE_UI_DIALOG",
                    "Interactive 3D rotation preview dialog.",
                    "None (UI-only preview dialog)."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.SHOW_SHOW_LABEL_COPY_DIALOG,
                    "PURE_UI_DIALOG",
                    "Legacy interactive label-copy dialog (absent on Cubism 5.3.00+).",
                    "Use turboism.animation.bookmark.write with action=copyLabels."),
            new NonHeadlessUiEntry(
                    EditorParameterizedCommand.WORKSPACE_SETTING,
                    "PREFERENCE_DIALOG",
                    "Interactive workspace layout preferences dialog.",
                    "Use Workspace domain API for workspace state."));

    @FunctionalInterface
    interface RequestFactory {
        EditorParameterizedRequest create(Map<String, Object> arguments);
    }

    record Contract(
            String kind,
            EditorParameterizedCommand command,
            Class<? extends EditorParameterizedRequest> requestType,
            List<String> fields,
            Map<String, Object> inputSchema,
            RequestFactory factory) {
        Contract {
            kind = Objects.requireNonNull(kind, "kind");
            command = Objects.requireNonNull(command, "command");
            requestType = Objects.requireNonNull(requestType, "requestType");
            fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
            inputSchema = Objects.requireNonNull(inputSchema, "inputSchema");
            factory = Objects.requireNonNull(factory, "factory");
        }

        Map<String, Object> toResourceEntry() {
            return immutableMap(
                    entry("kind", kind),
                    entry("requestType", requestType.getSimpleName()),
                    entry("commandId", command.id()),
                    entry("fields", fields));
        }
    }

    private static final McpParameterizedCommandRegistry DEFAULT = new McpParameterizedCommandRegistry(List.of(
            new Contract(
                    "canvas_settings",
                    EditorParameterizedCommand.MODEL_SETTING,
                    EditorCanvasSettingsRequest.class,
                    List.of("widthPixels", "heightPixels"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("canvas_settings")),
                                    entry("widthPixels", integerSchema("Canvas width in pixels.", 16, 30_000)),
                                    entry("heightPixels", integerSchema("Canvas height in pixels.", 16, 30_000))),
                            List.of("kind", "widthPixels", "heightPixels")),
                    arguments -> new EditorCanvasSettingsRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "widthPixels"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "heightPixels"))),
            new Contract(
                    "external_app_settings",
                    EditorParameterizedCommand.EXTERNAL_APP_SETTING,
                    EditorExternalAppSettingsRequest.class,
                    List.of("port", "allowRemoteConnections"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("external_app_settings")),
                                    entry("port", integerSchema("External-application port.", 1, 65_535)),
                                    entry("allowRemoteConnections", booleanSchema())),
                            List.of("kind", "port", "allowRemoteConnections")),
                    arguments -> new EditorExternalAppSettingsRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "port"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "allowRemoteConnections"))),
            new Contract(
                    "grid_settings",
                    EditorParameterizedCommand.GRID_SETTING,
                    EditorGridSettingsRequest.class,
                    List.of("spacingPixels", "color"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("grid_settings")),
                                    entry("spacingPixels", integerSchema("Grid spacing in pixels.", 1, 30_000)),
                                    entry(
                                            "color",
                                            objectSchema(
                                                    immutableMap(
                                                            entry("red", numberSchema()),
                                                            entry("green", numberSchema()),
                                                            entry("blue", numberSchema()),
                                                            entry("alpha", constantSchema(1))),
                                                    List.of("red", "green", "blue", "alpha")))),
                            List.of("kind", "spacingPixels", "color")),
                    arguments -> new EditorGridSettingsRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "spacingPixels"),
                            color(McpHistoryCommandDomain.requiredObject(arguments, "color")))),
            new Contract(
                    "param_controller_display_settings",
                    EditorParameterizedCommand.PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG,
                    EditorParamControllerDisplaySettingsRequest.class,
                    List.of(
                            "showMarkerName",
                            "showMarkerTargetLink",
                            "showMoveArea",
                            "showWhenPlayScene",
                            "showWhenHideTrack"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("param_controller_display_settings")),
                                    entry("showMarkerName", booleanSchema()),
                                    entry("showMarkerTargetLink", booleanSchema()),
                                    entry("showMoveArea", booleanSchema()),
                                    entry("showWhenPlayScene", booleanSchema()),
                                    entry("showWhenHideTrack", booleanSchema())),
                            List.of(
                                    "kind",
                                    "showMarkerName",
                                    "showMarkerTargetLink",
                                    "showMoveArea",
                                    "showWhenPlayScene",
                                    "showWhenHideTrack")),
                    arguments -> new EditorParamControllerDisplaySettingsRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "showMarkerName"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "showMarkerTargetLink"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "showMoveArea"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "showWhenPlayScene"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "showWhenHideTrack"))),
            new Contract(
                    "resize_model",
                    EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT,
                    EditorResizeModelRequest.class,
                    List.of("percent"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("resize_model")),
                                    entry("percent", integerSchema("Model scale percentage.", 1, 5_000))),
                            List.of("kind", "percent")),
                    arguments -> new EditorResizeModelRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "percent"))),
            new Contract(
                    "modeling_reflection",
                    EditorParameterizedCommand.MODELING_REFLECTION,
                    EditorModelingReflectionRequest.class,
                    List.of("axis"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("modeling_reflection")),
                                    entry(
                                            "axis",
                                            immutableMap(
                                                    entry("type", "string"),
                                                    entry("description", "Reflection axis."),
                                                    entry("enum", List.of("HORIZONTAL", "VERTICAL", "BOTH"))))),
                            List.of("kind", "axis")),
                    arguments -> new EditorModelingReflectionRequest(
                            reflectionAxis(McpHistoryCommandDomain.requiredString(arguments, "axis")))),
            new Contract(
                    "new_animation",
                    EditorParameterizedCommand.NEW_ANIMATION,
                    EditorNewAnimationRequest.class,
                    List.of("name"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("new_animation")),
                                    entry(
                                            "name",
                                            stringSchema(
                                                    "Name of the new animation document.",
                                                    1,
                                                    MAX_ARGUMENT_STRING_LENGTH))),
                            List.of("kind", "name")),
                    arguments ->
                            new EditorNewAnimationRequest(McpHistoryCommandDomain.requiredString(arguments, "name"))),
            new Contract(
                    "resize_artmesh_with_scale",
                    EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
                    EditorResizeArtMeshWithScaleRequest.class,
                    List.of("scaleX", "scaleY"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("resize_artmesh_with_scale")),
                                    entry("scaleX", numberSchema()),
                                    entry("scaleY", numberSchema())),
                            List.of("kind", "scaleX", "scaleY")),
                    arguments -> new EditorResizeArtMeshWithScaleRequest(
                            McpHistoryCommandDomain.requiredFloat(arguments, "scaleX"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "scaleY"))),
            new Contract(
                    "generate_mesh_in_modeling_mode",
                    EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE,
                    EditorGenerateMeshInModelingModeRequest.class,
                    List.of("outerDensity", "innerDensity", "margin"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("generate_mesh_in_modeling_mode")),
                                    entry("outerDensity", integerSchema("Outer polygon density.", 1, 1000)),
                                    entry("innerDensity", integerSchema("Inner polygon density.", 1, 1000)),
                                    entry("margin", integerSchema("Outer polygon margin in pixels.", 0, 1000))),
                            List.of("kind", "outerDensity", "innerDensity", "margin")),
                    arguments -> new EditorGenerateMeshInModelingModeRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "outerDensity"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "innerDensity"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "margin"))),
            new Contract(
                    "generate_mesh_in_mesh_editor_mode",
                    EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
                    EditorGenerateMeshInMeshEditorModeRequest.class,
                    List.of("outerDensity", "innerDensity", "margin"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("generate_mesh_in_mesh_editor_mode")),
                                    entry("outerDensity", integerSchema("Outer polygon density.", 1, 1000)),
                                    entry("innerDensity", integerSchema("Inner polygon density.", 1, 1000)),
                                    entry("margin", integerSchema("Outer polygon margin in pixels.", 0, 1000))),
                            List.of("kind", "outerDensity", "innerDensity", "margin")),
                    arguments -> new EditorGenerateMeshInMeshEditorModeRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "outerDensity"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "innerDensity"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "margin"))),
            new Contract(
                    "auto_blend_4_corner",
                    EditorParameterizedCommand.AUTO_BLEND_4_CORNER,
                    EditorAutoBlend4CornerRequest.class,
                    List.of(
                            "blendMesh",
                            "blendDeformer",
                            "blendOpacity",
                            "blendDrawOrder",
                            "parameter1Id",
                            "parameter2Id",
                            "applyTopLeft",
                            "applyTopRight",
                            "applyBottomLeft",
                            "applyBottomRight",
                            "targetScope",
                            "baseType",
                            "ignoreLocked",
                            "ignoreInvisible"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("auto_blend_4_corner")),
                                    entry("blendMesh", booleanSchema()),
                                    entry("blendDeformer", booleanSchema()),
                                    entry("blendOpacity", booleanSchema()),
                                    entry("blendDrawOrder", booleanSchema()),
                                    entry(
                                            "parameter1Id",
                                            stringSchema(
                                                    "Optional first parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry(
                                            "parameter2Id",
                                            stringSchema(
                                                    "Optional second parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("applyTopLeft", booleanSchema()),
                                    entry("applyTopRight", booleanSchema()),
                                    entry("applyBottomLeft", booleanSchema()),
                                    entry("applyBottomRight", booleanSchema()),
                                    entry(
                                            "targetScope",
                                            immutableMap(
                                                    entry("type", "string"),
                                                    entry(
                                                            "enum",
                                                            List.of(
                                                                    "SELECTED_OBJECT",
                                                                    "ALL_OBJECT",
                                                                    "ALL_DRAWABLE",
                                                                    "ALL_DEFORMER")))),
                                    entry(
                                            "baseType",
                                            immutableMap(
                                                    entry("type", "string"),
                                                    entry(
                                                            "enum",
                                                            List.of(
                                                                    "USE_DEFAULT_VALUE_OF_PARAM",
                                                                    "USE_CENTER_OF_PARAM")))),
                                    entry("ignoreLocked", booleanSchema()),
                                    entry("ignoreInvisible", booleanSchema())),
                            List.of("kind", "blendMesh", "blendDeformer", "blendOpacity", "blendDrawOrder")),
                    arguments -> new EditorAutoBlend4CornerRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendMesh"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendDeformer"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendOpacity"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendDrawOrder"),
                            optionalString(arguments, "parameter1Id"),
                            optionalString(arguments, "parameter2Id"),
                            optionalBoolean(arguments, "applyTopLeft", true),
                            optionalBoolean(arguments, "applyTopRight", true),
                            optionalBoolean(arguments, "applyBottomLeft", true),
                            optionalBoolean(arguments, "applyBottomRight", true),
                            autoBlendTargetScope(arguments),
                            autoBlendBaseType(arguments),
                            optionalBoolean(arguments, "ignoreLocked", false),
                            optionalBoolean(arguments, "ignoreInvisible", false))),
            new Contract(
                    "edit_extension_interpolation",
                    EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION,
                    EditorEditExtensionInterpolationRequest.class,
                    List.of("parameterId", "interpolationType", "divisionCount", "radius"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("edit_extension_interpolation")),
                                    entry("parameterId", stringSchema("Parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry(
                                            "interpolationType",
                                            immutableMap(
                                                    entry("type", "string"),
                                                    entry("enum", List.of("LINEAR", "ELLIPTICAL")))),
                                    entry("divisionCount", integerSchema("Division count.", 1, 1000)),
                                    entry("radius", numberSchema())),
                            List.of("kind", "parameterId", "interpolationType", "divisionCount", "radius")),
                    arguments -> new EditorEditExtensionInterpolationRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "parameterId"),
                            interpolationType(McpHistoryCommandDomain.requiredString(arguments, "interpolationType")),
                            McpHistoryCommandDomain.requiredInteger(arguments, "divisionCount"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "radius"))),
            new Contract(
                    "inversion_of_movement",
                    EditorParameterizedCommand.INVERSION_OF_MOVEMENT,
                    EditorInversionOfMovementRequest.class,
                    List.of(
                            "parameterId",
                            "parameterIds",
                            "invertHorizontal",
                            "invertVertical",
                            "skipSetupCulling",
                            "reflectRotDeformerPosition"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("inversion_of_movement")),
                                    entry(
                                            "parameterId",
                                            stringSchema(
                                                    "Single target parameter ID (backward-compatible alias for parameterIds).",
                                                    1,
                                                    MAX_ARGUMENT_STRING_LENGTH)),
                                    entry(
                                            "parameterIds",
                                            stringArraySchema(
                                                    "One or more Live2D parameter IDs to invert atomically.")),
                                    entry("invertHorizontal", booleanSchema()),
                                    entry("invertVertical", booleanSchema()),
                                    entry("skipSetupCulling", booleanSchema()),
                                    entry("reflectRotDeformerPosition", booleanSchema())),
                            List.of("kind", "invertHorizontal", "invertVertical")),
                    McpParameterizedCommandRegistry::parseInversionOfMovement),
            new Contract(
                    "edit_reverse_all_keys",
                    EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS,
                    EditorEditReverseAllKeysRequest.class,
                    List.of("parameterId"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("edit_reverse_all_keys")),
                                    entry("parameterId", stringSchema("Parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH))),
                            List.of("kind", "parameterId")),
                    arguments -> new EditorEditReverseAllKeysRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "parameterId"))),
            new Contract(
                    "edit_multikey",
                    EditorParameterizedCommand.EDIT_MULTIKEY,
                    EditorEditMultiKeyRequest.class,
                    List.of(
                            "opacity",
                            "drawOrder",
                            "opacityMode",
                            "drawOrderMode",
                            "multiplyColor",
                            "multiplyColorMode",
                            "screenColor",
                            "screenColorMode",
                            "normalParameterKeys",
                            "blendShapeParameterKeys",
                            "unfilteredKeyScope"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("edit_multikey")),
                                    entry("opacity", numberSchema()),
                                    entry("drawOrder", integerSchema("Draw order or relative delta.", -1000, 1000)),
                                    entry(
                                            "opacityMode",
                                            stringSchema("ABSOLUTE or RELATIVE.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry(
                                            "drawOrderMode",
                                            stringSchema("ABSOLUTE or RELATIVE.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("multiplyColor", multiKeyColorSchema()),
                                    entry(
                                            "multiplyColorMode",
                                            stringSchema(
                                                    "REPLACE, MULTIPLY, or SCREEN.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("screenColor", multiKeyColorSchema()),
                                    entry(
                                            "screenColorMode",
                                            stringSchema(
                                                    "REPLACE, MULTIPLY, or SCREEN.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry(
                                            "normalParameterKeys",
                                            parameterKeySelectionsSchema("Normal parameter key filters.")),
                                    entry(
                                            "blendShapeParameterKeys",
                                            parameterKeySelectionsSchema("Blendshape parameter key filters.")),
                                    entry(
                                            "unfilteredKeyScope",
                                            stringSchema(
                                                    "ALL_KEYFORMS or CURRENT_KEYFORM.",
                                                    1,
                                                    MAX_ARGUMENT_STRING_LENGTH))),
                            List.of("kind")),
                    McpParameterizedCommandRegistry::parseEditMultiKey),
            new Contract(
                    "edit_multikey_for_artpath",
                    EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
                    EditorEditMultiKeyForArtPathRequest.class,
                    List.of(
                            "normalParameterKeys",
                            "blendShapeParameterKeys",
                            "addMissingKeys",
                            "projectSelectedControlPointsOnly"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("edit_multikey_for_artpath")),
                                    entry(
                                            "normalParameterKeys",
                                            parameterKeySelectionsSchema(
                                                    "Normal parameter key selections for ArtPath projection.")),
                                    entry(
                                            "blendShapeParameterKeys",
                                            parameterKeySelectionsSchema(
                                                    "Blendshape parameter key selections for ArtPath projection.")),
                                    entry("addMissingKeys", booleanSchema()),
                                    entry("projectSelectedControlPointsOnly", booleanSchema())),
                            List.of("kind")),
                    McpParameterizedCommandRegistry::parseEditMultiKeyForArtPath),
            new Contract(
                    "auto_create_deformers",
                    EditorParameterizedCommand.AUTO_CREATE_DEFORMERS,
                    EditorAutoCreateDeformersRequest.class,
                    List.of("rootDeformerName", "includeHiddenObjects"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("auto_create_deformers")),
                                    entry(
                                            "rootDeformerName",
                                            stringSchema("Root deformer name.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("includeHiddenObjects", booleanSchema())),
                            List.of("kind", "rootDeformerName", "includeHiddenObjects")),
                    arguments -> new EditorAutoCreateDeformersRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "rootDeformerName"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "includeHiddenObjects"))),
            new Contract(
                    "change_mesh_draw_order",
                    EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER,
                    EditorChangeMeshDrawOrderRequest.class,
                    List.of("drawOrder"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("change_mesh_draw_order")),
                                    entry("drawOrder", integerSchema("Draw order in [0, 1000].", 0, 1000))),
                            List.of("kind", "drawOrder")),
                    arguments -> new EditorChangeMeshDrawOrderRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "drawOrder"))),
            new Contract(
                    "change_all_mesh_draw_order",
                    EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER,
                    EditorChangeAllMeshDrawOrderRequest.class,
                    List.of("drawOrder"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("change_all_mesh_draw_order")),
                                    entry("drawOrder", integerSchema("Draw order in [0, 1000].", 0, 1000))),
                            List.of("kind", "drawOrder")),
                    arguments -> new EditorChangeAllMeshDrawOrderRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "drawOrder"))),
            new Contract(
                    "fade_setting",
                    EditorParameterizedCommand.FADE_SETTING,
                    EditorFadeSettingRequest.class,
                    List.of("fadeInMillis", "fadeOutMillis"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("fade_setting")),
                                    entry("fadeInMillis", integerSchema("Fade-in duration in ms.", 0, 600_000)),
                                    entry("fadeOutMillis", integerSchema("Fade-out duration in ms.", 0, 600_000))),
                            List.of("kind", "fadeInMillis", "fadeOutMillis")),
                    arguments -> new EditorFadeSettingRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "fadeInMillis"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "fadeOutMillis"))),
            new Contract(
                    "reflect_fade",
                    EditorParameterizedCommand.REFLECT_FADE,
                    EditorReflectFadeRequest.class,
                    List.of("applyFadeIn", "applyFadeOut"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("reflect_fade")),
                                    entry("applyFadeIn", booleanSchema()),
                                    entry("applyFadeOut", booleanSchema())),
                            List.of("kind", "applyFadeIn", "applyFadeOut")),
                    arguments -> new EditorReflectFadeRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "applyFadeIn"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "applyFadeOut"))),
            new Contract(
                    "lipsync",
                    EditorParameterizedCommand.LIPSYNC,
                    EditorLipSyncRequest.class,
                    List.of("modelTrackName", "invert", "relative", "parameterIds"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("lipsync")),
                                    entry(
                                            "modelTrackName",
                                            stringSchema("Model track name.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("invert", booleanSchema()),
                                    entry("relative", booleanSchema()),
                                    entry(
                                            "parameterIds",
                                            stringArraySchema(
                                                    "Optional Live2D parameter IDs to bind to the lip-sync effect."))),
                            List.of("kind", "modelTrackName", "invert", "relative")),
                    arguments -> new EditorLipSyncRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "modelTrackName"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "invert"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "relative"),
                            optionalStringList(arguments, "parameterIds"))),
            new Contract(
                    "add_parameter_for_rotation_deformer",
                    EditorParameterizedCommand.ADD_PARAMETER_FOR_ROTATION_DEFORMER,
                    EditorAddParameterForRotationDeformerRequest.class,
                    List.of("parameterName", "parameterId", "angleRange", "insertIndex"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("add_parameter_for_rotation_deformer")),
                                    entry(
                                            "parameterName",
                                            stringSchema("Parameter display name.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("parameterId", stringSchema("Parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("angleRange", numberSchema()),
                                    entry("insertIndex", integerSchema("Insertion index.", 0, 10_000))),
                            List.of("kind", "parameterName", "parameterId", "angleRange", "insertIndex")),
                    arguments -> new EditorAddParameterForRotationDeformerRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "parameterName"),
                            McpHistoryCommandDomain.requiredString(arguments, "parameterId"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "angleRange"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "insertIndex"))),
            new Contract(
                    "blend_shape",
                    EditorParameterizedCommand.BLEND_SHAPE,
                    EditorBlendShapeRequest.class,
                    List.of(),
                    objectSchema(immutableMap(entry("kind", constantSchema("blend_shape"))), List.of("kind")),
                    arguments -> new EditorBlendShapeRequest()),
            new Contract(
                    "create_yure",
                    EditorParameterizedCommand.CREATE_YURE,
                    EditorCreateYureRequest.class,
                    List.of("syncLeftRight", "rootDirection", "flip"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("create_yure")),
                                    entry("syncLeftRight", booleanSchema()),
                                    entry(
                                            "rootDirection",
                                            stringSchema("Auto-yure root direction.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("flip", booleanSchema())),
                            List.of("kind", "syncLeftRight", "rootDirection", "flip")),
                    arguments -> new EditorCreateYureRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "syncLeftRight"),
                            McpHistoryCommandDomain.requiredString(arguments, "rootDirection"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "flip"))),
            new Contract(
                    "texture_atlas",
                    EditorParameterizedCommand.TEXTURE_ATLAS,
                    EditorTextureAtlasRequest.class,
                    List.of("width", "height", "atlasName"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("texture_atlas")),
                                    entry(
                                            "width",
                                            integerSchema(
                                                    "Texture atlas width in pixels.",
                                                    EditorTextureAtlasRequest.MIN_DIMENSION,
                                                    EditorTextureAtlasRequest.MAX_DIMENSION)),
                                    entry(
                                            "height",
                                            integerSchema(
                                                    "Texture atlas height in pixels.",
                                                    EditorTextureAtlasRequest.MIN_DIMENSION,
                                                    EditorTextureAtlasRequest.MAX_DIMENSION)),
                                    entry(
                                            "atlasName",
                                            stringSchema("Texture atlas name.", 1, MAX_ARGUMENT_STRING_LENGTH))),
                            List.of("kind", "width", "height", "atlasName")),
                    arguments -> new EditorTextureAtlasRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "width"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "height"),
                            McpHistoryCommandDomain.requiredString(arguments, "atlasName"))),
            new Contract(
                    "display_multi_paste_shape_dialog",
                    EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                    EditorDisplayMultiPasteShapeDialogRequest.class,
                    List.of("enabled"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("display_multi_paste_shape_dialog")),
                                    entry("enabled", booleanSchema())),
                            List.of("kind", "enabled")),
                    arguments -> new EditorDisplayMultiPasteShapeDialogRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "enabled"))),
            new Contract(
                    "open_paste_blend_setting_dialog",
                    EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG,
                    EditorPasteBlendSettingRequest.class,
                    List.of("overwriteKeyform", "blendWeight"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("open_paste_blend_setting_dialog")),
                                    entry("overwriteKeyform", booleanSchema()),
                                    entry("blendWeight", numberSchema())),
                            List.of("kind", "overwriteKeyform", "blendWeight")),
                    arguments -> new EditorPasteBlendSettingRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "overwriteKeyform"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "blendWeight"))),
            new Contract(
                    "open_parameter_bookmark_setting",
                    EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING,
                    EditorParameterBookmarkSettingRequest.class,
                    List.of(
                            "windowPositionRecall",
                            "defaultLockPin",
                            "labelCopyWithTrack",
                            "windowOpacity",
                            "labelOpacity",
                            "labelSizeEffect",
                            "hideParameterBookmarkLabel"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("open_parameter_bookmark_setting")),
                                    entry("windowPositionRecall", booleanSchema()),
                                    entry("defaultLockPin", booleanSchema()),
                                    entry("labelCopyWithTrack", booleanSchema()),
                                    entry("windowOpacity", integerSchema("Window opacity percentage.", 0, 100)),
                                    entry("labelOpacity", integerSchema("Label opacity percentage.", 0, 100)),
                                    entry("labelSizeEffect", integerSchema("Label size effect percentage.", 0, 200)),
                                    entry("hideParameterBookmarkLabel", booleanSchema())),
                            List.of(
                                    "kind",
                                    "windowPositionRecall",
                                    "defaultLockPin",
                                    "labelCopyWithTrack",
                                    "windowOpacity",
                                    "labelOpacity",
                                    "labelSizeEffect",
                                    "hideParameterBookmarkLabel")),
                    arguments -> new EditorParameterBookmarkSettingRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "windowPositionRecall"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "defaultLockPin"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "labelCopyWithTrack"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "windowOpacity"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "labelOpacity"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "labelSizeEffect"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "hideParameterBookmarkLabel"))),
            new Contract(
                    "open_parameter_group_setting",
                    EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING,
                    EditorParameterGroupSettingRequest.class,
                    List.of("groupId", "name", "description"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("open_parameter_group_setting")),
                                    entry(
                                            "groupId",
                                            stringSchema("Parameter group ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("name", stringSchema("Parameter group name.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry(
                                            "description",
                                            stringSchema(
                                                    "Parameter group description.", 0, MAX_ARGUMENT_STRING_LENGTH))),
                            List.of("kind", "groupId", "name", "description")),
                    arguments -> new EditorParameterGroupSettingRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "groupId"),
                            McpHistoryCommandDomain.requiredString(arguments, "name"),
                            optionalEmptyString(arguments, "description"))),
            new Contract(
                    "open_parameter_setting",
                    EditorParameterizedCommand.OPEN_PARAMETER_SETTING,
                    EditorParameterSettingRequest.class,
                    List.of("parameterId", "name", "minValue", "defaultValue", "maxValue", "repeat"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("open_parameter_setting")),
                                    entry("parameterId", stringSchema("Parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("name", stringSchema("Parameter name.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("minValue", numberSchema()),
                                    entry("defaultValue", numberSchema()),
                                    entry("maxValue", numberSchema()),
                                    entry("repeat", booleanSchema())),
                            List.of("kind", "parameterId", "name", "minValue", "defaultValue", "maxValue", "repeat")),
                    arguments -> new EditorParameterSettingRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "parameterId"),
                            McpHistoryCommandDomain.requiredString(arguments, "name"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "minValue"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "defaultValue"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "maxValue"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "repeat"))),
            new Contract(
                    "open_parameter_detailed_setting",
                    EditorParameterizedCommand.OPEN_PARAMETER_SETTING,
                    EditorParameterDetailedSettingRequest.class,
                    List.of(
                            "parameterId",
                            "name",
                            "minValue",
                            "defaultValue",
                            "maxValue",
                            "repeat",
                            "decimalPlaces",
                            "description"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("open_parameter_detailed_setting")),
                                    entry("parameterId", stringSchema("Parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("name", stringSchema("Parameter name.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("minValue", numberSchema()),
                                    entry("defaultValue", numberSchema()),
                                    entry("maxValue", numberSchema()),
                                    entry("repeat", booleanSchema()),
                                    entry("decimalPlaces", integerSchema("Parameter decimal places (0..6).", 0, 6)),
                                    entry(
                                            "description",
                                            stringSchema("Parameter description.", 0, MAX_ARGUMENT_STRING_LENGTH))),
                            List.of(
                                    "kind",
                                    "parameterId",
                                    "name",
                                    "minValue",
                                    "defaultValue",
                                    "maxValue",
                                    "repeat",
                                    "decimalPlaces",
                                    "description")),
                    arguments -> new EditorParameterDetailedSettingRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "parameterId"),
                            McpHistoryCommandDomain.requiredString(arguments, "name"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "minValue"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "defaultValue"),
                            McpHistoryCommandDomain.requiredFloat(arguments, "maxValue"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "repeat"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "decimalPlaces"),
                            optionalEmptyString(arguments, "description"))),
            new Contract(
                    "show_morph_target_constraint_edit_dialog",
                    EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                    EditorMorphTargetConstraintEditRequest.class,
                    List.of(
                            "action",
                            "morphTargetParameterId",
                            "constraintParameterId",
                            "constraintParameterValue",
                            "blendWeight"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("show_morph_target_constraint_edit_dialog")),
                                    entry(
                                            "action",
                                            immutableMap(
                                                    entry("type", "string"),
                                                    entry("enum", List.of("ADD", "REMOVE", "CLEAR")))),
                                    entry(
                                            "morphTargetParameterId",
                                            stringSchema("Morph-target parameter ID.", 0, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry(
                                            "constraintParameterId",
                                            stringSchema("Constraint parameter ID.", 0, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("constraintParameterValue", numberSchema()),
                                    entry("blendWeight", numberSchema())),
                            List.of("kind", "action")),
                    arguments -> {
                        final EditorMorphTargetConstraintEditRequest.Action action =
                                morphConstraintAction(McpHistoryCommandDomain.requiredString(arguments, "action"));
                        final String morphId = optionalEmptyString(arguments, "morphTargetParameterId");
                        final String constraintId = optionalEmptyString(arguments, "constraintParameterId");
                        final float value = optionalFloat(arguments, "constraintParameterValue")
                                .orElse(0.0f);
                        final float weight =
                                optionalFloat(arguments, "blendWeight").orElse(0.0f);
                        return new EditorMorphTargetConstraintEditRequest(action, morphId, constraintId, value, weight);
                    }),
            new Contract(
                    "show_viewer",
                    EditorParameterizedCommand.SHOW_VIEWER,
                    EditorShowViewerRequest.class,
                    List.of("reorganizeTrackCursorSettings"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("show_viewer")),
                                    entry("reorganizeTrackCursorSettings", booleanSchema())),
                            List.of("kind", "reorganizeTrackCursorSettings")),
                    arguments -> new EditorShowViewerRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "reorganizeTrackCursorSettings"))),
            new Contract(
                    "validate_deformer_dialog",
                    EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG,
                    EditorValidateDeformerDialogRequest.class,
                    List.of(),
                    objectSchema(
                            immutableMap(entry("kind", constantSchema("validate_deformer_dialog"))), List.of("kind")),
                    arguments -> new EditorValidateDeformerDialogRequest()),
            new Contract(
                    "validate_parameter_mapping_dialog",
                    EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG,
                    EditorValidateParameterMappingDialogRequest.class,
                    List.of(),
                    objectSchema(
                            immutableMap(entry("kind", constantSchema("validate_parameter_mapping_dialog"))),
                            List.of("kind")),
                    arguments -> new EditorValidateParameterMappingDialogRequest()),
            new Contract(
                    "convert_id_model",
                    EditorParameterizedCommand.CONVERT_ID_MODEL,
                    EditorConvertIdModelRequest.class,
                    List.of(),
                    objectSchema(immutableMap(entry("kind", constantSchema("convert_id_model"))), List.of("kind")),
                    arguments -> new EditorConvertIdModelRequest()),
            new Contract(
                    "modeling_statistics",
                    EditorParameterizedCommand.MODELING_STATISTICS,
                    EditorModelingStatisticsRequest.class,
                    List.of("autoUpdate"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("modeling_statistics")),
                                    entry("autoUpdate", booleanSchema())),
                            List.of("kind", "autoUpdate")),
                    arguments -> new EditorModelingStatisticsRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "autoUpdate")))));

    private final List<Contract> contracts;
    private final Map<String, Contract> byKind;

    private McpParameterizedCommandRegistry(final List<Contract> contracts) {
        final List<Contract> verified = new ArrayList<>();
        final LinkedHashMap<String, Contract> map = new LinkedHashMap<>();
        for (Contract contract : contracts) {
            if (contract.command().availability() != EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED) {
                continue;
            }
            if (EXCLUDED_UNAVAILABLE_REQUESTS.contains(contract.requestType())
                    || EXCLUDED_FILE_GRANT_REQUESTS.contains(contract.requestType())) {
                continue;
            }
            if (map.put(contract.kind(), contract) != null) {
                throw new IllegalStateException("Duplicate MCP parameterized command kind: " + contract.kind());
            }
            verified.add(contract);
        }
        this.contracts = List.copyOf(verified);
        this.byKind = Collections.unmodifiableMap(map);
    }

    static McpParameterizedCommandRegistry defaultRegistry() {
        return DEFAULT;
    }

    List<Contract> contracts() {
        return contracts;
    }

    List<Map<String, Object>> typedContracts() {
        return contracts.stream().map(Contract::toResourceEntry).toList();
    }

    List<Map<String, Object>> nonHeadlessUiCommands() {
        return NON_HEADLESS_UI_COMMANDS.stream()
                .map(NonHeadlessUiEntry::toResourceEntry)
                .toList();
    }

    List<Map<String, Object>> oneOfSchemas() {
        return contracts.stream().map(Contract::inputSchema).toList();
    }

    EditorParameterizedRequest parse(final String kind, final Map<String, Object> arguments) {
        final Contract contract = byKind.get(kind);
        if (contract == null) {
            final String supported = contracts.stream().map(Contract::kind).collect(Collectors.joining(", "));
            throw new McpHistoryCommandDomain.InputException("kind must be direct or one of: " + supported);
        }
        final List<String> allowed = new ArrayList<>(contract.fields().size() + 1);
        allowed.add("kind");
        allowed.addAll(contract.fields());
        McpHistoryCommandDomain.only(arguments, allowed.toArray(String[]::new));
        try {
            return contract.factory().create(arguments);
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(failure.getMessage());
        }
    }

    private static EditorAutoBlend4CornerRequest.TargetType autoBlendTargetScope(final Map<String, Object> arguments) {
        final String raw = optionalString(arguments, "targetScope");
        if (raw == null) {
            return EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT;
        }
        try {
            return EditorAutoBlend4CornerRequest.TargetType.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(
                    "targetScope must be SELECTED_OBJECT, ALL_OBJECT, ALL_DRAWABLE, or ALL_DEFORMER");
        }
    }

    private static EditorAutoBlend4CornerRequest.BaseType autoBlendBaseType(final Map<String, Object> arguments) {
        final String raw = optionalString(arguments, "baseType");
        if (raw == null) {
            return EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM;
        }
        try {
            return EditorAutoBlend4CornerRequest.BaseType.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(
                    "baseType must be USE_DEFAULT_VALUE_OF_PARAM or USE_CENTER_OF_PARAM");
        }
    }

    private static String optionalString(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return null;
        }
        return McpHistoryCommandDomain.requiredString(arguments, key);
    }

    private static boolean optionalBoolean(
            final Map<String, Object> arguments, final String key, final boolean defaultValue) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return defaultValue;
        }
        return McpHistoryCommandDomain.requiredBoolean(arguments, key);
    }

    private static EditorModelingReflectionRequest.Axis reflectionAxis(final String raw) {
        try {
            return EditorModelingReflectionRequest.Axis.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("axis must be HORIZONTAL, VERTICAL, or BOTH");
        }
    }

    private static EditorEditExtensionInterpolationRequest.InterpolationType interpolationType(final String raw) {
        try {
            return EditorEditExtensionInterpolationRequest.InterpolationType.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("interpolationType must be LINEAR or ELLIPTICAL");
        }
    }

    private static EditorMorphTargetConstraintEditRequest.Action morphConstraintAction(final String raw) {
        try {
            return EditorMorphTargetConstraintEditRequest.Action.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("action must be ADD, REMOVE, or CLEAR");
        }
    }

    private static String optionalEmptyString(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return "";
        }
        if (!(value instanceof String text) || text.length() > MAX_ARGUMENT_STRING_LENGTH) {
            throw new McpHistoryCommandDomain.InputException(key + " must be a string");
        }
        return text;
    }

    private static EditorInversionOfMovementRequest parseInversionOfMovement(final Map<String, Object> arguments) {
        final boolean hasSingle = arguments.containsKey("parameterId") && arguments.get("parameterId") != null;
        final boolean hasList = arguments.containsKey("parameterIds") && arguments.get("parameterIds") != null;
        if (hasSingle && hasList) {
            throw new McpHistoryCommandDomain.InputException("provide either parameterId or parameterIds, not both");
        }
        if (!hasSingle && !hasList) {
            throw new McpHistoryCommandDomain.InputException("either parameterId or parameterIds must be provided");
        }
        final List<String> parameterIds = hasSingle
                ? List.of(McpHistoryCommandDomain.requiredString(arguments, "parameterId"))
                : optionalStringList(arguments, "parameterIds");
        if (parameterIds.isEmpty()) {
            throw new McpHistoryCommandDomain.InputException("parameterIds must not be empty");
        }
        final boolean invertHorizontal = McpHistoryCommandDomain.requiredBoolean(arguments, "invertHorizontal");
        final boolean invertVertical = McpHistoryCommandDomain.requiredBoolean(arguments, "invertVertical");
        final boolean skipSetupCulling =
                optionalBoolean(arguments, "skipSetupCulling").orElse(false);
        final Optional<Boolean> reflectRotDeformerPosition = optionalBoolean(arguments, "reflectRotDeformerPosition");
        return new EditorInversionOfMovementRequest(
                parameterIds, invertHorizontal, invertVertical, skipSetupCulling, reflectRotDeformerPosition);
    }

    private static Optional<Boolean> optionalBoolean(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(McpHistoryCommandDomain.requiredBoolean(arguments, key));
    }

    private static Optional<Float> optionalFloat(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(McpHistoryCommandDomain.requiredFloat(arguments, key));
    }

    private static Optional<Integer> optionalInteger(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(McpHistoryCommandDomain.requiredInteger(arguments, key));
    }

    private static Color color(final Map<String, Object> values) {
        McpHistoryCommandDomain.only(values, "red", "green", "blue", "alpha");
        return new Color(
                McpHistoryCommandDomain.requiredFloat(values, "red"),
                McpHistoryCommandDomain.requiredFloat(values, "green"),
                McpHistoryCommandDomain.requiredFloat(values, "blue"),
                McpHistoryCommandDomain.requiredFloat(values, "alpha"));
    }

    static Map<String, Object> objectSchema(final Map<String, Object> properties, final List<String> required) {
        return immutableMap(
                entry("type", "object"),
                entry("properties", properties),
                entry("required", List.copyOf(required)),
                entry("additionalProperties", false));
    }

    static Map<String, Object> constantSchema(final Object value) {
        return immutableMap(entry("const", value));
    }

    static Map<String, Object> stringSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "string"),
                entry("description", description),
                entry("minLength", minimum),
                entry("maxLength", maximum));
    }

    private static Map<String, Object> integerSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", minimum),
                entry("maximum", maximum));
    }

    private static Map<String, Object> booleanSchema() {
        return immutableMap(entry("type", "boolean"));
    }

    private static List<String> optionalStringList(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> rawList)) {
            throw new McpHistoryCommandDomain.InputException(key + " must be an array of strings");
        }
        final List<String> result = new ArrayList<>(rawList.size());
        for (Object item : rawList) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > MAX_ARGUMENT_STRING_LENGTH) {
                throw new McpHistoryCommandDomain.InputException(key + " entries must be non-blank strings");
            }
            result.add(text.trim());
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> stringArraySchema(final String description) {
        return immutableMap(
                entry("type", "array"),
                entry("description", description),
                entry("items", stringSchema("Non-blank identifier.", 1, MAX_ARGUMENT_STRING_LENGTH)));
    }

    private static EditorEditMultiKeyRequest parseEditMultiKey(final Map<String, Object> arguments) {
        final Optional<Float> opacity = optionalFloat(arguments, "opacity");
        final Optional<Integer> drawOrder = optionalInteger(arguments, "drawOrder");
        final EditorEditMultiKeyRequest.MultiKeyValueMode opacityMode =
                optionalMultiKeyValueMode(arguments, "opacityMode");
        final EditorEditMultiKeyRequest.MultiKeyValueMode drawOrderMode =
                optionalMultiKeyValueMode(arguments, "drawOrderMode");
        final Optional<EditorEditMultiKeyRequest.MultiKeyColor> multiplyColor =
                optionalMultiKeyColor(arguments, "multiplyColor");
        final EditorEditMultiKeyRequest.MultiKeyColorBlendMode multiplyColorMode =
                optionalMultiKeyColorBlendMode(arguments, "multiplyColorMode");
        final Optional<EditorEditMultiKeyRequest.MultiKeyColor> screenColor =
                optionalMultiKeyColor(arguments, "screenColor");
        final EditorEditMultiKeyRequest.MultiKeyColorBlendMode screenColorMode =
                optionalMultiKeyColorBlendMode(arguments, "screenColorMode");
        final List<EditorEditMultiKeyRequest.ParameterKeySelection> normalParameterKeys =
                optionalParameterKeySelections(arguments, "normalParameterKeys");
        final List<EditorEditMultiKeyRequest.ParameterKeySelection> blendShapeParameterKeys =
                optionalParameterKeySelections(arguments, "blendShapeParameterKeys");
        final EditorEditMultiKeyRequest.UnfilteredKeyScope unfilteredKeyScope =
                optionalUnfilteredKeyScope(arguments, "unfilteredKeyScope");
        return new EditorEditMultiKeyRequest(
                opacity,
                drawOrder,
                opacityMode,
                drawOrderMode,
                multiplyColor,
                multiplyColorMode,
                screenColor,
                screenColorMode,
                normalParameterKeys,
                blendShapeParameterKeys,
                unfilteredKeyScope);
    }

    private static EditorEditMultiKeyForArtPathRequest parseEditMultiKeyForArtPath(
            final Map<String, Object> arguments) {
        final List<EditorEditMultiKeyRequest.ParameterKeySelection> normalParameterKeys =
                optionalParameterKeySelections(arguments, "normalParameterKeys");
        final List<EditorEditMultiKeyRequest.ParameterKeySelection> blendShapeParameterKeys =
                optionalParameterKeySelections(arguments, "blendShapeParameterKeys");
        final boolean addMissingKeys = optionalBoolean(arguments, "addMissingKeys", true);
        final boolean projectSelectedControlPointsOnly =
                optionalBoolean(arguments, "projectSelectedControlPointsOnly", true);
        return new EditorEditMultiKeyForArtPathRequest(
                normalParameterKeys, blendShapeParameterKeys, addMissingKeys, projectSelectedControlPointsOnly);
    }

    private static EditorEditMultiKeyRequest.MultiKeyValueMode optionalMultiKeyValueMode(
            final Map<String, Object> arguments, final String key) {
        final String raw = optionalEmptyString(arguments, key);
        if (raw.isEmpty()) {
            return EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE;
        }
        try {
            return EditorEditMultiKeyRequest.MultiKeyValueMode.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(key + " must be ABSOLUTE or RELATIVE");
        }
    }

    private static EditorEditMultiKeyRequest.MultiKeyColorBlendMode optionalMultiKeyColorBlendMode(
            final Map<String, Object> arguments, final String key) {
        final String raw = optionalEmptyString(arguments, key);
        if (raw.isEmpty()) {
            return EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE;
        }
        try {
            return EditorEditMultiKeyRequest.MultiKeyColorBlendMode.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(key + " must be REPLACE, MULTIPLY, or SCREEN");
        }
    }

    private static EditorEditMultiKeyRequest.UnfilteredKeyScope optionalUnfilteredKeyScope(
            final Map<String, Object> arguments, final String key) {
        final String raw = optionalEmptyString(arguments, key);
        if (raw.isEmpty()) {
            return EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS;
        }
        try {
            return EditorEditMultiKeyRequest.UnfilteredKeyScope.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(key + " must be ALL_KEYFORMS or CURRENT_KEYFORM");
        }
    }

    private static Map<String, Object> toStringKeyedMap(final Map<?, ?> map, final String errorMessage) {
        final Map<String, Object> copy = new LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new McpHistoryCommandDomain.InputException(errorMessage);
            }
            copy.put(key, entry.getValue());
        }
        return copy;
    }

    private static Optional<EditorEditMultiKeyRequest.MultiKeyColor> optionalMultiKeyColor(
            final Map<String, Object> arguments, final String key) {
        final Object raw = arguments.get(key);
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new McpHistoryCommandDomain.InputException(key + " must be an object with red, green, blue");
        }
        final Map<String, Object> values = toStringKeyedMap(map, key + " must be an object with red, green, blue");
        McpHistoryCommandDomain.only(values, "red", "green", "blue");
        return Optional.of(new EditorEditMultiKeyRequest.MultiKeyColor(
                McpHistoryCommandDomain.requiredFloat(values, "red"),
                McpHistoryCommandDomain.requiredFloat(values, "green"),
                McpHistoryCommandDomain.requiredFloat(values, "blue")));
    }

    private static List<EditorEditMultiKeyRequest.ParameterKeySelection> optionalParameterKeySelections(
            final Map<String, Object> arguments, final String key) {
        final Object raw = arguments.get(key);
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new McpHistoryCommandDomain.InputException(key + " must be an array");
        }
        final List<EditorEditMultiKeyRequest.ParameterKeySelection> result = new ArrayList<>(items.size());
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new McpHistoryCommandDomain.InputException(
                        key + " entries must be objects with parameterId and keyValues");
            }
            final Map<String, Object> entry =
                    toStringKeyedMap(map, key + " entries must be objects with parameterId and keyValues");
            McpHistoryCommandDomain.only(entry, "parameterId", "keyValues");
            final String parameterId = McpHistoryCommandDomain.requiredString(entry, "parameterId");
            final Object rawValues = entry.get("keyValues");
            if (!(rawValues instanceof List<?> rawFloatList) || rawFloatList.isEmpty()) {
                throw new McpHistoryCommandDomain.InputException("keyValues must be a non-empty array of numbers");
            }
            final List<Float> keyValues = new ArrayList<>(rawFloatList.size());
            for (Object numObj : rawFloatList) {
                if (!(numObj instanceof Number number)) {
                    throw new McpHistoryCommandDomain.InputException("keyValues entries must be numbers");
                }
                keyValues.add(number.floatValue());
            }
            result.add(new EditorEditMultiKeyRequest.ParameterKeySelection(parameterId, keyValues));
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> multiKeyColorSchema() {
        return objectSchema(
                immutableMap(
                        entry("red", numberSchema()), entry("green", numberSchema()), entry("blue", numberSchema())),
                List.of("red", "green", "blue"));
    }

    private static Map<String, Object> parameterKeySelectionsSchema(final String description) {
        return immutableMap(
                entry("type", "array"),
                entry("description", description),
                entry(
                        "items",
                        objectSchema(
                                immutableMap(
                                        entry(
                                                "parameterId",
                                                stringSchema("Parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                        entry(
                                                "keyValues",
                                                immutableMap(entry("type", "array"), entry("items", numberSchema())))),
                                List.of("parameterId", "keyValues"))));
    }

    private static Map<String, Object> numberSchema() {
        return immutableMap(entry("type", "number"));
    }
}

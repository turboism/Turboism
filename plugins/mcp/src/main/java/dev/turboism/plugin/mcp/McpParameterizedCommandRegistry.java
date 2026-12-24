package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.entry;
import static dev.turboism.plugin.mcp.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorAddParameterForRotationDeformerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoCreateDeformersRequest;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorCreateSceneFromSoundsRequest;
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
import dev.turboism.sdk.cubism.command.EditorNewAnimationRequest;
import dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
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
    static final Set<Class<? extends EditorParameterizedRequest>> EXCLUDED_FILE_GRANT_REQUESTS = Set.of(
            EditorCreateSceneFromSoundsRequest.class,
            EditorExportModelAsPngRequest.class,
            EditorExportModelAsPsdRequest.class);

    /**
     * Parameterized request types that remain fail-closed ({@code EVIDENCE_REQUIRED} /
     * {@code UNAVAILABLE}) without a verified runtime executor and are therefore excluded from MCP.
     */
    static final Set<Class<? extends EditorParameterizedRequest>> EXCLUDED_UNAVAILABLE_REQUESTS =
            Set.of(EditorModelingStatisticsRequest.class);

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
                    List.of("blendMesh", "blendDeformer", "blendOpacity", "blendDrawOrder"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("auto_blend_4_corner")),
                                    entry("blendMesh", booleanSchema()),
                                    entry("blendDeformer", booleanSchema()),
                                    entry("blendOpacity", booleanSchema()),
                                    entry("blendDrawOrder", booleanSchema())),
                            List.of("kind", "blendMesh", "blendDeformer", "blendOpacity", "blendDrawOrder")),
                    arguments -> new EditorAutoBlend4CornerRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendMesh"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendDeformer"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendOpacity"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "blendDrawOrder"))),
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
                    List.of("parameterId", "invertHorizontal", "invertVertical"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("inversion_of_movement")),
                                    entry("parameterId", stringSchema("Parameter ID.", 1, MAX_ARGUMENT_STRING_LENGTH)),
                                    entry("invertHorizontal", booleanSchema()),
                                    entry("invertVertical", booleanSchema())),
                            List.of("kind", "parameterId", "invertHorizontal", "invertVertical")),
                    arguments -> new EditorInversionOfMovementRequest(
                            McpHistoryCommandDomain.requiredString(arguments, "parameterId"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "invertHorizontal"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "invertVertical"))),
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
                    List.of("opacity", "drawOrder"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("edit_multikey")),
                                    entry("opacity", numberSchema()),
                                    entry("drawOrder", integerSchema("Draw order in [0, 1000].", 0, 1000))),
                            List.of("kind")),
                    arguments -> new EditorEditMultiKeyRequest(
                            optionalFloat(arguments, "opacity"), optionalInteger(arguments, "drawOrder"))),
            new Contract(
                    "edit_multikey_for_artpath",
                    EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
                    EditorEditMultiKeyForArtPathRequest.class,
                    List.of("opacity", "drawOrder"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("edit_multikey_for_artpath")),
                                    entry("opacity", numberSchema()),
                                    entry("drawOrder", integerSchema("Draw order in [0, 1000].", 0, 1000))),
                            List.of("kind")),
                    arguments -> new EditorEditMultiKeyForArtPathRequest(
                            optionalFloat(arguments, "opacity"), optionalInteger(arguments, "drawOrder"))),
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
                            McpHistoryCommandDomain.requiredInteger(arguments, "insertIndex")))));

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

    private static Map<String, Object> numberSchema() {
        return immutableMap(entry("type", "number"));
    }
}

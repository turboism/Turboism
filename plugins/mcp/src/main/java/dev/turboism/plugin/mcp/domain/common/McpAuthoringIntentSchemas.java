package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.booleanSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.boundedArray;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.integer;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.nonEmptyBoundedArray;
import static dev.turboism.plugin.mcp.support.McpSchemas.nullable;
import static dev.turboism.plugin.mcp.support.McpSchemas.numberSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;
import static dev.turboism.plugin.mcp.support.McpSchemas.stringSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.text;

import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.quality.McpGeometryTransforms;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON Schema definitions for {@link McpAuthoringIntentDomain}. */
final class McpAuthoringIntentSchemas {

    static final int MAX_SHAPES = 64;
    static final int MAX_PHYSICS_GROUPS = 128;
    static final int MAX_PHYSICS_BINDINGS = 64;
    static final int MAX_PHYSICS_VERTICES = 32;
    static final int MAX_ID_LENGTH = 256;
    static final int MIN_FPS = 1;
    static final int MAX_FPS = 240;

    static final List<String> OBJECT_KINDS =
            List.of("art_mesh", "warp_deformer", "rotation_deformer", "art_path", "part", "alias", "glue");
    static final List<String> PHYSICS_SOURCE_TYPES = List.of("X", "Y", "ANGLE");

    private McpAuthoringIntentSchemas() {}

    static Map<String, Object> compileDefinition() {
        return linked(
                entry("name", McpDomainConstants.AUTHORING_INTENT_COMPILE_TOOL),
                entry("title", "Compile declarative authoring intent"),
                entry(
                        "description",
                        "Read-only compiler that inspects the active Cubism model and compiles a high-level "
                                + "declarative 'axis' or 'physics' authoring intent into schema-validated "
                                + "transaction steps ({id, tool, arguments}) ready for turboism.transaction.execute, "
                                + "turboism.draft.stage, or turboism.authoring.intent.apply without mutating the "
                                + "model or advancing Undo history."),
                entry("inputSchema", intentInputSchema(false)),
                entry("outputSchema", compileOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    static Map<String, Object> applyDefinition() {
        return linked(
                entry("name", McpDomainConstants.AUTHORING_INTENT_APPLY_TOOL),
                entry("title", "Apply declarative authoring intent"),
                entry(
                        "description",
                        "Compiles and atomically executes a high-level declarative 'axis' or 'physics' authoring "
                                + "intent inside a single named native Undo transaction with optional expectedState "
                                + "CAS verification and pre-commit geometry safety gating (enforce or warn_only)."),
                entry("inputSchema", intentInputSchema(true)),
                entry("outputSchema", applyOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", false,
                                "openWorldHint", false)));
    }

    static Map<String, Object> intentInputSchema(final boolean includeGeometrySafety) {
        return linked(entry(
                "oneOf", List.of(axisIntentSchema(includeGeometrySafety), physicsIntentSchema(includeGeometrySafety))));
    }

    private static Map<String, Object> axisIntentSchema(final boolean includeGeometrySafety) {
        final LinkedHashMap<String, Object> props = new LinkedHashMap<>();
        props.put("intent", enumSchema(List.of("axis")));
        props.put("label", text(AuthoringTransactionOptions.MAX_LABEL_LENGTH));
        props.put("expectedState", McpExpectedState.schema());
        props.put("parameter", axisParameterSchema());
        props.put("shapes", nonEmptyBoundedArray(axisShapeSchema(), MAX_SHAPES));
        props.put("mirror", booleanSchema());
        props.put("axisX", numberSchema());
        if (includeGeometrySafety) {
            props.put("geometrySafety", McpPreCommitGeometryGate.policyInputSchema());
        }
        return object(Collections.unmodifiableMap(props), List.of("intent", "parameter", "shapes"));
    }

    private static Map<String, Object> physicsIntentSchema(final boolean includeGeometrySafety) {
        final LinkedHashMap<String, Object> props = new LinkedHashMap<>();
        props.put("intent", enumSchema(List.of("physics")));
        props.put("label", text(AuthoringTransactionOptions.MAX_LABEL_LENGTH));
        props.put("expectedState", McpExpectedState.schema());
        props.put("groups", nonEmptyBoundedArray(physicsGroupSchema(), MAX_PHYSICS_GROUPS));
        props.put("gravityX", numberSchema());
        props.put("gravityY", numberSchema());
        props.put("windX", numberSchema());
        props.put("windY", numberSchema());
        props.put("settingFps", nullable(integer(MIN_FPS, MAX_FPS)));
        props.put("autoBoostOutput", booleanSchema());
        if (includeGeometrySafety) {
            props.put("geometrySafety", McpPreCommitGeometryGate.policyInputSchema());
        }
        return object(Collections.unmodifiableMap(props), List.of("intent", "groups"));
    }

    private static Map<String, Object> axisParameterSchema() {
        final LinkedHashMap<String, Object> props = new LinkedHashMap<>();
        props.put("id", text(MAX_ID_LENGTH));
        props.put("name", text(MAX_ID_LENGTH));
        props.put("min", numberSchema());
        props.put("default", numberSchema());
        props.put("max", numberSchema());
        props.put("type", enumSchema(List.of("normal", "blend_shape")));
        props.put("repeat", booleanSchema());
        props.put("groupId", text(MAX_ID_LENGTH));
        props.put("decimalPlaces", integer(ParameterMetadata.MIN_DECIMAL_PLACES, ParameterMetadata.MAX_DECIMAL_PLACES));
        props.put("description", text(0, 1024));
        return object(Collections.unmodifiableMap(props), List.of("id"));
    }

    private static Map<String, Object> axisShapeSchema() {
        final Map<String, Object> point = object(Map.of("x", numberSchema(), "y", numberSchema()));
        final Map<String, Object> pointOverride = object(Map.of(
                "index", integer(0, McpKeyformWritePlan.MAX_POINTS - 1),
                "x", numberSchema(),
                "y", numberSchema()));
        final Map<String, Object> pointDelta = object(Map.of(
                "index", integer(0, McpKeyformWritePlan.MAX_POINTS - 1),
                "dx", numberSchema(),
                "dy", numberSchema()));
        final Map<String, Object> colorUnit = object(properties(
                entry("r", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1))),
                entry("g", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1))),
                entry("b", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1))),
                entry("a", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1)))));
        final Map<String, Object> artPathPoint = object(
                properties(
                        entry("pointId", text(4096)),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("width", linked(entry("type", "number"), entry("minimum", 0))),
                        entry("opacity", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1))),
                        entry("color", colorUnit),
                        entry("corner", booleanSchema())),
                List.of("x", "y"));
        final Map<String, Object> rotationForm = object(
                properties(
                        entry("angle", numberSchema()),
                        entry("angleDelta", numberSchema()),
                        entry("originX", numberSchema()),
                        entry("originDx", numberSchema()),
                        entry("originY", numberSchema()),
                        entry("originDy", numberSchema()),
                        entry("scale", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("scaleDelta", numberSchema()),
                        entry("reflectedX", booleanSchema()),
                        entry("reflectedY", booleanSchema())),
                List.of());
        final Map<String, Object> coordMap =
                linked(entry("type", "object"), entry("additionalProperties", numberSchema()));

        final LinkedHashMap<String, Object> props = new LinkedHashMap<>();
        props.put("objectKind", enumSchema(OBJECT_KINDS));
        props.put("objectId", text(4096));
        props.put("value", numberSchema());
        props.put("coordinates", coordMap);
        props.put("mirror", booleanSchema());
        props.put("axisX", numberSchema());
        props.put("fromDefault", booleanSchema());
        props.put("transform", McpGeometryTransforms.schema());
        props.put("positions", nonEmptyBoundedArray(point, McpKeyformWritePlan.MAX_POINTS));
        props.put("positionOverrides", nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS));
        props.put("positionDeltas", nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS));
        props.put("controlPoints", nonEmptyBoundedArray(artPathPoint, McpKeyformWritePlan.MAX_POINTS));
        props.put("controlPointOverrides", nonEmptyBoundedArray(pointOverride, McpKeyformWritePlan.MAX_POINTS));
        props.put("controlPointDeltas", nonEmptyBoundedArray(pointDelta, McpKeyformWritePlan.MAX_POINTS));
        props.put("form", rotationForm);
        props.put("drawOrder", integer(0, 1000));
        props.put("opacity", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1)));
        props.put("intensity", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1)));
        props.put("multiplyColor", colorUnit);
        props.put("screenColor", colorUnit);
        return object(Collections.unmodifiableMap(props), List.of("objectKind", "objectId", "value"));
    }

    private static Map<String, Object> physicsGroupSchema() {
        final Map<String, Object> normalization = object(
                properties(
                        entry("positionMin", numberSchema()),
                        entry("positionDefault", numberSchema()),
                        entry("positionMax", numberSchema()),
                        entry("angleMin", numberSchema()),
                        entry("angleDefault", numberSchema()),
                        entry("angleMax", numberSchema())),
                List.of());
        final Map<String, Object> inputBinding = object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("type", enumSchema(PHYSICS_SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> outputBinding = object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("vertexIndex", integer(0, MAX_PHYSICS_VERTICES - 1)),
                        entry("type", enumSchema(PHYSICS_SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("scale", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> vertex = object(
                properties(
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("length", linked(entry("type", "number"), entry("minimum", 0))),
                        entry("radius", linked(entry("type", "number"), entry("minimum", 0)))),
                List.of());
        return object(
                properties(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("enabled", booleanSchema()),
                        entry("inputPreset", text(MAX_ID_LENGTH)),
                        entry("pendulumPreset", text(MAX_ID_LENGTH)),
                        entry("normalization", normalization),
                        entry("inputs", boundedArray(inputBinding, MAX_PHYSICS_BINDINGS)),
                        entry("outputs", boundedArray(outputBinding, MAX_PHYSICS_BINDINGS)),
                        entry("vertices", array(vertex, 2, MAX_PHYSICS_VERTICES))),
                List.of("id"));
    }

    static Map<String, Object> compiledStepSchema() {
        return object(
                properties(
                        entry(
                                "id",
                                linked(
                                        entry("type", "string"),
                                        entry("pattern", McpTransactionDomain.STEP_ID.pattern()))),
                        entry("tool", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("arguments", linked(entry("type", "object")))),
                List.of("id", "tool", "arguments"));
    }

    static Map<String, Object> diagnosticSchema() {
        return object(
                properties(
                        entry("severity", enumSchema(List.of("info", "warning", "error"))),
                        entry("code", stringSchema()),
                        entry("message", stringSchema())),
                List.of("severity", "code", "message"));
    }

    private static Map<String, Object> compileOutputSchema() {
        return object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("intent", enumSchema(List.of("axis", "physics"))),
                        entry("label", stringSchema()),
                        entry("summary", stringSchema()),
                        entry("capturedState", McpExpectedState.schema()),
                        entry("steps", boundedArray(compiledStepSchema(), McpTransactionDomain.MAX_STEPS)),
                        entry("diagnostics", array(diagnosticSchema())),
                        entry("code", stringSchema()),
                        entry("message", stringSchema()),
                        entry("diagnosticId", stringSchema())),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        return object(
                properties(
                        entry("ok", booleanSchema()),
                        entry(
                                "outcome",
                                enumSchema(List.of(
                                        "COMMITTED",
                                        "NO_CHANGE",
                                        "ROLLED_BACK",
                                        "REJECTED_STALE",
                                        "REJECTED_SCOPE",
                                        "UNAVAILABLE",
                                        "RECOVERY_FAILED",
                                        "REJECTED_REQUEST"))),
                        entry("intent", enumSchema(List.of("axis", "physics"))),
                        entry("label", stringSchema()),
                        entry("summary", stringSchema()),
                        entry("capturedState", McpExpectedState.schema()),
                        entry("postState", McpExpectedState.schema()),
                        entry("steps", array(McpTransactionDomain.executedStepOutputSchema())),
                        entry("compiledSteps", boundedArray(compiledStepSchema(), McpTransactionDomain.MAX_STEPS)),
                        entry("receipt", McpTransactionDomain.receiptOutputSchema()),
                        entry("safetyReport", McpPreCommitGeometryGate.safetyReportSchema()),
                        entry("diagnostics", array(diagnosticSchema())),
                        entry("code", stringSchema()),
                        entry("message", stringSchema()),
                        entry("diagnosticId", stringSchema())),
                List.of("ok", "outcome", "steps"));
    }
}

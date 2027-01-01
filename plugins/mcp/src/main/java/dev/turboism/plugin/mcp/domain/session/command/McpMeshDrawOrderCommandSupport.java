package dev.turboism.plugin.mcp.domain.session.command;

import static dev.turboism.plugin.mcp.domain.session.command.McpParameterizedCommandSchemas.constantSchema;
import static dev.turboism.plugin.mcp.domain.session.command.McpParameterizedCommandSchemas.integerSchema;
import static dev.turboism.plugin.mcp.domain.session.command.McpParameterizedCommandSchemas.objectSchema;
import static dev.turboism.plugin.mcp.domain.session.command.McpParameterizedCommandSchemas.optionalInteger;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Schema builders and request parsers for mesh draw-order parameterized editor commands.
 */
public final class McpMeshDrawOrderCommandSupport {

    private McpMeshDrawOrderCommandSupport() {}

    static Map<String, Object> changeMeshDrawOrderSchema() {
        return objectSchema(
                immutableMap(
                        entry("kind", constantSchema("change_mesh_draw_order")),
                        entry("startValue", integerSchema("Starting draw order in [0, 1000].", 0, 1000)),
                        entry(
                                "drawOrder",
                                integerSchema(
                                        "Legacy alias for startValue in [0, 1000] (provide either startValue or drawOrder).",
                                        0,
                                        1000)),
                        entry(
                                "stepValue",
                                integerSchema("Optional per-mesh decrement in [0, 100] (defaults to 0).", 0, 100))),
                List.of("kind"));
    }

    static Map<String, Object> changeAllMeshDrawOrderSchema() {
        return objectSchema(
                immutableMap(
                        entry("kind", constantSchema("change_all_mesh_draw_order")),
                        entry(
                                "stepMode",
                                immutableMap(
                                        entry("type", "string"),
                                        entry("enum", List.of("AUTO", "MANUAL")),
                                        entry(
                                                "description",
                                                "Step mode (AUTO uses Cubism's piecewise table; MANUAL uses stepValue). Defaults to AUTO."))),
                        entry(
                                "stepValue",
                                integerSchema(
                                        "Manual step decrement in [0, 100] (required when stepMode is MANUAL, omitted for AUTO).",
                                        0,
                                        100))),
                List.of("kind"));
    }

    static EditorChangeMeshDrawOrderRequest parseChangeMeshDrawOrder(final Map<String, Object> arguments) {
        final boolean hasStart = arguments.containsKey("startValue") && arguments.get("startValue") != null;
        final boolean hasLegacy = arguments.containsKey("drawOrder") && arguments.get("drawOrder") != null;
        if (hasStart && hasLegacy) {
            throw new McpHistoryCommandDomain.InputException("provide either startValue or drawOrder, not both");
        }
        if (!hasStart && !hasLegacy) {
            throw new McpHistoryCommandDomain.InputException("either startValue or drawOrder must be provided");
        }
        final int startValue = hasStart
                ? McpHistoryCommandDomain.requiredInteger(arguments, "startValue")
                : McpHistoryCommandDomain.requiredInteger(arguments, "drawOrder");
        final int stepValue = optionalInteger(arguments, "stepValue").orElse(0);
        try {
            return EditorChangeMeshDrawOrderRequest.of(startValue, stepValue);
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(failure.getMessage());
        }
    }

    static EditorChangeAllMeshDrawOrderRequest parseChangeAllMeshDrawOrder(final Map<String, Object> arguments) {
        final Object rawMode = arguments.get("stepMode");
        final EditorChangeAllMeshDrawOrderRequest.StepMode stepMode;
        if (rawMode == null) {
            stepMode = EditorChangeAllMeshDrawOrderRequest.StepMode.AUTO;
        } else if (rawMode instanceof String text && !text.isBlank()) {
            try {
                stepMode = EditorChangeAllMeshDrawOrderRequest.StepMode.valueOf(
                        text.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException failure) {
                throw new McpHistoryCommandDomain.InputException("stepMode must be AUTO or MANUAL");
            }
        } else {
            throw new McpHistoryCommandDomain.InputException("stepMode must be AUTO or MANUAL");
        }
        final Optional<Integer> stepValue = optionalInteger(arguments, "stepValue");
        try {
            return new EditorChangeAllMeshDrawOrderRequest(stepMode, stepValue);
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(failure.getMessage());
        }
    }
}

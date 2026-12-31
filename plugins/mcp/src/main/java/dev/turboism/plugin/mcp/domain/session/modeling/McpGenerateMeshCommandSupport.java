package dev.turboism.plugin.mcp.domain.session.modeling;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import java.util.List;
import java.util.Map;

/**
 * Schema and argument-parsing support for the MCP auto-generate mesh parameterized commands
 * ({@code generate_mesh_in_modeling_mode} and {@code generate_mesh_in_mesh_editor_mode}).
 */
public final class McpGenerateMeshCommandSupport {

    private static final int MAX_ARGUMENT_STRING_LENGTH = 256;

    /** Allowed argument field names for auto-generate mesh parameterized commands. */
    public static final List<String> FIELDS = List.of(
            "preset",
            "outerDensity",
            "innerDensity",
            "margin",
            "innerMargin",
            "minMargin",
            "densityScale",
            "minBoundsPt",
            "thresholdAlpha");

    private McpGenerateMeshCommandSupport() {}

    /**
     * Builds the JSON Schema for an auto-generate mesh parameterized command variant.
     *
     * @param kind command kind discriminator
     * @return immutable JSON Schema map
     */
    public static Map<String, Object> generateMeshSchema(final String kind) {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("kind", immutableMap(entry("const", kind))),
                                entry(
                                        "preset",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("enum", List.of("light", "standard", "heavy", "deformation")),
                                                entry(
                                                        "description",
                                                        "Optional auto-mesh preset baseline (light, standard, heavy,"
                                                                + " or deformation). Explicit fields override preset"
                                                                + " defaults."))),
                                entry("outerDensity", integerSchema("Outer polygon density.", 1, 1000)),
                                entry("innerDensity", integerSchema("Inner polygon density.", 0, 1000)),
                                entry("margin", integerSchema("Outer polygon margin in pixels.", 0, 1000)),
                                entry("innerMargin", integerSchema("Inner polygon margin in pixels.", 0, 1000)),
                                entry("minMargin", integerSchema("Minimum contour margin in pixels.", 0, 1000)),
                                entry(
                                        "densityScale",
                                        immutableMap(
                                                entry("type", "number"),
                                                entry(
                                                        "description",
                                                        "Global density scale multiplier (must be finite and > 0)."),
                                                entry("exclusiveMinimum", 0))),
                                entry("minBoundsPt", integerSchema("Minimum bounding polygon vertex count.", 0, 1000)),
                                entry(
                                        "thresholdAlpha",
                                        integerSchema("Alpha threshold for opaque contour detection.", 0, 255)))),
                entry("required", List.of("kind")),
                entry("additionalProperties", false));
    }

    /**
     * Parses MCP arguments into an {@link EditorGenerateMeshInModelingModeRequest}.
     *
     * @param arguments validated MCP argument map
     * @return parsed modeling-mode mesh generation request
     */
    public static EditorGenerateMeshInModelingModeRequest parseGenerateMeshInModelingMode(
            final Map<String, Object> arguments) {
        final ResolvedMeshArguments resolved = resolveArguments(arguments);
        return new EditorGenerateMeshInModelingModeRequest(
                resolved.outerDensity(),
                resolved.innerDensity(),
                resolved.margin(),
                resolved.innerMargin(),
                resolved.minMargin(),
                resolved.densityScale(),
                resolved.minBoundsPt(),
                resolved.thresholdAlpha());
    }

    /**
     * Parses MCP arguments into an {@link EditorGenerateMeshInMeshEditorModeRequest}.
     *
     * @param arguments validated MCP argument map
     * @return parsed mesh-editor-mode mesh generation request
     */
    public static EditorGenerateMeshInMeshEditorModeRequest parseGenerateMeshInMeshEditorMode(
            final Map<String, Object> arguments) {
        final ResolvedMeshArguments resolved = resolveArguments(arguments);
        return new EditorGenerateMeshInMeshEditorModeRequest(
                resolved.outerDensity(),
                resolved.innerDensity(),
                resolved.margin(),
                resolved.innerMargin(),
                resolved.minMargin(),
                resolved.densityScale(),
                resolved.minBoundsPt(),
                resolved.thresholdAlpha());
    }

    private static ResolvedMeshArguments resolveArguments(final Map<String, Object> arguments) {
        final String preset = optionalPreset(arguments);
        if (preset != null) {
            final NativeAutoMeshOptions base = NativeAutoMeshOptions.forPreset(preset);
            return new ResolvedMeshArguments(
                    McpToolArgParsers.optionalInt(arguments, "outerDensity", base.outerDensity()),
                    McpToolArgParsers.optionalInt(arguments, "innerDensity", base.innerDensity()),
                    McpToolArgParsers.optionalInt(arguments, "margin", base.margin()),
                    McpToolArgParsers.optionalInt(arguments, "innerMargin", base.innerMargin()),
                    McpToolArgParsers.optionalInt(arguments, "minMargin", base.minMargin()),
                    McpToolArgParsers.optionalFloatValue(arguments, "densityScale")
                            .orElse(base.densityScale()),
                    McpToolArgParsers.optionalInt(arguments, "minBoundsPt", base.minBoundsPt()),
                    McpToolArgParsers.optionalInt(arguments, "thresholdAlpha", base.thresholdAlpha()));
        }
        return new ResolvedMeshArguments(
                requiredInteger(arguments, "outerDensity"),
                requiredInteger(arguments, "innerDensity"),
                requiredInteger(arguments, "margin"),
                McpToolArgParsers.optionalNullableInt(arguments, "innerMargin"),
                McpToolArgParsers.optionalNullableInt(arguments, "minMargin"),
                McpToolArgParsers.optionalFloat(arguments, "densityScale"),
                McpToolArgParsers.optionalNullableInt(arguments, "minBoundsPt"),
                McpToolArgParsers.optionalNullableInt(arguments, "thresholdAlpha"));
    }

    private static String optionalPreset(final Map<String, Object> arguments) {
        if (!arguments.containsKey("preset") || arguments.get("preset") == null) {
            return null;
        }
        return McpToolArgParsers.requiredTrimmedText(arguments, "preset", MAX_ARGUMENT_STRING_LENGTH);
    }

    private static int requiredInteger(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key)) {
            throw new IllegalArgumentException(key + " is required");
        }
        return McpToolArgParsers.requiredInt(arguments, key);
    }

    private static Map<String, Object> integerSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", minimum),
                entry("maximum", maximum));
    }

    private record ResolvedMeshArguments(
            int outerDensity,
            int innerDensity,
            int margin,
            Integer innerMargin,
            Integer minMargin,
            Float densityScale,
            Integer minBoundsPt,
            Integer thresholdAlpha) {}
}

package dev.turboism.plugin.mcp.domain.session.modeling;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * JSON Schema builder and argument parser for the {@code texture_atlas} MCP parameterized command.
 */
public final class McpTextureAtlasCommandContract {

    private static final int MAX_ATLAS_NAME_LENGTH = 256;
    private static final Set<String> AUTO_LAYOUT_KEYS =
            Set.of("enabled", "margin", "allowRotation", "useModelImageBounds", "scale");

    private McpTextureAtlasCommandContract() {}

    /**
     * Builds the JSON Schema for {@code texture_atlas} arguments.
     *
     * @return immutable JSON Schema map
     */
    public static Map<String, Object> inputSchema() {
        return objectSchema(
                immutableMap(
                        entry("kind", immutableMap(entry("const", "texture_atlas"))),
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
                        entry("atlasName", stringSchema("Texture atlas name.", 1, MAX_ATLAS_NAME_LENGTH)),
                        entry(
                                "autoInsertType",
                                immutableMap(
                                        entry("type", "string"),
                                        entry(
                                                "description",
                                                "Initial model-image insertion mode when creating the first texture atlas."),
                                        entry("enum", List.of("VISIBLE", "ALL", "NONE")))),
                        entry(
                                "autoLayout",
                                objectSchema(
                                        immutableMap(
                                                entry("enabled", booleanSchema()),
                                                entry(
                                                        "margin",
                                                        immutableMap(
                                                                entry("type", "integer"),
                                                                entry(
                                                                        "description",
                                                                        "Non-negative pixel margin between packed items."),
                                                                entry("minimum", 0))),
                                                entry("allowRotation", booleanSchema()),
                                                entry("useModelImageBounds", booleanSchema()),
                                                entry(
                                                        "scale",
                                                        immutableMap(
                                                                entry("type", "number"),
                                                                entry(
                                                                        "description",
                                                                        "Finite positive auto-layout scale factor."),
                                                                entry("exclusiveMinimum", 0)))),
                                        List.of()))),
                List.of("kind", "width", "height", "atlasName"));
    }

    /**
     * Parses validated MCP arguments into an {@link EditorTextureAtlasRequest}.
     *
     * @param arguments raw MCP command arguments
     * @return validated {@link EditorTextureAtlasRequest}
     */
    public static EditorTextureAtlasRequest parse(final Map<String, Object> arguments) {
        final int width = requiredInteger(arguments, "width");
        final int height = requiredInteger(arguments, "height");
        final String atlasName = requiredString(arguments, "atlasName");
        final String rawInsertType = optionalString(arguments, "autoInsertType");
        final EditorTextureAtlasRequest.AutoInsertType insertType =
                rawInsertType == null ? null : textureAtlasAutoInsertType(rawInsertType);
        final EditorTextureAtlasRequest.AutoLayoutConfig autoLayout = optionalTextureAtlasAutoLayout(arguments);
        return new EditorTextureAtlasRequest(width, height, atlasName, null, null, insertType, autoLayout);
    }

    private static EditorTextureAtlasRequest.AutoInsertType textureAtlasAutoInsertType(final String raw) {
        try {
            return EditorTextureAtlasRequest.AutoInsertType.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("autoInsertType must be VISIBLE, ALL, or NONE", failure);
        }
    }

    private static EditorTextureAtlasRequest.AutoLayoutConfig optionalTextureAtlasAutoLayout(
            final Map<String, Object> arguments) {
        if (!arguments.containsKey("autoLayout") || arguments.get("autoLayout") == null) {
            return null;
        }
        final Map<String, Object> raw = requiredObject(arguments, "autoLayout");
        for (String key : raw.keySet()) {
            if (!AUTO_LAYOUT_KEYS.contains(key)) {
                throw new IllegalArgumentException("unknown argument: " + key);
            }
        }
        final boolean enabled = optionalBoolean(raw, "enabled").orElse(true);
        final Integer margin = optionalInteger(raw, "margin").orElse(null);
        final Boolean allowRotation = optionalBoolean(raw, "allowRotation").orElse(null);
        final Boolean useModelImageBounds =
                optionalBoolean(raw, "useModelImageBounds").orElse(null);
        final Double scale = optionalDouble(raw, "scale").orElse(null);
        return new EditorTextureAtlasRequest.AutoLayoutConfig(
                enabled, margin, allowRotation, useModelImageBounds, scale);
    }

    private static Map<String, Object> requiredObject(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalArgumentException(key + " must be an object");
        }
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String name)) {
                throw new IllegalArgumentException(key + " contains a non-string key");
            }
            result.put(name, entry.getValue());
        }
        return Collections.unmodifiableMap(result);
    }

    private static String requiredString(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        final String normalized = text.strip();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(key + " must not be blank");
        }
        if (normalized.length() > MAX_ATLAS_NAME_LENGTH) {
            throw new IllegalArgumentException(key + " must not exceed " + MAX_ATLAS_NAME_LENGTH + " characters");
        }
        return normalized;
    }

    private static String optionalString(final Map<String, Object> arguments, final String key) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return null;
        }
        return requiredString(arguments, key);
    }

    private static Optional<Boolean> optionalBoolean(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        if (!(value instanceof Boolean result)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return Optional.of(result);
    }

    private static int requiredInteger(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key)) {
            throw new IllegalArgumentException(key + " is required");
        }
        final Object value = values.get(key);
        try {
            if (value instanceof BigDecimal decimal) {
                return decimal.intValueExact();
            }
            if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
                return Math.toIntExact(((Number) value).longValue());
            }
            if (value instanceof Double || value instanceof Float) {
                final double parsed = ((Number) value).doubleValue();
                if (!Double.isFinite(parsed)) {
                    throw new IllegalArgumentException(key + " must be an integer");
                }
                return BigDecimal.valueOf(parsed).intValueExact();
            }
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException(key + " must be an integer", failure);
        }
        throw new IllegalArgumentException(key + " must be an integer");
    }

    private static Optional<Integer> optionalInteger(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(requiredInteger(arguments, key));
    }

    private static Optional<Double> optionalDouble(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof Number number) {
            final double parsed = number.doubleValue();
            if (!Double.isFinite(parsed)) {
                throw new IllegalArgumentException(key + " must be a finite number");
            }
            return Optional.of(parsed);
        }
        throw new IllegalArgumentException(key + " must be a number");
    }

    private static Map<String, Object> objectSchema(final Map<String, Object> properties, final List<String> required) {
        return immutableMap(
                entry("type", "object"),
                entry("properties", properties),
                entry("required", List.copyOf(required)),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> stringSchema(final String description, final int minimum, final int maximum) {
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
}

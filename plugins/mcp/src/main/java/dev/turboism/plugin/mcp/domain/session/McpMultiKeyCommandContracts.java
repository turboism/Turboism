package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Schema builders and argument parsers for {@code edit_multikey} and
 * {@code edit_multikey_for_artpath} MCP parameterized commands.
 */
final class McpMultiKeyCommandContracts {

    private McpMultiKeyCommandContracts() {}

    static McpParameterizedCommandRegistry.Contract editMultiKeyContract() {
        return new McpParameterizedCommandRegistry.Contract(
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
                McpParameterizedCommandRegistry.objectSchema(
                        immutableMap(
                                entry("kind", McpParameterizedCommandRegistry.constantSchema("edit_multikey")),
                                entry("opacity", McpParameterizedCommandRegistry.numberSchema()),
                                entry(
                                        "drawOrder",
                                        McpParameterizedCommandRegistry.integerSchema(
                                                "Draw order or relative delta.", -1000, 1000)),
                                entry(
                                        "opacityMode",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "ABSOLUTE or RELATIVE.",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                entry(
                                        "drawOrderMode",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "ABSOLUTE or RELATIVE.",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                entry("multiplyColor", multiKeyColorSchema()),
                                entry(
                                        "multiplyColorMode",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "REPLACE, MULTIPLY, or SCREEN.",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                entry("screenColor", multiKeyColorSchema()),
                                entry(
                                        "screenColorMode",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "REPLACE, MULTIPLY, or SCREEN.",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                entry(
                                        "normalParameterKeys",
                                        parameterKeySelectionsSchema("Normal parameter key filters.")),
                                entry(
                                        "blendShapeParameterKeys",
                                        parameterKeySelectionsSchema("Blendshape parameter key filters.")),
                                entry(
                                        "unfilteredKeyScope",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "ALL_KEYFORMS or CURRENT_KEYFORM.",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH))),
                        List.of("kind")),
                McpMultiKeyCommandContracts::parseEditMultiKey);
    }

    static McpParameterizedCommandRegistry.Contract editMultiKeyForArtPathContract() {
        return new McpParameterizedCommandRegistry.Contract(
                "edit_multikey_for_artpath",
                EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
                EditorEditMultiKeyForArtPathRequest.class,
                List.of(
                        "normalParameterKeys",
                        "blendShapeParameterKeys",
                        "addMissingKeys",
                        "projectSelectedControlPointsOnly"),
                McpParameterizedCommandRegistry.objectSchema(
                        immutableMap(
                                entry(
                                        "kind",
                                        McpParameterizedCommandRegistry.constantSchema("edit_multikey_for_artpath")),
                                entry(
                                        "normalParameterKeys",
                                        parameterKeySelectionsSchema(
                                                "Normal parameter key selections for ArtPath projection.")),
                                entry(
                                        "blendShapeParameterKeys",
                                        parameterKeySelectionsSchema(
                                                "Blendshape parameter key selections for ArtPath projection.")),
                                entry("addMissingKeys", McpParameterizedCommandRegistry.booleanSchema()),
                                entry(
                                        "projectSelectedControlPointsOnly",
                                        McpParameterizedCommandRegistry.booleanSchema())),
                        List.of("kind")),
                McpMultiKeyCommandContracts::parseEditMultiKeyForArtPath);
    }

    private static EditorEditMultiKeyRequest parseEditMultiKey(final Map<String, Object> arguments) {
        final Optional<Float> opacity = McpParameterizedCommandRegistry.optionalFloat(arguments, "opacity");
        final Optional<Integer> drawOrder = McpParameterizedCommandRegistry.optionalInteger(arguments, "drawOrder");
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
        final boolean addMissingKeys =
                McpParameterizedCommandRegistry.optionalBoolean(arguments, "addMissingKeys", true);
        final boolean projectSelectedControlPointsOnly =
                McpParameterizedCommandRegistry.optionalBoolean(arguments, "projectSelectedControlPointsOnly", true);
        return new EditorEditMultiKeyForArtPathRequest(
                normalParameterKeys, blendShapeParameterKeys, addMissingKeys, projectSelectedControlPointsOnly);
    }

    private static EditorEditMultiKeyRequest.MultiKeyValueMode optionalMultiKeyValueMode(
            final Map<String, Object> arguments, final String key) {
        final String raw = McpParameterizedCommandRegistry.optionalEmptyString(arguments, key);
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
        final String raw = McpParameterizedCommandRegistry.optionalEmptyString(arguments, key);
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
        final String raw = McpParameterizedCommandRegistry.optionalEmptyString(arguments, key);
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
        return McpParameterizedCommandRegistry.objectSchema(
                immutableMap(
                        entry("red", McpParameterizedCommandRegistry.numberSchema()),
                        entry("green", McpParameterizedCommandRegistry.numberSchema()),
                        entry("blue", McpParameterizedCommandRegistry.numberSchema())),
                List.of("red", "green", "blue"));
    }

    static List<String> resolveParameterIds(final Map<String, Object> arguments) {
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
                : McpParameterizedCommandRegistry.optionalStringList(arguments, "parameterIds");
        if (parameterIds.isEmpty()) {
            throw new McpHistoryCommandDomain.InputException("parameterIds must not be empty");
        }
        return parameterIds;
    }

    private static Map<String, Object> parameterKeySelectionsSchema(final String description) {
        return immutableMap(
                entry("type", "array"),
                entry("description", description),
                entry(
                        "items",
                        McpParameterizedCommandRegistry.objectSchema(
                                immutableMap(
                                        entry(
                                                "parameterId",
                                                McpParameterizedCommandRegistry.stringSchema(
                                                        "Parameter ID.",
                                                        1,
                                                        McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                        entry(
                                                "keyValues",
                                                immutableMap(
                                                        entry("type", "array"),
                                                        entry(
                                                                "items",
                                                                McpParameterizedCommandRegistry.numberSchema())))),
                                List.of("parameterId", "keyValues"))));
    }

    static EditorAutoBlend4CornerRequest parseAutoBlend4Corner(final Map<String, Object> arguments) {
        return new EditorAutoBlend4CornerRequest(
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
                optionalBoolean(arguments, "ignoreInvisible", false),
                optionalBoolean(arguments, "blendMultiplyColor", false),
                optionalBoolean(arguments, "blendScreenColor", false));
    }

    private static EditorAutoBlend4CornerRequest.TargetType autoBlendTargetScope(final Map<String, Object> arguments) {
        final String raw = optionalString(arguments, "targetScope");
        if (raw == null) {
            return EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT;
        }
        try {
            return EditorAutoBlend4CornerRequest.TargetType.valueOf(raw.toUpperCase(java.util.Locale.ROOT));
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
            return EditorAutoBlend4CornerRequest.BaseType.valueOf(raw.toUpperCase(java.util.Locale.ROOT));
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
}

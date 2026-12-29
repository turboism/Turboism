package dev.turboism.plugin.mcp.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Schema-driven CLI flag coercion, catalog loading, and pre-flight {@link McpJsonSchema} validation
 * for {@link McpCallCli}.
 *
 * <p>Uses only {@code java.base} and {@link McpBridgeHelpCodec} so the plugin JAR can run
 * standalone without {@code dev.turboism.sdk} on the classpath.</p>
 */
final class McpCallArgBuilder {

    static final String BUNDLED_CATALOG_RESOURCE = "/META-INF/turboism/mcp/help-catalog.json";
    private static final String DEFINITIONS_POINTER = "#/$defs/";

    private McpCallArgBuilder() {}

    record ToolCatalog(Map<String, ToolSpec> byCanonicalName, Map<String, ToolSpec> byPortableName) {

        ToolSpec find(final String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            final String trimmed = name.strip();
            final ToolSpec direct = byCanonicalName.get(trimmed);
            if (direct != null) {
                return direct;
            }
            return byPortableName.get(trimmed);
        }
    }

    record ToolSpec(String canonicalName, String portableName, Map<String, Object> inputSchema) {}

    record FlagArg(String rawName, String rawValue, boolean booleanToggle, boolean negated) {}

    static ToolCatalog loadCatalog(final Path explicitCatalogPath, final Path stateDir) throws IOException {
        if (explicitCatalogPath != null) {
            return parseCatalog(Files.readString(explicitCatalogPath, StandardCharsets.UTF_8));
        }
        try (InputStream bundled = McpCallArgBuilder.class.getResourceAsStream(BUNDLED_CATALOG_RESOURCE)) {
            if (bundled != null) {
                return parseCatalog(new String(bundled.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        if (stateDir != null) {
            final Path published = stateDir.resolve("help-catalog.json");
            if (Files.isRegularFile(published)) {
                return parseCatalog(Files.readString(published, StandardCharsets.UTF_8));
            }
        }
        throw new IOException("Unable to load MCP help catalog snapshot from classpath or " + stateDir);
    }

    static ToolCatalog fromSchemas(final Map<String, Map<String, Object>> schemas) {
        final LinkedHashMap<String, ToolSpec> byCanonical = new LinkedHashMap<>();
        final LinkedHashMap<String, ToolSpec> byPortable = new LinkedHashMap<>();
        for (final Map.Entry<String, Map<String, Object>> entry : schemas.entrySet()) {
            final String canonical = entry.getKey();
            final String portable = canonical.replace('.', '_');
            final ToolSpec spec =
                    new ToolSpec(canonical, portable, entry.getValue() == null ? Map.of() : entry.getValue());
            byCanonical.put(canonical, spec);
            byPortable.put(portable, spec);
        }
        return new ToolCatalog(Collections.unmodifiableMap(byCanonical), Collections.unmodifiableMap(byPortable));
    }

    private static ToolCatalog parseCatalog(final String rawJson) throws IOException {
        final Object decoded;
        try {
            decoded = McpBridgeHelpCodec.parseJson(rawJson);
        } catch (IllegalArgumentException failure) {
            throw new IOException("Malformed help-catalog.json: " + failure.getMessage(), failure);
        }
        if (!(decoded instanceof Map<?, ?> rootMap)) {
            throw new IOException("Expected top-level JSON object in help-catalog.json");
        }
        final Map<String, Object> root = McpBridgeHelpCodec.asStringMap(rootMap);
        final List<Map<String, Object>> ops = McpBridgeHelpCodec.listOfMaps(root.get("operations"));
        final LinkedHashMap<String, ToolSpec> byCanonical = new LinkedHashMap<>();
        final LinkedHashMap<String, ToolSpec> byPortable = new LinkedHashMap<>();
        for (final Map<String, Object> op : ops) {
            final String name = McpBridgeHelpCodec.str(op.get("name"));
            if (name.isEmpty()) {
                continue;
            }
            final String portable = McpBridgeHelpCodec.str(op.get("portableName"));
            final Map<String, Object> schema = op.get("inputSchema") instanceof Map<?, ?> rawSchema
                    ? McpBridgeHelpCodec.asStringMap(rawSchema)
                    : Map.of();
            final ToolSpec spec = new ToolSpec(name, portable.isEmpty() ? name.replace('.', '_') : portable, schema);
            byCanonical.put(spec.canonicalName(), spec);
            byPortable.put(spec.portableName(), spec);
        }
        return new ToolCatalog(Collections.unmodifiableMap(byCanonical), Collections.unmodifiableMap(byPortable));
    }

    static Map<String, Object> parseJsonObject(final String raw, final String sourceLabel) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        final Object decoded;
        try {
            decoded = McpBridgeHelpCodec.parseJson(raw);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid JSON in " + sourceLabel + ": " + failure.getMessage(), failure);
        }
        if (!(decoded instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(sourceLabel + " must be a JSON object");
        }
        return new LinkedHashMap<>(McpBridgeHelpCodec.asStringMap(map));
    }

    static Map<String, Object> buildAndValidate(
            final Map<String, Object> baseBody, final List<FlagArg> flagArgs, final Map<String, Object> inputSchema) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        if (baseBody != null) {
            payload.putAll(baseBody);
        }
        final Map<String, Object> definitions = definitionsOf(inputSchema);
        final Map<String, Map<String, Object>> propertySchemas = collectProperties(inputSchema, definitions);

        for (final FlagArg flag : flagArgs) {
            final String propertyName = resolvePropertyName(flag.rawName(), propertySchemas);
            final Map<String, Object> propSchema = propertySchemas.get(propertyName);
            if (flag.booleanToggle()) {
                payload.put(propertyName, !flag.negated());
                continue;
            }
            if (isArraySchema(propSchema, definitions)
                    && !flag.rawValue().strip().startsWith("[")) {
                final Object coercedItem = coerceItemValue(flag.rawValue(), propSchema, definitions, propertyName);
                final Object existing = payload.get(propertyName);
                final ArrayList<Object> list = new ArrayList<>();
                if (existing instanceof List<?> prev) {
                    list.addAll(prev);
                }
                list.add(coercedItem);
                payload.put(propertyName, list);
                continue;
            }
            final Object coerced = coerceValue(flag.rawValue(), propSchema, definitions, propertyName);
            payload.put(propertyName, coerced);
        }

        if (inputSchema != null && !inputSchema.isEmpty()) {
            final String explanation = McpJsonSchema.explain(payload, inputSchema);
            if (explanation != null) {
                throw new IllegalArgumentException("Schema validation failed: " + explanation);
            }
        }
        return payload;
    }

    static void validateArguments(final Map<String, Object> arguments, final Map<String, Object> inputSchema) {
        if (inputSchema == null || inputSchema.isEmpty()) {
            return;
        }
        final String explanation = McpJsonSchema.explain(arguments == null ? Map.of() : arguments, inputSchema);
        if (explanation != null) {
            throw new IllegalArgumentException("Schema validation failed: " + explanation);
        }
    }

    static boolean isBooleanProperty(final String rawFlagName, final Map<String, Object> inputSchema) {
        if (inputSchema == null || inputSchema.isEmpty()) {
            return false;
        }
        final Map<String, Object> definitions = definitionsOf(inputSchema);
        final Map<String, Map<String, Object>> props = collectProperties(inputSchema, definitions);
        final String resolvedName = resolvePropertyName(rawFlagName, props);
        final Map<String, Object> propSchema = props.get(resolvedName);
        return hasType(propSchema, definitions, "boolean");
    }

    private static String resolvePropertyName(
            final String rawFlagName, final Map<String, Map<String, Object>> properties) {
        if (properties.containsKey(rawFlagName)) {
            return rawFlagName;
        }
        final String camel = kebabToCamel(rawFlagName);
        if (properties.containsKey(camel)) {
            return camel;
        }
        final String snake = rawFlagName.replace('-', '_');
        if (properties.containsKey(snake)) {
            return snake;
        }
        final String normalized = normalizeKey(rawFlagName);
        for (final String key : properties.keySet()) {
            if (normalizeKey(key).equals(normalized)) {
                return key;
            }
        }
        return camel;
    }

    private static String kebabToCamel(final String raw) {
        if (!raw.contains("-")) {
            return raw;
        }
        final StringBuilder sb = new StringBuilder(raw.length());
        boolean upperNext = false;
        for (int i = 0; i < raw.length(); i++) {
            final char c = raw.charAt(i);
            if (c == '-') {
                upperNext = true;
            } else if (upperNext) {
                sb.append(Character.toUpperCase(c));
                upperNext = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String normalizeKey(final String key) {
        final StringBuilder sb = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            final char c = key.charAt(i);
            if (c != '-' && c != '_') {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static Object coerceItemValue(
            final String rawValue,
            final Map<String, Object> arraySchema,
            final Map<String, Object> definitions,
            final String propertyName) {
        final Map<String, Object> resolved = resolveSchema(arraySchema, definitions);
        if (resolved != null && resolved.get("items") instanceof Map<?, ?> rawItems) {
            return coerceValue(rawValue, McpBridgeHelpCodec.asStringMap(rawItems), definitions, propertyName + "[]");
        }
        return coerceHeuristic(rawValue);
    }

    private static Object coerceValue(
            final String rawValue,
            final Map<String, Object> propSchema,
            final Map<String, Object> definitions,
            final String propertyName) {
        final Map<String, Object> resolved = resolveSchema(propSchema, definitions);
        if (resolved == null || resolved.isEmpty()) {
            return coerceHeuristic(rawValue);
        }
        final List<String> types = declaredTypes(resolved);
        if (types.contains("null") && "null".equals(rawValue.strip())) {
            return null;
        }
        if (types.contains("string") && types.size() == 1) {
            return rawValue;
        }
        if (types.contains("boolean")) {
            final String lower = rawValue.strip().toLowerCase(Locale.ROOT);
            if ("true".equals(lower)) {
                return Boolean.TRUE;
            }
            if ("false".equals(lower)) {
                return Boolean.FALSE;
            }
            if (types.size() == 1) {
                throw new IllegalArgumentException("Invalid boolean value for --" + propertyName + ": '" + rawValue
                        + "' (expected true or false)");
            }
        }
        if (types.contains("integer")) {
            try {
                final long val = Long.parseLong(rawValue.strip());
                return val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE ? (int) val : val;
            } catch (NumberFormatException failure) {
                if (!types.contains("number") && !types.contains("string")) {
                    throw new IllegalArgumentException(
                            "Invalid integer value for --" + propertyName + ": '" + rawValue + "'", failure);
                }
            }
        }
        if (types.contains("number")) {
            try {
                final String trimmed = rawValue.strip();
                if (!trimmed.contains(".") && !trimmed.contains("e") && !trimmed.contains("E")) {
                    final long val = Long.parseLong(trimmed);
                    return val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE ? (int) val : val;
                }
                final double d = Double.parseDouble(trimmed);
                if (!Double.isFinite(d)) {
                    throw new IllegalArgumentException(
                            "Number for --" + propertyName + " must be finite: '" + rawValue + "'");
                }
                return d;
            } catch (NumberFormatException failure) {
                if (!types.contains("string")) {
                    throw new IllegalArgumentException(
                            "Invalid number value for --" + propertyName + ": '" + rawValue + "'", failure);
                }
            }
        }
        if (types.contains("array")) {
            final Object parsed = parseJsonLiteral(rawValue, propertyName, "array");
            if (!(parsed instanceof List<?>)) {
                throw new IllegalArgumentException(
                        "Expected JSON array for --" + propertyName + ", got: '" + rawValue + "'");
            }
            return parsed;
        }
        if (types.contains("object")) {
            final Object parsed = parseJsonLiteral(rawValue, propertyName, "object");
            if (!(parsed instanceof Map<?, ?>)) {
                throw new IllegalArgumentException(
                        "Expected JSON object for --" + propertyName + ", got: '" + rawValue + "'");
            }
            return parsed;
        }
        if (types.contains("string")) {
            return rawValue;
        }
        return coerceHeuristic(rawValue);
    }

    private static Object parseJsonLiteral(
            final String rawValue, final String propertyName, final String expectedKind) {
        try {
            return McpBridgeHelpCodec.parseJson(rawValue);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException(
                    "Invalid JSON " + expectedKind + " for --" + propertyName + ": " + failure.getMessage(), failure);
        }
    }

    private static Object coerceHeuristic(final String rawValue) {
        final String trimmed = rawValue.strip();
        if ((trimmed.startsWith("{") && trimmed.endsWith("}")) || (trimmed.startsWith("[") && trimmed.endsWith("]"))) {
            try {
                return McpBridgeHelpCodec.parseJson(trimmed);
            } catch (IllegalArgumentException ignored) {
                return rawValue;
            }
        }
        if ("true".equals(trimmed)) {
            return Boolean.TRUE;
        }
        if ("false".equals(trimmed)) {
            return Boolean.FALSE;
        }
        if ("null".equals(trimmed)) {
            return null;
        }
        return rawValue;
    }

    private static Map<String, Object> definitionsOf(final Map<String, Object> schema) {
        if (schema == null) {
            return Map.of();
        }
        return schema.get("$defs") instanceof Map<?, ?> raw ? McpBridgeHelpCodec.asStringMap(raw) : Map.of();
    }

    private static Map<String, Map<String, Object>> collectProperties(
            final Map<String, Object> schema, final Map<String, Object> definitions) {
        final LinkedHashMap<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (schema == null || schema.isEmpty()) {
            return out;
        }
        collectPropertiesInto(schema, definitions, out, 0);
        return out;
    }

    private static void collectPropertiesInto(
            final Map<String, Object> schema,
            final Map<String, Object> definitions,
            final Map<String, Map<String, Object>> out,
            final int depth) {
        if (schema == null || depth > 8) {
            return;
        }
        final Map<String, Object> resolved = resolveSchema(schema, definitions);
        if (resolved == null) {
            return;
        }
        if (resolved.get("properties") instanceof Map<?, ?> rawProps) {
            for (final Map.Entry<?, ?> entry : rawProps.entrySet()) {
                if (entry.getKey() instanceof String name && entry.getValue() instanceof Map<?, ?> propSchema) {
                    out.putIfAbsent(name, McpBridgeHelpCodec.asStringMap(propSchema));
                }
            }
        }
        if (resolved.get("oneOf") instanceof List<?> alternatives) {
            for (final Object alt : alternatives) {
                if (alt instanceof Map<?, ?> altMap) {
                    collectPropertiesInto(McpBridgeHelpCodec.asStringMap(altMap), definitions, out, depth + 1);
                }
            }
        }
    }

    private static Map<String, Object> resolveSchema(
            final Map<String, Object> schema, final Map<String, Object> definitions) {
        if (schema == null) {
            return null;
        }
        Map<String, Object> current = schema;
        for (int hops = 0; hops < 8; hops++) {
            final Object ref = current.get("$ref");
            if (!(ref instanceof String pointer) || !pointer.startsWith(DEFINITIONS_POINTER)) {
                return current;
            }
            final String name = pointer.substring(DEFINITIONS_POINTER.length());
            final Object target = definitions.get(name);
            if (!(target instanceof Map<?, ?> targetMap)) {
                return current;
            }
            current = McpBridgeHelpCodec.asStringMap(targetMap);
        }
        return current;
    }

    private static boolean isArraySchema(final Map<String, Object> propSchema, final Map<String, Object> definitions) {
        return hasType(propSchema, definitions, "array");
    }

    private static boolean hasType(
            final Map<String, Object> propSchema, final Map<String, Object> definitions, final String expectedType) {
        final Map<String, Object> resolved = resolveSchema(propSchema, definitions);
        return resolved != null && declaredTypes(resolved).contains(expectedType);
    }

    private static List<String> declaredTypes(final Map<String, Object> schema) {
        final Object type = schema.get("type");
        if (type instanceof String s) {
            return List.of(s);
        }
        if (type instanceof List<?> list) {
            final ArrayList<String> out = new ArrayList<>(list.size());
            for (final Object item : list) {
                if (item instanceof String s) {
                    out.add(s);
                }
            }
            return out;
        }
        return List.of();
    }
}

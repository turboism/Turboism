package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Public discovery requests must never enter a write handler or a transaction. */
final class McpBatchHelp {
    private static final String INPUT = "inputSchema";
    private static final String OUTPUT = "outputSchema";
    private static final String PROPERTIES = "properties";
    private static final String DESCRIPTION = "description";
    private static final String OPERATIONS = "operations";
    private static final String OP = "operation";
    private static final String HELP = "help";
    private static final String ONE_OF = "oneOf";
    private static final String EXAMPLE = "example";
    private static final String REQUIRED = "required";
    private static final String OK = "ok";
    private static final String ITEMS = "items";
    private static final String ENUM = "enum";
    private static final String OPTIONAL = "optional";
    private static final int MAX_FIELD_SUMMARY_DEPTH = 3;
    private static final List<String> SELECTORS = List.of(OP, "action", "kind");
    private static final List<?> REQUEST = List.of(Map.of(OP, HELP));
    private static final Map<String, Object> HELP_ITEM = object(Map.of(OP, enumSchema(List.of(HELP))));
    static final Map<String, Object> RESPONSE = object(Map.of(
            OK,
            constant(true),
            HELP,
            object(Map.of(
                    DESCRIPTION,
                    stringSchema(),
                    OPERATIONS,
                    array(stringSchema()),
                    EXAMPLE,
                    Map.of("type", "object", "additionalProperties", true)))));
    private static final Map<String, Map<String, Object>> SAMPLES = Map.of(
            McpParameterDomain.PARAMETERS_APPLY,
                    Map.of(
                            OP,
                            "create",
                            "id",
                            "ParamPendant",
                            "name",
                            "Pendant",
                            "minimumValue",
                            -1,
                            "defaultValue",
                            0,
                            "maximumValue",
                            1),
            McpProductionDomainCatalog.APPLY, Map.of(OP, "create", "kind", "part", "name", "Head"),
            McpParameterDomain.BINDINGS_APPLY,
                    Map.of(
                            OP,
                            "bind",
                            "parameterId",
                            "ParamAngleX",
                            "target",
                            Map.of("type", "art_mesh", "id", "ArtMesh1"),
                            "points",
                            List.of(Map.of("value", 0))),
            McpKeyformWriteDomain.MANAGE,
                    Map.of(
                            "action",
                            "create_points",
                            "objectKind",
                            "warp_deformer",
                            "objectId",
                            "Warp1",
                            "parameterId",
                            "ParamAngleX",
                            "values",
                            List.of(-30, 0, 30)),
            McpBlendShapeDomain.APPLY,
                    Map.of(
                            "kind",
                            "art_mesh",
                            "objectId",
                            "ArtMesh1",
                            "parameterId",
                            "ParamSmile",
                            "keys",
                            List.of(0, 1)),
            McpParameterInterpolationDomain.APPLY,
                    Map.of(
                            "kind",
                            "art_mesh",
                            "objectId",
                            "ArtMesh1",
                            "parameterId",
                            "ParamAngleX",
                            "method",
                            "ELLIPSE",
                            "insertPointCount",
                            2,
                            "angleScale",
                            1.0));
    private static final String GUIDE =
            " For read-only help, send " + McpJsonSupport.stringify(Map.of(OPERATIONS, REQUEST)) + " alone.";

    private McpBatchHelp() {}

    static String hint(final String name) {
        return SAMPLES.containsKey(name) ? GUIDE : "";
    }

    static boolean requested(final String name, final Map<String, Object> arguments) {
        return SAMPLES.containsKey(name) && REQUEST.equals(arguments.get(OPERATIONS));
    }

    static Map<String, Object> advertise(final Map<String, Object> tool) {
        if (!SAMPLES.containsKey(tool.get("name"))) return tool;
        final var input = child(tool, INPUT);
        final var fields = child(input, PROPERTIES);
        final var batch = child(fields, OPERATIONS);
        if (batch.isEmpty()) return tool;
        final var result = new LinkedHashMap<>(tool);
        result.put(DESCRIPTION, tool.get(DESCRIPTION) + GUIDE);
        fields.put(OPERATIONS, advertiseBatchArray(batch));
        input.put(PROPERTIES, Map.copyOf(fields));
        result.put(INPUT, Map.copyOf(input));
        final var output = child(tool, OUTPUT);
        if (output.get(ONE_OF) instanceof List<?> branches) {
            final List<Object> options = new ArrayList<>(branches);
            options.add(RESPONSE);
            output.put(ONE_OF, List.copyOf(options));
            result.put(OUTPUT, Map.copyOf(output));
        }
        return Map.copyOf(result);
    }

    static Map<String, Object> reply(final String name, final Map<String, Object> tool) {
        final var items = child(child(child(child(tool, INPUT), PROPERTIES), OPERATIONS), ITEMS);
        final List<?> variants = items.get(ONE_OF) instanceof List<?> list ? list : List.of(items);
        final List<String> signatures = new ArrayList<>();
        for (Object variant : variants) {
            if (!(variant instanceof Map<?, ?> schema)) continue;
            final var properties = child(schema, PROPERTIES);
            final StringBuilder signature = new StringBuilder();
            for (String selector : SELECTORS) {
                if (child(properties, selector).get(ENUM) instanceof List<?> values) {
                    signature.append(selector).append('=').append(values).append(' ');
                }
            }
            final List<String> required = requiredNames(schema);
            final List<String> optional = optionalSummaries(properties, required);
            signature.append(REQUIRED).append('=').append(required);
            if (!optional.isEmpty()) {
                signature.append(' ').append(OPTIONAL).append('=').append(optional);
            }
            signatures.add(signature.toString());
        }
        return McpDomainSupport.envelope(Map.of(
                OK,
                true,
                HELP,
                Map.of(
                        DESCRIPTION,
                        tool.get(DESCRIPTION),
                        OPERATIONS,
                        signatures,
                        EXAMPLE,
                        Map.of(OPERATIONS, List.of(SAMPLES.get(name))))));
    }

    /** Preserves {@code operations} as an array schema so MCP clients retain item property schemas. */
    private static Map<String, Object> advertiseBatchArray(final Map<String, Object> batch) {
        final var advertised = new LinkedHashMap<>(batch);
        final var items = child(batch, ITEMS);
        if (items.isEmpty()) {
            return Map.copyOf(advertised);
        }
        final List<Map<String, Object>> variants = new ArrayList<>();
        if (items.get(ONE_OF) instanceof List<?> existing) {
            for (Object entry : existing) {
                if (entry instanceof Map<?, ?> map) {
                    variants.add(asStringMap(map));
                }
            }
        } else {
            variants.add(Map.copyOf(items));
        }
        variants.add(HELP_ITEM);
        advertised.put(ITEMS, Map.of(ONE_OF, List.copyOf(variants)));
        return Map.copyOf(advertised);
    }

    private static List<String> requiredNames(final Map<?, ?> schema) {
        if (!(schema.get(REQUIRED) instanceof List<?> raw)) {
            return List.of();
        }
        final List<String> names = new ArrayList<>(raw.size());
        for (Object entry : raw) {
            if (entry instanceof String text) {
                names.add(text);
            }
        }
        return List.copyOf(names);
    }

    private static List<String> optionalSummaries(final Map<String, Object> properties, final List<String> required) {
        final List<String> summaries = new ArrayList<>();
        for (Map.Entry<String, Object> entry : properties.entrySet()) {
            if (required.contains(entry.getKey())) continue;
            summaries.add(summarizeField(entry.getKey(), entry.getValue(), 0));
        }
        return List.copyOf(summaries);
    }

    /** Formats a field name with compact nested object keys so callers see subfields without probing. */
    private static String summarizeField(final String name, final Object rawSchema, final int depth) {
        if (!(rawSchema instanceof Map<?, ?> schema) || depth >= MAX_FIELD_SUMMARY_DEPTH) {
            return name;
        }
        final var nestedProps = child(schema, PROPERTIES);
        if (!nestedProps.isEmpty()) {
            return name + '{' + joinNestedFields(nestedProps, depth + 1) + '}';
        }
        final var itemSchema = child(schema, ITEMS);
        final var itemProps = child(itemSchema, PROPERTIES);
        if (!itemProps.isEmpty()) {
            return name + "[{" + joinNestedFields(itemProps, depth + 1) + "}]";
        }
        return name;
    }

    private static String joinNestedFields(final Map<String, Object> properties, final int depth) {
        final List<String> parts = new ArrayList<>(properties.size());
        for (Map.Entry<String, Object> entry : properties.entrySet()) {
            parts.add(summarizeField(entry.getKey(), entry.getValue(), depth));
        }
        return String.join(", ", parts);
    }

    private static Map<String, Object> asStringMap(final Map<?, ?> raw) {
        final Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, value) -> result.put((String) key, value));
        return Map.copyOf(result);
    }

    private static Map<String, Object> child(final Map<?, ?> parent, final String field) {
        final Map<String, Object> result = new LinkedHashMap<>();
        if (parent.get(field) instanceof Map<?, ?> values)
            values.forEach((key, value) -> result.put((String) key, value));
        return result;
    }
}

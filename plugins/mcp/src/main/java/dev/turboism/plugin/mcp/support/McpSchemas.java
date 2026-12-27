package dev.turboism.plugin.mcp.support;

import java.util.AbstractMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON Schema draft 2020-12 construction DSL shared by every MCP tool and resource definition.
 *
 * <p>The schema fragments are the wire contract advertised to clients, so the shape and the key set
 * of every fragment stay fixed: callers compose them, and no caller rewrites them. Object schemas
 * are closed — {@code required} lists every declared property and {@code additionalProperties} is
 * {@code false} — because the tool input preflight and the output validator both reject unknown
 * members.</p>
 */
public final class McpSchemas {

    private McpSchemas() {}

    /**
     * Closed object schema whose {@code required} list mirrors the declaration order of {@code fields}.
     *
     * @param fields the fields
     * @return the result
     */
    public static Map<String, Object> object(final Map<String, ?> fields) {
        return Map.of(
                "type",
                "object",
                "properties",
                fields,
                "required",
                List.copyOf(fields.keySet()),
                "additionalProperties",
                false);
    }

    /**
     * Closed object schema with an explicit {@code required} subset of {@code properties}.
     *
     * @param properties the properties
     * @param required the required
     * @return the result
     */
    public static Map<String, Object> object(final Map<String, Object> properties, final List<String> required) {
        return linked(
                entry("type", "object"),
                entry("properties", properties),
                entry("required", required),
                entry("additionalProperties", false));
    }

    /**
     * Array schema without item-count bounds.
     *
     * @param items the items
     * @return the result
     */
    public static Map<String, Object> array(final Map<String, Object> items) {
        return Map.of("type", "array", "items", items);
    }

    /**
     * Array schema bounded by {@code minItems} and {@code maxItems}.
     *
     * @param items the items
     * @param minimumItems the minimum items
     * @param maximumItems the maximum items
     * @return the result
     */
    public static Map<String, Object> array(final Object items, final int minimumItems, final int maximumItems) {
        return Map.of("type", "array", "items", items, "minItems", minimumItems, "maxItems", maximumItems);
    }

    /**
     * Array schema bounded by {@code maxItems} only.
     *
     * @param items the items
     * @param maximumItems the maximum items
     * @return the result
     */
    public static Map<String, Object> boundedArray(final Map<String, Object> items, final int maximumItems) {
        return Map.of("type", "array", "items", items, "maxItems", maximumItems);
    }

    /**
     * Array schema that requires at least one item and is bounded by {@code maxItems}.
     *
     * @param items the items
     * @param maximumItems the maximum items
     * @return the result
     */
    public static Map<String, Object> nonEmptyBoundedArray(final Map<String, Object> items, final int maximumItems) {
        return Map.of("type", "array", "minItems", 1, "maxItems", maximumItems, "items", items);
    }

    /**
     * Non-blank string schema bounded by {@code maxLength}.
     *
     * @param maximumLength the maximum length
     * @return the result
     */
    public static Map<String, Object> text(final int maximumLength) {
        return Map.of("type", "string", "minLength", 1, "maxLength", maximumLength);
    }

    /**
     * String schema with an explicit length range.
     *
     * @param minimumLength the minimum length
     * @param maximumLength the maximum length
     * @return the result
     */
    public static Map<String, Object> text(final int minimumLength, final int maximumLength) {
        return Map.of("type", "string", "minLength", minimumLength, "maxLength", maximumLength);
    }

    /**
     * Non-blank string schema for the 4096-character identifier budget.
     *
     * @return the result
     */
    public static Map<String, Object> id() {
        return text(4096);
    }

    /**
     * Non-blank string schema for the 128-character short identifier budget.
     *
     * @return the result
     */
    public static Map<String, Object> shortId() {
        return text(128);
    }

    /**
     * Unbounded string schema.
     *
     * @return the result
     */
    public static Map<String, Object> stringSchema() {
        return Map.of("type", "string");
    }

    /** Non-blank string schema without an upper bound. */
    static Map<String, Object> nonEmptyString() {
        return Map.of("type", "string", "minLength", 1);
    }

    /**
     * String schema that also admits JSON {@code null}.
     *
     * @return the result
     */
    public static Map<String, Object> nullableString() {
        return Map.of("type", List.of("string", "null"));
    }

    /**
     * Non-blank 4096-character string schema that also admits JSON {@code null}.
     *
     * @return the result
     */
    public static Map<String, Object> nullableText() {
        return Map.of("type", List.of("string", "null"), "minLength", 1, "maxLength", 4096);
    }

    /**
     * Boolean schema.
     *
     * @return the result
     */
    public static Map<String, Object> booleanSchema() {
        return Map.of("type", "boolean");
    }

    /**
     * Number schema.
     *
     * @return the result
     */
    public static Map<String, Object> numberSchema() {
        return Map.of("type", "number");
    }

    /**
     * Non-negative integer schema.
     *
     * @return the result
     */
    public static Map<String, Object> nonNegativeInteger() {
        return Map.of("type", "integer", "minimum", 0);
    }

    /**
     * Non-negative integer schema that also admits JSON {@code null}.
     *
     * @return the result
     */
    public static Map<String, Object> nullableNonNegativeInteger() {
        return Map.of("type", List.of("integer", "null"), "minimum", 0);
    }

    /**
     * Non-blank string schema with a description and explicit length range.
     *
     * @param description the description
     * @param minimumLength the minimum length
     * @param maximumLength the maximum length
     * @return the result
     */
    public static Map<String, Object> stringSchema(
            final String description, final int minimumLength, final int maximumLength) {
        return immutableMap(
                entry("type", "string"),
                entry("description", description),
                entry("minLength", minimumLength),
                entry("maxLength", maximumLength));
    }

    /**
     * Unbounded integer schema.
     *
     * @return the result
     */
    public static Map<String, Object> integerSchema() {
        return Map.of("type", "integer");
    }

    /**
     * Integer schema with an explicit description and inclusive range.
     *
     * @param description the description
     * @param minimum the minimum
     * @param maximum the maximum
     * @return the result
     */
    public static Map<String, Object> integerSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", minimum),
                entry("maximum", maximum));
    }

    /**
     * Integer schema with an inclusive range.
     *
     * @param minimum the minimum
     * @param maximum the maximum
     * @return the result
     */
    public static Map<String, Object> integer(final long minimum, final long maximum) {
        return Map.of("type", "integer", "minimum", minimum, "maximum", maximum);
    }

    /**
     * Schema pinning the single JSON value {@code value}.
     *
     * @param value the value
     * @return the result
     */
    public static Map<String, Object> constant(final Object value) {
        return Map.of("const", value);
    }

    /**
     * String schema restricted to {@code values}.
     *
     * @param values the values
     * @return the result
     */
    public static Map<String, Object> enumSchema(final List<String> values) {
        return Map.of("type", "string", "enum", values);
    }

    /**
     * String schema with a description restricted to {@code values}.
     *
     * @param description the description
     * @param values the values
     * @return the result
     */
    public static Map<String, Object> enumSchema(final String description, final List<String> values) {
        return immutableMap(entry("type", "string"), entry("description", description), entry("enum", values));
    }

    /**
     * Schema admitting {@code schema} or JSON {@code null}.
     *
     * @param schema the schema
     * @return the result
     */
    public static Map<String, Object> nullable(final Map<String, Object> schema) {
        return Map.of("oneOf", List.of(schema, Map.of("type", "null")));
    }

    /**
     * Schema admitting exactly one of {@code alternatives}.
     *
     * @param alternatives the alternatives
     * @return the result
     */
    @SafeVarargs
    public static Map<String, Object> oneOf(final Map<String, Object>... alternatives) {
        return Map.of("oneOf", List.of(alternatives));
    }

    /**
     * Handles authoring state.
     *
     * @return the result
     */
    public static Map<String, Object> authoringState() {
        return object(
                properties(
                        entry("documentId", stringSchema()),
                        entry("modelId", stringSchema()),
                        entry("revision", nonNegativeInteger()),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("historyDocumentBinding", stringSchema()),
                        entry("historyManagerBinding", stringSchema())),
                List.of("documentId", "modelId"));
    }

    /**
     * Strict six-key Wave 1 authoring state schema requiring document, model, history generation/revision,
     * and both history binding identifiers.
     */
    static Map<String, Object> strictWave1AuthoringState() {
        return object(
                linked(
                        entry("documentId", text(256)),
                        entry("modelId", text(256)),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("historyDocumentBinding", text(256)),
                        entry("historyManagerBinding", text(256))),
                List.of(
                        "documentId",
                        "modelId",
                        "historyGeneration",
                        "historyRevision",
                        "historyDocumentBinding",
                        "historyManagerBinding"));
    }

    /**
     * Four-required plus two-optional-binding Wave 1 authoring state schema requiring document, model,
     * and history generation/revision while admitting optional history binding identifiers.
     */
    static Map<String, Object> optionalBindingWave1AuthoringState() {
        return object(
                linked(
                        entry("documentId", text(256)),
                        entry("modelId", text(256)),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("historyDocumentBinding", text(256)),
                        entry("historyManagerBinding", text(256))),
                List.of("documentId", "modelId", "historyGeneration", "historyRevision"));
    }

    /**
     * Standard Wave 1 read/status output schema with {@code ok}, {@code state}, domain payload, and error fields.
     *
     * @param payloadEntries the payload entries
     * @return the result
     */
    public static Map<String, Object> wave1ReadOutputSchema(final List<Map.Entry<String, Object>> payloadEntries) {
        final LinkedHashMap<String, Object> properties = new LinkedHashMap<>();
        properties.put("ok", booleanSchema());
        properties.put("state", strictWave1AuthoringState());
        for (final Map.Entry<String, Object> entry : payloadEntries) {
            properties.put(entry.getKey(), entry.getValue());
        }
        properties.putIfAbsent("error", stringSchema());
        properties.putIfAbsent("message", stringSchema());
        return object(properties, List.of("ok"));
    }

    /**
     * Standard Wave 1 apply output schema with {@code ok}, {@code operation}, identifiers, {@code undoEnvelope}, {@code state}, payload, and error fields.
     *
     * @param operations the operations
     * @param identifierEntries the identifier entries
     * @param payloadEntries the payload entries
     * @return the result
     */
    public static Map<String, Object> wave1ApplyOutputSchema(
            final List<String> operations,
            final List<Map.Entry<String, Object>> identifierEntries,
            final List<Map.Entry<String, Object>> payloadEntries) {
        final LinkedHashMap<String, Object> properties = new LinkedHashMap<>();
        properties.put("ok", booleanSchema());
        properties.put("operation", enumSchema(operations));
        for (final Map.Entry<String, Object> entry : identifierEntries) {
            properties.put(entry.getKey(), entry.getValue());
        }
        properties.put("undoEnvelope", stringSchema());
        properties.put("state", strictWave1AuthoringState());
        for (final Map.Entry<String, Object> entry : payloadEntries) {
            properties.put(entry.getKey(), entry.getValue());
        }
        properties.put("readbackUnavailable", booleanSchema());
        properties.putIfAbsent("error", stringSchema());
        properties.putIfAbsent("message", stringSchema());
        return object(properties, List.of("ok"));
    }

    /**
     * Standard Wave 1 binding-list read output schema containing {@code bindingCount} and {@code bindings}.
     *
     * @param bindingSchema the binding schema
     * @return the result
     */
    public static Map<String, Object> wave1BindingReadOutputSchema(final Map<String, Object> bindingSchema) {
        return wave1ReadOutputSchema(
                List.of(entry("bindingCount", nonNegativeInteger()), entry("bindings", array(bindingSchema))));
    }

    /**
     * Standard Wave 1 binding-list apply output schema containing domain identifiers, {@code bindingCount}, and {@code bindings}.
     *
     * @param operations the operations
     * @param identifierEntries the identifier entries
     * @param bindingSchema the binding schema
     * @return the result
     */
    public static Map<String, Object> wave1BindingApplyOutputSchema(
            final List<String> operations,
            final List<Map.Entry<String, Object>> identifierEntries,
            final Map<String, Object> bindingSchema) {
        return wave1ApplyOutputSchema(
                operations,
                identifierEntries,
                List.of(entry("bindingCount", nonNegativeInteger()), entry("bindings", array(bindingSchema))));
    }

    /**
     * Standard read-only MCP tool definition map with fixed annotations.
     *
     * @param name the name
     * @param title the title
     * @param description the description
     * @param inputSchema the input schema
     * @param outputSchema the output schema
     * @return the result
     */
    public static Map<String, Object> readToolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> outputSchema) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("outputSchema", outputSchema),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    /**
     * Standard non-destructive write MCP tool definition map with fixed annotations.
     *
     * @param name the name
     * @param title the title
     * @param description the description
     * @param inputSchema the input schema
     * @param outputSchema the output schema
     * @return the result
     */
    public static Map<String, Object> writeToolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> outputSchema) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("outputSchema", outputSchema),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", false,
                                "openWorldHint", false)));
    }

    /**
     * Ordered property map built from {@code entries}.
     *
     * @param entries the entries
     * @return the result
     */
    @SafeVarargs
    public static Map<String, Object> properties(final Map.Entry<String, Object>... entries) {
        return linked(entries);
    }

    /**
     * Ordered map built from {@code entries}; declaration order is the wire order.
     *
     * @param entries the entries
     * @return the result
     */
    @SafeVarargs
    public static LinkedHashMap<String, Object> linked(final Map.Entry<String, Object>... entries) {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : entries) result.put(entry.getKey(), entry.getValue());
        return result;
    }

    /**
     * Ordered, unmodifiable map built from {@code entries}.
     *
     * @param entries the entries
     * @return the result
     */
    @SafeVarargs
    public static Map<String, Object> immutableMap(final Map.Entry<String, Object>... entries) {
        return Collections.unmodifiableMap(linked(entries));
    }

    /**
     * Map entry for {@link #properties} and {@link #linked}.
     *
     * @param key the key
     * @param value the value
     * @return the result
     */
    public static Map.Entry<String, Object> entry(final String key, final Object value) {
        return new AbstractMap.SimpleImmutableEntry<>(key, value);
    }
}

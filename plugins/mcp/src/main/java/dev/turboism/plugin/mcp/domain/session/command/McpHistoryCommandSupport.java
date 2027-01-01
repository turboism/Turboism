package dev.turboism.plugin.mcp.domain.session.command;

import static dev.turboism.plugin.mcp.domain.session.command.McpHistoryCommandDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.DeformerContainmentReport;
import dev.turboism.sdk.cubism.model.DeformerContainmentViolation;
import dev.turboism.sdk.cubism.model.DeformerHierarchyIssue;
import dev.turboism.sdk.cubism.model.DeformerValidationReport;
import dev.turboism.sdk.cubism.model.ParameterMappingIssue;
import dev.turboism.sdk.cubism.model.ParameterMappingReport;
import dev.turboism.sdk.cubism.model.ParameterMappingValidator;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Report projection and argument validation helpers for {@link McpHistoryCommandDomain}. */
public final class McpHistoryCommandSupport {
    private McpHistoryCommandSupport() {}

    static Map<String, Object> deformerValidationReport(final DeformerValidationReport report) {
        return immutableMap(
                entry("valid", report.isValid()),
                entry("checkedDeformerCount", report.checkedDeformerCount()),
                entry("totalIssueCount", report.totalIssueCount()),
                entry("totalOutOfBoundsVertexCount", report.totalOutOfBoundsVertexCount()),
                entry(
                        "containmentReports",
                        report.containmentReports().stream()
                                .map(McpHistoryCommandSupport::deformerContainmentReport)
                                .toList()),
                entry(
                        "hierarchyIssues",
                        report.hierarchyIssues().stream()
                                .map(McpHistoryCommandSupport::deformerHierarchyIssue)
                                .toList()));
    }

    static Map<String, Object> deformerContainmentReport(final DeformerContainmentReport report) {
        return immutableMap(
                entry("parentDeformerId", report.parentDeformerId().value()),
                entry("contained", report.contained()),
                entry("checkedChildCount", report.checkedChildCount()),
                entry("checkedVertexCount", report.checkedVertexCount()),
                entry("outOfBoundsVertexCount", report.outOfBoundsVertexCount()),
                entry(
                        "violations",
                        report.violations().stream()
                                .map(McpHistoryCommandSupport::deformerContainmentViolation)
                                .toList()));
    }

    static Map<String, Object> deformerContainmentViolation(final DeformerContainmentViolation violation) {
        return immutableMap(
                entry("childKind", violation.childKind()),
                entry("childId", violation.childId()),
                entry("vertexIndex", violation.vertexIndex()),
                entry("x", violation.evaluatedPosition().x()),
                entry("y", violation.evaluatedPosition().y()),
                entry("distanceOutside", violation.distanceOutside()));
    }

    static Map<String, Object> deformerHierarchyIssue(final DeformerHierarchyIssue issue) {
        return immutableMap(
                entry("kind", issue.kind().name()),
                entry("deformerId", issue.deformerId().value()),
                entry(
                        "relatedDeformerId",
                        issue.relatedDeformerId().map(id -> id.value()).orElse(null)),
                entry("detail", issue.detail()));
    }

    static Map<String, Object> parameterMappingReport(final ParameterMappingReport report) {
        final int recommendedMax = report.maxRecommendedParameters() > 0
                ? report.maxRecommendedParameters()
                : ParameterMappingValidator.DEFAULT_MAX_PARAMETERS_PER_OBJECT;
        return immutableMap(
                entry("valid", report.isValid()),
                entry("checkedObjectCount", report.checkedObjectCount()),
                entry("maxRecommendedParameters", recommendedMax),
                entry("issueCount", report.issueCount()),
                entry(
                        "issues",
                        report.issues().stream()
                                .map(McpHistoryCommandSupport::parameterMappingIssue)
                                .toList()));
    }

    static Map<String, Object> parameterMappingIssue(final ParameterMappingIssue issue) {
        return immutableMap(
                entry("kind", issue.kind().name()),
                entry("objectKind", issue.objectKind()),
                entry("objectId", issue.objectId()),
                entry(
                        "boundParameterIds",
                        issue.boundParameterIds().stream()
                                .map(ParameterId::value)
                                .toList()),
                entry("detail", issue.detail()));
    }

    static Map<String, Object> toolEnvelope(final McpHistoryCommandDomain.ToolCallResult result) {
        final Map<String, Object> safe = McpJsonSupport.encodable(result.structuredContent());
        final boolean semanticError = result.isError() || Boolean.FALSE.equals(safe.get("ok"));
        return immutableMap(
                entry("content", List.of(immutableMap(entry("type", "text"), entry("text", Json.stringify(safe))))),
                entry("structuredContent", safe),
                entry("isError", semanticError));
    }

    static Map<String, Object> editorCommandSchema() {
        final List<Map<String, Object>> oneOf = new ArrayList<>();
        oneOf.add(McpParameterizedCommandSchemas.objectSchema(
                immutableMap(
                        entry("kind", McpParameterizedCommandSchemas.constantSchema("direct")),
                        entry(
                                "commandId",
                                McpParameterizedCommandSchemas.stringSchema(
                                        "A direct command currently listed by" + " turboism://host/editor-commands.",
                                        1,
                                        MAX_ARGUMENT_STRING_LENGTH))),
                List.of("kind", "commandId")));
        oneOf.addAll(McpParameterizedCommandRegistry.defaultRegistry().oneOfSchemas());
        return immutableMap(entry("type", "object"), entry("oneOf", List.copyOf(oneOf)));
    }

    static Map<String, Object> immutableArguments(final Map<String, Object> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : arguments.entrySet()) {
            if (entry.getKey() == null)
                throw new McpHistoryCommandDomain.InputException("arguments contains a null key");
            result.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Handles required object.
     *
     * @param values values
     * @param key key
     * @return result of required object
     */
    public static Map<String, Object> requiredObject(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        if (!(value instanceof Map<?, ?> raw))
            throw new McpHistoryCommandDomain.InputException(key + " must be an object");
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String name)) {
                throw new McpHistoryCommandDomain.InputException(key + " contains a non-string key");
            }
            result.put(name, entry.getValue());
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Handles required string.
     *
     * @param values values
     * @param key key
     * @return result of required string
     */
    public static String requiredString(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        if (!(value instanceof String text))
            throw new McpHistoryCommandDomain.InputException(key + " must be a string");
        final String normalized = text.strip();
        if (normalized.isEmpty()) throw new McpHistoryCommandDomain.InputException(key + " must not be blank");
        if (normalized.length() > MAX_ARGUMENT_STRING_LENGTH) {
            throw new McpHistoryCommandDomain.InputException(
                    key + " must not exceed " + MAX_ARGUMENT_STRING_LENGTH + " characters");
        }
        return normalized;
    }

    static Optional<String> optionalString(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key)) return Optional.empty();
        return Optional.of(requiredString(values, key));
    }

    /**
     * Handles required boolean.
     *
     * @param values values
     * @param key key
     * @return result of required boolean
     */
    public static boolean requiredBoolean(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        if (!(value instanceof Boolean result))
            throw new McpHistoryCommandDomain.InputException(key + " must be a boolean");
        return result;
    }

    /**
     * Handles required integer.
     *
     * @param values values
     * @param key key
     * @return result of required integer
     */
    public static int requiredInteger(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key)) throw new McpHistoryCommandDomain.InputException(key + " is required");
        return integer(values.get(key), key);
    }

    static int requiredPositiveInteger(final Map<String, Object> values, final String key) {
        final int value = requiredInteger(values, key);
        if (value < 1) throw new McpHistoryCommandDomain.InputException(key + " must be at least 1");
        return value;
    }

    static long requiredNonNegativeLong(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key)) throw new McpHistoryCommandDomain.InputException(key + " is required");
        final Object value = values.get(key);
        try {
            final long result;
            if (value instanceof BigDecimal decimal) {
                result = decimal.longValueExact();
            } else if (value instanceof Byte
                    || value instanceof Short
                    || value instanceof Integer
                    || value instanceof Long) {
                result = ((Number) value).longValue();
            } else {
                throw new McpHistoryCommandDomain.InputException(key + " must be an integer");
            }
            if (result < 0) throw new McpHistoryCommandDomain.InputException(key + " must not be negative");
            return result;
        } catch (ArithmeticException failure) {
            throw new McpHistoryCommandDomain.InputException(key + " must be a 64-bit integer");
        }
    }

    static int integer(final Object value, final String label) {
        try {
            if (value instanceof BigDecimal decimal) return decimal.intValueExact();
            if (value instanceof Byte || value instanceof Short || value instanceof Integer) {
                return ((Number) value).intValue();
            }
            if (value instanceof Long number) return Math.toIntExact(number);
        } catch (ArithmeticException failure) {
            throw new McpHistoryCommandDomain.InputException(label + " must be a 32-bit integer");
        }
        throw new McpHistoryCommandDomain.InputException(label + " must be an integer");
    }

    /**
     * Handles required float.
     *
     * @param values values
     * @param key key
     * @return result of required float
     */
    public static float requiredFloat(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key)) throw new McpHistoryCommandDomain.InputException(key + " is required");
        final Object value = values.get(key);
        if (!(value instanceof Number number))
            throw new McpHistoryCommandDomain.InputException(key + " must be a number");
        final float result = number.floatValue();
        if (!Float.isFinite(result)) throw new McpHistoryCommandDomain.InputException(key + " must be finite");
        return result;
    }

    /**
     * Handles only.
     *
     * @param values values
     * @param allowed allowed
     */
    public static void only(final Map<String, Object> values, final String... allowed) {
        final Set<String> names = Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) throw new McpHistoryCommandDomain.InputException("unknown argument: " + key);
        }
    }

    static String requireText(final String value, final String name) {
        final String result = Objects.requireNonNull(value, name).strip();
        if (result.isEmpty()) throw new IllegalArgumentException(name + " must not be blank");
        return result;
    }
}

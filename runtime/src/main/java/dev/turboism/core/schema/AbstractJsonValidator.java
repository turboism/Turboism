package dev.turboism.core.schema;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reusable helpers for JSON schema validators.
 */
public abstract class AbstractJsonValidator implements JsonSchemaValidator {

    /** Expected value of the root {@code format} field for documents accepted by this validator. */
    protected final String format;

    /** Prefix prepended to every diagnostic error code emitted by this validator. */
    protected final String errorCodePrefix;

    /** Expected integer value of the root {@code schemaVersion} field. */
    protected final int expectedSchemaVersion;

    /** Set of top-level JSON field names permitted on validated root objects. */
    protected final Set<String> allowedTopLevelFields;

    /**
     * Creates a base validator configured with root envelope expectations.
     *
     * @param format expected value of the root {@code format} field
     * @param errorCodePrefix prefix applied to generated validation error codes
     * @param expectedSchemaVersion expected integer value of {@code schemaVersion}
     * @param allowedTopLevelFields additional top-level field names allowed alongside {@code format} and {@code schemaVersion}
     */
    protected AbstractJsonValidator(
            String format, String errorCodePrefix, int expectedSchemaVersion, Set<String> allowedTopLevelFields) {
        this.format = format;
        this.errorCodePrefix = errorCodePrefix;
        this.expectedSchemaVersion = expectedSchemaVersion;
        this.allowedTopLevelFields = new HashSet<>(allowedTopLevelFields);
        this.allowedTopLevelFields.add("format");
        this.allowedTopLevelFields.add("schemaVersion");
    }

    /**
     * Validates that the root node is a JSON object with the expected {@code format},
     * {@code schemaVersion}, and only allowed top-level fields.
     *
     * @param node root JSON node to validate
     * @param source logical source identifier attached to emitted validation errors
     * @return mutable list of root-level validation errors, empty when the envelope is valid
     */
    protected List<SchemaValidationError> validateRoot(JsonNode node, String source) {
        List<SchemaValidationError> errors = new ArrayList<>();
        if (node == null || !node.isObject()) {
            errors.add(error(errorCodePrefix + "_INVALID_JSON", "Expected a JSON object", "", source));
            return errors;
        }
        requireStringField(node, "format", errorCodePrefix + "_MISSING", errors, source);
        requireIntegerField(node, "schemaVersion", errorCodePrefix + "_MISSING", errors, source);

        if (node.has("format")) {
            String actualFormat = node.get("format").asText("");
            if (!format.equals(actualFormat)) {
                errors.add(error(errorCodePrefix + "_BAD_FORMAT", "format must be " + format, "format", source));
            }
        }

        if (node.has("schemaVersion") && !node.get("schemaVersion").isNull()) {
            int actualVersion = node.get("schemaVersion").asInt(-1);
            if (actualVersion != expectedSchemaVersion) {
                errors.add(error(
                        errorCodePrefix + "_BAD_SCHEMA_VERSION",
                        "schemaVersion must be " + expectedSchemaVersion,
                        "schemaVersion",
                        source));
            }
        }

        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            if (!allowedTopLevelFields.contains(entry.getKey())) {
                errors.add(error(
                        errorCodePrefix + "_UNKNOWN_FIELD",
                        "Unknown top-level field: " + entry.getKey(),
                        entry.getKey(),
                        source));
            }
        }

        return errors;
    }

    /**
     * Records an error if {@code field} is absent, null, non-textual, or blank on {@code node}.
     *
     * @param node JSON object node to inspect
     * @param field required field name
     * @param missingCode diagnostic error code to emit when the field is invalid
     * @param errors target error list to append to
     * @param source logical source identifier attached to emitted errors
     */
    protected void requireStringField(
            JsonNode node, String field, String missingCode, List<SchemaValidationError> errors, String source) {
        if (!node.has(field)
                || node.get(field).isNull()
                || !node.get(field).isTextual()
                || node.get(field).asText().isBlank()) {
            errors.add(error(missingCode, "Missing required string field: " + field, field, source));
        }
    }

    /**
     * Records an error if {@code field} is absent, null, or not an integral JSON number on {@code node}.
     *
     * @param node JSON object node to inspect
     * @param field required field name
     * @param missingCode diagnostic error code to emit when the field is invalid
     * @param errors target error list to append to
     * @param source logical source identifier attached to emitted errors
     */
    protected void requireIntegerField(
            JsonNode node, String field, String missingCode, List<SchemaValidationError> errors, String source) {
        if (!node.has(field) || node.get(field).isNull() || !node.get(field).isIntegralNumber()) {
            errors.add(error(missingCode, "Missing required integer field: " + field, field, source));
        }
    }

    /**
     * Records an error if {@code field} is absent, null, or not a JSON array on {@code node}.
     *
     * @param node JSON object node to inspect
     * @param field required field name
     * @param missingCode diagnostic error code to emit when the field is invalid
     * @param errors target error list to append to
     * @param source logical source identifier attached to emitted errors
     */
    protected void requireArrayField(
            JsonNode node, String field, String missingCode, List<SchemaValidationError> errors, String source) {
        if (!node.has(field) || node.get(field).isNull() || !node.get(field).isArray()) {
            errors.add(error(missingCode, "Missing required array field: " + field, field, source));
        }
    }

    /**
     * Records an error if {@code field} is absent, null, or not a JSON object on {@code node}.
     *
     * @param node JSON object node to inspect
     * @param field required field name
     * @param missingCode diagnostic error code to emit when the field is invalid
     * @param errors target error list to append to
     * @param source logical source identifier attached to emitted errors
     */
    protected void requireObjectField(
            JsonNode node, String field, String missingCode, List<SchemaValidationError> errors, String source) {
        if (!node.has(field) || node.get(field).isNull() || !node.get(field).isObject()) {
            errors.add(error(missingCode, "Missing required object field: " + field, field, source));
        }
    }

    /**
     * Returns the textual value of an optional field when present and non-null.
     *
     * @param node JSON object node to inspect
     * @param field optional field name
     * @return textual field value if present and textual, or empty otherwise
     */
    protected Optional<String> optionalText(JsonNode node, String field) {
        if (!node.has(field) || node.get(field).isNull() || !node.get(field).isTextual()) {
            return Optional.empty();
        }
        return Optional.of(node.get(field).asText());
    }

    /**
     * Creates an {@link SchemaValidationError.Severity#ERROR} validation diagnostic.
     *
     * @param code machine-readable diagnostic code
     * @param message human-readable error description
     * @param path JSON field path associated with the error
     * @param source logical source identifier for the validated document
     * @return constructed error-severity diagnostic
     */
    protected SchemaValidationError error(String code, String message, String path, String source) {
        return new SchemaValidationError(code, SchemaValidationError.Severity.ERROR, message, path, source);
    }

    /**
     * Creates a {@link SchemaValidationError.Severity#WARNING} validation diagnostic.
     *
     * @param code machine-readable diagnostic code
     * @param message human-readable warning description
     * @param path JSON field path associated with the warning
     * @param source logical source identifier for the validated document
     * @return constructed warning-severity diagnostic
     */
    protected SchemaValidationError warning(String code, String message, String path, String source) {
        return new SchemaValidationError(code, SchemaValidationError.Severity.WARNING, message, path, source);
    }
}

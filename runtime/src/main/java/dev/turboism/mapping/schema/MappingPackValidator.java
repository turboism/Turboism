package dev.turboism.mapping.schema;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.schema.AbstractJsonValidator;
import dev.turboism.core.schema.SchemaValidationError;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validator for turboism.mapping.pack v1.
 */
public final class MappingPackValidator extends AbstractJsonValidator {

    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "status", "source", "cubismVersion", "entries", "metadata", "provenance", "bytecodeContracts", "x.legacy");
    private static final Set<String> ALLOWED_STATUSES = Set.of("DRAFT", "QUARANTINE", "VERIFIED");
    private static final Set<String> ALLOWED_KINDS = Set.of("class", "constructor", "method", "field", "inherits");
    private static final Set<String> ALLOWED_CONFIDENCES = Set.of("high", "medium", "low", "inferred", "probe");
    private static final Set<String> VERIFIED_CONFIDENCES = Set.of("high", "medium");
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern CONTRACT_REF_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]*");

    /** Creates a new {@code MappingPackValidator} instance. */
    public MappingPackValidator() {
        super("turboism.mapping.pack", "MAPPING_PACK", 1, ALLOWED_FIELDS);
    }

    @Override
    public List<SchemaValidationError> validate(JsonNode node) {
        return validate(node, "");
    }

    @Override
    public List<SchemaValidationError> validate(JsonNode node, String source) {
        List<SchemaValidationError> errors = new ArrayList<>(validateRoot(node, source));
        if (node == null || !node.isObject()) {
            return errors;
        }
        requireStringField(node, "status", "MAPPING_PACK_MISSING", errors, source);
        requireStringField(node, "source", "MAPPING_PACK_MISSING", errors, source);
        requireStringField(node, "cubismVersion", "MAPPING_PACK_MISSING", errors, source);
        requireArrayField(node, "entries", "MAPPING_PACK_MISSING", errors, source);

        boolean verified = false;
        if (node.has("status") && !node.get("status").isNull()) {
            String status = node.get("status").asText("");
            if (!ALLOWED_STATUSES.contains(status)) {
                errors.add(error(
                        "MAPPING_PACK_BAD_STATUS",
                        "status must be DRAFT, QUARANTINE, or VERIFIED: " + status,
                        "status",
                        source));
            } else {
                verified = "VERIFIED".equals(status);
            }
        }

        if (verified) {
            validateVerifiedProvenance(node, errors, source);
            validateBytecodeContracts(node, true, errors, source);
        } else if (node.has("bytecodeContracts")
                && !node.get("bytecodeContracts").isNull()) {
            validateBytecodeContracts(node, false, errors, source);
        }

        if (node.has("entries") && node.get("entries").isArray()) {
            if (node.get("entries").size() == 0) {
                errors.add(error(
                        "MAPPING_PACK_EMPTY_ENTRIES", "entries must contain at least one element", "entries", source));
            }
            for (int i = 0; i < node.get("entries").size(); i++) {
                validateEntry(node.get("entries").get(i), i, verified, errors, source);
            }
        }

        return errors;
    }

    private void validateVerifiedProvenance(JsonNode node, List<SchemaValidationError> errors, String source) {
        if (!node.has("provenance")
                || node.get("provenance").isNull()
                || !node.get("provenance").isObject()) {
            errors.add(error(
                    "MAPPING_PACK_VERIFIED_MISSING_PROVENANCE",
                    "VERIFIED mapping packs require a provenance object",
                    "provenance",
                    source));
            return;
        }
        JsonNode provenance = node.get("provenance");
        if (!hasNonBlankText(provenance, "verifiedBy")) {
            errors.add(error(
                    "MAPPING_PACK_VERIFIED_BAD_PROVENANCE",
                    "provenance.verifiedBy must be a non-blank string",
                    "provenance.verifiedBy",
                    source));
        }
        if (!hasNonBlankText(provenance, "verifiedAt")) {
            errors.add(error(
                    "MAPPING_PACK_VERIFIED_BAD_PROVENANCE",
                    "provenance.verifiedAt must be an ISO-8601 timestamp",
                    "provenance.verifiedAt",
                    source));
        } else {
            try {
                Instant.parse(provenance.get("verifiedAt").asText());
            } catch (DateTimeParseException invalidTimestamp) {
                errors.add(error(
                        "MAPPING_PACK_VERIFIED_BAD_PROVENANCE",
                        "provenance.verifiedAt must be a valid ISO-8601 instant",
                        "provenance.verifiedAt",
                        source));
            }
        }
        if (!hasNonBlankText(provenance, "artifactSha256")
                || !SHA256_HEX
                        .matcher(provenance.get("artifactSha256").asText())
                        .matches()) {
            errors.add(error(
                    "MAPPING_PACK_VERIFIED_BAD_PROVENANCE",
                    "provenance.artifactSha256 must be a 64-character lowercase hex SHA-256 digest",
                    "provenance.artifactSha256",
                    source));
        }
    }

    private void validateBytecodeContracts(
            JsonNode node, boolean required, List<SchemaValidationError> errors, String source) {
        if (!node.has("bytecodeContracts") || node.get("bytecodeContracts").isNull()) {
            if (required) {
                errors.add(error(
                        "MAPPING_PACK_VERIFIED_MISSING_CONTRACTS",
                        "VERIFIED mapping packs require a non-empty bytecodeContracts array",
                        "bytecodeContracts",
                        source));
            }
            return;
        }
        JsonNode contracts = node.get("bytecodeContracts");
        if (!contracts.isArray() || (required && contracts.isEmpty())) {
            errors.add(error(
                    "MAPPING_PACK_VERIFIED_BAD_CONTRACT_REF",
                    "bytecodeContracts must be a non-empty array of contract ids",
                    "bytecodeContracts",
                    source));
            return;
        }
        for (int i = 0; i < contracts.size(); i++) {
            JsonNode ref = contracts.get(i);
            if (!ref.isTextual() || !CONTRACT_REF_PATTERN.matcher(ref.asText()).matches()) {
                errors.add(error(
                        "MAPPING_PACK_VERIFIED_BAD_CONTRACT_REF",
                        "bytecodeContracts[" + i + "] must match [a-z0-9][a-z0-9._-]*",
                        "bytecodeContracts[" + i + "]",
                        source));
            }
        }
    }

    private void validateEntry(
            JsonNode e, int index, boolean verifiedPack, List<SchemaValidationError> errors, String source) {
        if (!e.isObject()) {
            errors.add(error(
                    "MAPPING_PACK_ENTRY_INVALID", "Entry must be a JSON object", "entries[" + index + "]", source));
            return;
        }
        if (!e.has("kind") || e.get("kind").isNull() || !e.get("kind").isTextual()) {
            errors.add(error(
                    "MAPPING_PACK_ENTRY_MISSING_KIND", "Entry kind is missing", "entries[" + index + "].kind", source));
            return;
        }
        if (!ALLOWED_KINDS.contains(e.get("kind").asText(""))) {
            errors.add(error(
                    "MAPPING_PACK_ENTRY_BAD_KIND",
                    "Entry kind must be class, constructor, method, field, or inherits",
                    "entries[" + index + "].kind",
                    source));
        }
        if (!e.has("runtime")
                || e.get("runtime").isNull()
                || !e.get("runtime").isTextual()
                || e.get("runtime").asText().isBlank()) {
            errors.add(error(
                    "MAPPING_PACK_ENTRY_MISSING_RUNTIME",
                    "Entry runtime is missing",
                    "entries[" + index + "].runtime",
                    source));
        }
        if (e.has("confidence") && !e.get("confidence").isNull()) {
            String confidence = e.get("confidence").asText("");
            if (!ALLOWED_CONFIDENCES.contains(confidence)) {
                errors.add(error(
                        "MAPPING_PACK_ENTRY_BAD_CONFIDENCE",
                        "Entry confidence is invalid",
                        "entries[" + index + "].confidence",
                        source));
            } else if (verifiedPack && !VERIFIED_CONFIDENCES.contains(confidence)) {
                errors.add(error(
                        "MAPPING_PACK_VERIFIED_ENTRY_LOW_CONFIDENCE",
                        "VERIFIED mapping pack entries must have high or medium confidence: " + confidence,
                        "entries[" + index + "].confidence",
                        source));
            }
        }
        if (verifiedPack && e.has("status") && !e.get("status").isNull()) {
            String entryStatus = e.get("status").asText("");
            if (!"VERIFIED".equals(entryStatus)) {
                errors.add(error(
                        "MAPPING_PACK_VERIFIED_ENTRY_BAD_STATUS",
                        "VERIFIED mapping pack entry status must be VERIFIED: " + entryStatus,
                        "entries[" + index + "].status",
                        source));
            }
        }
    }

    private static boolean hasNonBlankText(JsonNode node, String field) {
        return node.has(field)
                && !node.get(field).isNull()
                && node.get(field).isTextual()
                && !node.get(field).asText().isBlank();
    }
}

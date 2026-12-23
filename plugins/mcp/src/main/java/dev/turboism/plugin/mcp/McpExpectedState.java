package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.entry;
import static dev.turboism.plugin.mcp.McpSchemas.linked;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shared compare-and-swap {@code expectedState} validation and {@code postState} capture for
 * typed MCP domains.
 */
final class McpExpectedState {

    private static final int MAX_ID_LENGTH = 256;

    private McpExpectedState() {}

    record Snapshot(String documentId, String modelId, long historyGeneration, long historyRevision) {
        Map<String, Object> toMap() {
            return linked(
                    entry("documentId", documentId),
                    entry("modelId", modelId),
                    entry("historyGeneration", historyGeneration),
                    entry("historyRevision", historyRevision));
        }
    }

    static final class ValidationException extends RuntimeException {
        private final String code;

        ValidationException(final String code, final String message) {
            super(message);
            this.code = Objects.requireNonNull(code, "code");
        }

        String code() {
            return code;
        }
    }

    static Snapshot capture(final CubismFacade cubism) {
        Objects.requireNonNull(cubism, "cubism");
        final DocumentSnapshot document = cubism.activeDocument()
                .orElseThrow(() -> new ValidationException("NO_ACTIVE_DOCUMENT", "No active Cubism document"));
        if (!document.isModelDocument()) {
            throw new ValidationException("NO_ACTIVE_MODEL", "Active document is not a MODEL document");
        }
        final ModelSnapshot model = document.model()
                .orElseThrow(() -> new ValidationException(
                        "NO_ACTIVE_MODEL", "Active document does not expose a model snapshot"));
        final HistorySnapshot history;
        try {
            history = Objects.requireNonNull(cubism.history().snapshot(), "history snapshot");
        } catch (RuntimeException failure) {
            throw new ValidationException("HISTORY_UNAVAILABLE", "Could not read native Undo history snapshot");
        }
        if (history.availability() != HistorySnapshot.Availability.AVAILABLE) {
            throw new ValidationException("HISTORY_UNAVAILABLE", "Native Undo history is unavailable");
        }
        return new Snapshot(document.documentId(), model.modelId(), history.generation(), history.revision());
    }

    static Snapshot parseRequired(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new ValidationException("INVALID_ARGUMENT", "expectedState must be an object");
        }
        final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new ValidationException("INVALID_ARGUMENT", "expectedState contains a non-string key");
            }
            values.put(key, entry.getValue());
        }
        for (String key : values.keySet()) {
            if (!List.of("documentId", "modelId", "historyGeneration", "historyRevision")
                    .contains(key)) {
                throw new ValidationException("INVALID_ARGUMENT", "unknown expectedState field: " + key);
            }
        }
        final String documentId = requireId(values.get("documentId"), "documentId");
        final String modelId = requireId(values.get("modelId"), "modelId");
        final long generation = requireNonNegativeLong(values.get("historyGeneration"), "historyGeneration");
        final long revision = requireNonNegativeLong(values.get("historyRevision"), "historyRevision");
        return new Snapshot(documentId, modelId, generation, revision);
    }

    static Snapshot verify(final CubismFacade cubism, final Object rawExpectedState) {
        final Snapshot expected = parseRequired(rawExpectedState);
        final Snapshot actual = capture(cubism);
        if (!actual.documentId().equals(expected.documentId())
                || !actual.modelId().equals(expected.modelId())) {
            throw new ValidationException("STALE_STATE", "Expected state targets a different document or model");
        }
        if (actual.historyGeneration() != expected.historyGeneration()
                || actual.historyRevision() != expected.historyRevision()) {
            throw new ValidationException("STALE_STATE", "Expected state generation/revision no longer matches");
        }
        return actual;
    }

    static Map<String, Object> schema() {
        return linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry(
                                        "documentId",
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", MAX_ID_LENGTH))),
                                entry(
                                        "modelId",
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", MAX_ID_LENGTH))),
                                entry("historyGeneration", linked(entry("type", "integer"), entry("minimum", 0))),
                                entry("historyRevision", linked(entry("type", "integer"), entry("minimum", 0))))),
                entry("required", List.of("documentId", "modelId", "historyGeneration", "historyRevision")),
                entry("additionalProperties", false));
    }

    private static String requireId(final Object raw, final String field) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new ValidationException("INVALID_ARGUMENT", "expectedState." + field + " must be a non-blank string");
        }
        if (text.length() > MAX_ID_LENGTH) {
            throw new ValidationException(
                    "INVALID_ARGUMENT", "expectedState." + field + " exceeds " + MAX_ID_LENGTH + " characters");
        }
        return text;
    }

    private static long requireNonNegativeLong(final Object raw, final String field) {
        if (!(raw instanceof Number number)) {
            throw new ValidationException("INVALID_ARGUMENT", "expectedState." + field + " must be an integer");
        }
        try {
            final long value = new BigDecimal(number.toString()).longValueExact();
            if (value < 0) {
                throw new ValidationException(
                        "INVALID_ARGUMENT", "expectedState." + field + " must not be negative");
            }
            return value;
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new ValidationException(
                    "INVALID_ARGUMENT", "expectedState." + field + " must be an exact nonnegative 64-bit integer");
        }
    }
}

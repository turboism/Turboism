package dev.turboism.plugin.mcp.support;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Shared compare-and-swap {@code expectedState} validation and {@code postState} capture for
 * typed MCP domains.
 */
public final class McpExpectedState {

    private static final int MAX_ID_LENGTH = 256;
    private static final Set<String> WAVE1_STATE_KEYS = Set.of(
            "documentId",
            "modelId",
            "historyGeneration",
            "historyRevision",
            "historyDocumentBinding",
            "historyManagerBinding");
    private static final List<String> WAVE1_CORE_KEYS =
            List.of("documentId", "modelId", "historyGeneration", "historyRevision");

    private McpExpectedState() {}

    /** Cross-package type {@code Snapshot}. */
    public record Snapshot(String documentId, String modelId, long historyGeneration, long historyRevision) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            return linked(
                    entry("documentId", documentId),
                    entry("modelId", modelId),
                    entry("historyGeneration", historyGeneration),
                    entry("historyRevision", historyRevision));
        }
    }

    /** Cross-package type {@code ValidationException}. */
    public static final class ValidationException extends RuntimeException {
        /** Machine-readable validation error code. */
        private final String code;

        /**
         * Creates a new {@code ValidationException} instance.
         *
         * @param code the code
         * @param message the message
         */
        public ValidationException(final String code, final String message) {
            super(message);
            this.code = Objects.requireNonNull(code, "code");
        }

        /**
         * Handles code.
         *
         * @return the result
         */
        public String code() {
            return code;
        }
    }

    /**
     * Handles capture.
     *
     * @param cubism the cubism
     * @return the result
     */
    public static Snapshot capture(final CubismFacade cubism) {
        Objects.requireNonNull(cubism, "cubism");
        final DocumentSnapshot document = cubism.activeDocument()
                .orElseThrow(() -> new ValidationException("NO_ACTIVE_DOCUMENT", "No active Cubism document"));
        if (!document.isModelDocument()) {
            throw new ValidationException("NO_ACTIVE_MODEL", "Active document is not a MODEL document");
        }
        final ModelSnapshot model = document.model()
                .orElseThrow(() ->
                        new ValidationException("NO_ACTIVE_MODEL", "Active document does not expose a model snapshot"));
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

    /**
     * Handles capture optional.
     *
     * @param cubism the cubism
     * @return the result
     */
    public static Snapshot captureOptional(final CubismFacade cubism) {
        try {
            return capture(cubism);
        } catch (ValidationException unavailable) {
            return null;
        }
    }

    /**
     * Handles from binding.
     *
     * @param binding the binding
     * @return the result
     */
    public static Snapshot fromBinding(final Map<String, Object> binding) {
        Objects.requireNonNull(binding, "binding");
        final String documentId = requireId(binding.get("documentId"), "documentId");
        final String modelId = requireId(binding.get("modelId"), "modelId");
        final long generation = requireNonNegativeLong(binding.get("historyGeneration"), "historyGeneration");
        final long revision = requireNonNegativeLong(binding.get("historyRevision"), "historyRevision");
        return new Snapshot(documentId, modelId, generation, revision);
    }

    /**
     * Handles parse required.
     *
     * @param raw the raw
     * @return the result
     */
    public static Snapshot parseRequired(final Object raw) {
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

    /**
     * Handles verify.
     *
     * @param cubism the cubism
     * @param rawExpectedState the raw expected state
     * @return the result
     */
    public static Snapshot verify(final CubismFacade cubism, final Object rawExpectedState) {
        return verify(cubism, parseRequired(rawExpectedState), null);
    }

    /**
     * Handles verify.
     *
     * @param cubism the cubism
     * @param expected the expected
     * @param staleHint the stale hint
     * @return the result
     */
    public static Snapshot verify(final CubismFacade cubism, final Snapshot expected, final String staleHint) {
        Objects.requireNonNull(expected, "expected");
        final Snapshot actual = capture(cubism);
        return verifyActual(actual, expected, staleHint);
    }

    /**
     * Handles verify binding.
     *
     * @param binding the binding
     * @param expected the expected
     * @param staleHint the stale hint
     * @return the result
     */
    public static Snapshot verifyBinding(
            final Map<String, Object> binding, final Snapshot expected, final String staleHint) {
        Objects.requireNonNull(expected, "expected");
        final Snapshot actual = fromBinding(binding);
        return verifyActual(actual, expected, staleHint);
    }

    private static Snapshot verifyActual(final Snapshot actual, final Snapshot expected, final String staleHint) {
        final String suffix = staleHint == null || staleHint.isBlank() ? "" : " " + staleHint;
        if (!actual.documentId().equals(expected.documentId())
                || !actual.modelId().equals(expected.modelId())) {
            throw new ValidationException(
                    "STALE_STATE", "Expected state targets a different document or model." + suffix);
        }
        if (actual.historyGeneration() != expected.historyGeneration()
                || actual.historyRevision() != expected.historyRevision()) {
            throw new ValidationException(
                    "STALE_STATE", "Expected state generation/revision no longer matches." + suffix);
        }
        return actual;
    }

    /**
     * Handles schema.
     *
     * @return the result
     */
    public static Map<String, Object> schema() {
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

    /**
     * Parses a strict six-key Wave 1 {@code expectedState} object requiring both history binding IDs.
     *
     * @param raw the raw
     * @return the result
     */
    public static Map<String, Object> parseStrictWave1State(final Object raw) {
        final Map<String, Object> map = McpDomainSupport.requireObject(raw, "expectedState", WAVE1_STATE_KEYS);
        final Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("documentId", McpDomainSupport.requiredText(map, "documentId"));
        parsed.put("modelId", McpDomainSupport.requiredText(map, "modelId"));
        parsed.put("historyGeneration", McpDomainSupport.requiredLong(map, "historyGeneration"));
        parsed.put("historyRevision", McpDomainSupport.requiredLong(map, "historyRevision"));
        parsed.put("historyDocumentBinding", McpDomainSupport.requiredText(map, "historyDocumentBinding"));
        parsed.put("historyManagerBinding", McpDomainSupport.requiredText(map, "historyManagerBinding"));
        return parsed;
    }

    /**
     * Matches a strict six-key Wave 1 {@code expectedState} against the active binding map.
     *
     * @param expected the expected
     * @param actual the actual
     * @return the result
     */
    public static boolean matchesStrictWave1State(
            final Map<String, Object> expected, final Map<String, Object> actual) {
        if (!Objects.equals(expected.get("documentId"), actual.get("documentId"))
                || !Objects.equals(expected.get("modelId"), actual.get("modelId"))
                || !Objects.equals(expected.get("historyDocumentBinding"), actual.get("historyDocumentBinding"))
                || !Objects.equals(expected.get("historyManagerBinding"), actual.get("historyManagerBinding"))) {
            return false;
        }
        return longEquals(expected.get("historyGeneration"), actual.get("historyGeneration"))
                && longEquals(expected.get("historyRevision"), actual.get("historyRevision"));
    }

    /**
     * Schema for the strict six-key Wave 1 authoring state contract.
     *
     * @return the result
     */
    public static Map<String, Object> strictWave1Schema() {
        return McpSchemas.strictWave1AuthoringState();
    }

    /**
     * Parses a four-required plus two-optional-binding Wave 1 {@code expectedState} object used by
     * MotionSync and EffectParameterGroups.
     * @param raw the raw
     * @return the result
     */
    public static Map<String, Object> parseOptionalBindingWave1State(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("expectedState must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !WAVE1_STATE_KEYS.contains(key)) {
                throw new IllegalArgumentException("Unknown key in expectedState: " + entry.getKey());
            }
            result.put(key, entry.getValue());
        }
        if (!result.keySet().containsAll(WAVE1_CORE_KEYS)) {
            throw new IllegalArgumentException(
                    "expectedState must include documentId, modelId, historyGeneration, and historyRevision");
        }
        return result;
    }

    /**
     * Matches a four-required plus two-optional-binding Wave 1 {@code expectedState} against the active binding.
     *
     * @param expected the expected
     * @param actual the actual
     * @return the result
     */
    public static boolean matchesOptionalBindingWave1State(
            final Map<String, Object> expected, final Map<String, Object> actual) {
        if (!Objects.equals(expected.get("documentId"), actual.get("documentId"))
                || !Objects.equals(expected.get("modelId"), actual.get("modelId"))) {
            return false;
        }
        if (!longEquals(expected.get("historyGeneration"), actual.get("historyGeneration"))
                || !longEquals(expected.get("historyRevision"), actual.get("historyRevision"))) {
            return false;
        }
        if (expected.containsKey("historyDocumentBinding")
                && !Objects.equals(expected.get("historyDocumentBinding"), actual.get("historyDocumentBinding"))) {
            return false;
        }
        if (expected.containsKey("historyManagerBinding")
                && !Objects.equals(expected.get("historyManagerBinding"), actual.get("historyManagerBinding"))) {
            return false;
        }
        return true;
    }

    /**
     * Schema for the four-required plus two-optional-binding Wave 1 authoring state contract.
     *
     * @return the result
     */
    public static Map<String, Object> optionalBindingWave1Schema() {
        return McpSchemas.optionalBindingWave1AuthoringState();
    }

    private static boolean longEquals(final Object left, final Object right) {
        return left instanceof Number l && right instanceof Number r && l.longValue() == r.longValue();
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
                throw new ValidationException("INVALID_ARGUMENT", "expectedState." + field + " must not be negative");
            }
            return value;
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new ValidationException(
                    "INVALID_ARGUMENT", "expectedState." + field + " must be an exact nonnegative 64-bit integer");
        }
    }
}

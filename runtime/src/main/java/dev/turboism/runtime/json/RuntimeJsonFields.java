package dev.turboism.runtime.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Shared JSON field extractors for both parsed {@link Map} objects and Jackson {@link JsonNode}
 * trees inside {@code :runtime}.
 *
 * <p>Callers supply an exception factory so each parser preserves its own checked or unchecked
 * failure type ({@link IllegalStateException}, {@link IllegalArgumentException},
 * {@link java.io.IOException}, or domain verification exceptions) and diagnostic context while
 * sharing the underlying type, nullness, and bounds checks.</p>
 *
 * <p>Deliberately free of {@code dev.turboism} and Swing/AWT imports so it stays at the bottom of
 * the {@code :runtime} layering alongside {@link RuntimeJson}.</p>
 */
public final class RuntimeJsonFields {

    /**
     * Constructs a caller-specific exception from a diagnostic message.
     *
     * @param <E> the exception type thrown by the caller
     */
    @FunctionalInterface
    public interface MessageExceptionFactory<E extends Exception> {
        /**
         * Creates an exception carrying {@code message}.
         *
         * @param message diagnostic message
         * @return the constructed exception
         */
        E create(String message);
    }

    /**
     * Constructs a caller-specific exception from a diagnostic message and underlying cause.
     *
     * @param <E> the exception type thrown by the caller
     */
    @FunctionalInterface
    public interface CauseExceptionFactory<E extends Exception> {
        /**
         * Creates an exception carrying {@code message} and {@code cause}.
         *
         * @param message diagnostic message
         * @param cause underlying parse or validation failure
         * @return the constructed exception
         */
        E create(String message, Throwable cause);
    }

    private RuntimeJsonFields() {}

    // -------------------------------------------------------------------------
    // Map<String, Object> field extractors
    // -------------------------------------------------------------------------

    /**
     * Extracts a required string field from {@code obj} (empty strings allowed if present).
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the string value
     * @throws E if the field is absent, {@code null}, or not a string
     */
    public static <E extends Exception> String requireString(
            final Map<String, Object> obj, final String key, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        final String value = optionalString(obj, key, onError);
        if (value == null) {
            throw onError.create("missing required string '" + key + "'");
        }
        return value;
    }

    /**
     * Extracts an optional string field from {@code obj}, returning {@code null} when absent or
     * {@code null}.
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the string value, or {@code null}
     * @throws E if the field is present and non-{@code null} but not a string
     */
    public static <E extends Exception> String optionalString(
            final Map<String, Object> obj, final String key, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        final Object value = obj.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        throw onError.create("expected string for '" + key + "'");
    }

    /**
     * Extracts a required non-blank string field from {@code obj}.
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the non-blank string value
     * @throws E if the field is absent, {@code null}, not a string, or blank
     */
    public static <E extends Exception> String requireNonBlankString(
            final Map<String, Object> obj, final String key, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        if (!obj.containsKey(key) || obj.get(key) == null) {
            throw onError.create("missing required string field '" + key + "'");
        }
        return asNonBlankString(obj.get(key), key, onError);
    }

    /**
     * Extracts an optional non-blank string field from {@code obj}, returning {@code null} when
     * absent or {@code null}.
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the non-blank string value, or {@code null}
     * @throws E if the field is present and non-{@code null} but not a non-blank string
     */
    public static <E extends Exception> String optionalNonBlankString(
            final Map<String, Object> obj, final String key, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        if (!obj.containsKey(key) || obj.get(key) == null) {
            return null;
        }
        return asNonBlankString(obj.get(key), key, onError);
    }

    /**
     * Extracts a required 32-bit integer field from {@code obj}.
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the integer value
     * @throws E if the field is absent, {@code null}, or not an exact 32-bit integer
     */
    public static <E extends Exception> int requireInt(
            final Map<String, Object> obj, final String key, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        final Object value = obj.get(key);
        if (value instanceof Integer i) {
            return i;
        }
        if (value instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
            return l.intValue();
        }
        throw onError.create("missing or non-integer '" + key + "'");
    }

    /**
     * Extracts a required non-negative 32-bit integer field from {@code obj}.
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the non-negative integer value
     * @throws E if the field is absent, {@code null}, or not a non-negative 32-bit integer
     */
    public static <E extends Exception> int requireNonNegativeInt(
            final Map<String, Object> obj, final String key, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        if (!obj.containsKey(key) || obj.get(key) == null) {
            throw onError.create("missing required integer field '" + key + "'");
        }
        final Object value = obj.get(key);
        if (value instanceof Integer i && i >= 0) {
            return i;
        }
        if (value instanceof Long l && l >= 0L && l <= Integer.MAX_VALUE) {
            return l.intValue();
        }
        throw onError.create("expected non-negative integer at " + key);
    }

    /**
     * Extracts an optional boolean field from {@code obj}, returning {@code fallback} when absent
     * or {@code null}.
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param fallback default value when absent or {@code null}
     * @param onError exception factory
     * @param <E> exception type
     * @return the boolean value or {@code fallback}
     * @throws E if the field is present and non-{@code null} but not a boolean
     */
    public static <E extends Exception> boolean optionalBoolean(
            final Map<String, Object> obj,
            final String key,
            final boolean fallback,
            final MessageExceptionFactory<E> onError)
            throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        final Object value = obj.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        throw onError.create("expected boolean for '" + key + "'");
    }

    /**
     * Extracts a required nested JSON object field from {@code obj}.
     *
     * @param obj parsed JSON object map
     * @param key field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the nested map
     * @throws E if the field is absent, {@code null}, or not a {@link Map}
     */
    public static <E extends Exception> Map<String, Object> requireObject(
            final Map<String, Object> obj, final String key, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(obj, "obj");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onError, "onError");
        if (!obj.containsKey(key) || obj.get(key) == null) {
            throw onError.create("missing required object field '" + key + "'");
        }
        final Object value = obj.get(key);
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> typed = new LinkedHashMap<>(map.size());
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String entryKey)) {
                    throw onError.create("expected JSON object at " + key);
                }
                typed.put(entryKey, entry.getValue());
            }
            return typed;
        }
        throw onError.create("expected JSON object at " + key);
    }

    private static <E extends Exception> String asNonBlankString(
            final Object value, final String key, final MessageExceptionFactory<E> onError) throws E {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw onError.create("expected non-blank string at " + key);
    }

    // -------------------------------------------------------------------------
    // Jackson JsonNode / ObjectNode field extractors
    // -------------------------------------------------------------------------

    /**
     * Extracts a required textual field from {@code node}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the text value
     * @throws E if the field is absent or not textual
     */
    public static <E extends Exception> String requireString(
            final JsonNode node, final String field, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw onError.create("missing required text field: " + field);
        }
        return value.textValue();
    }

    /**
     * Extracts a required non-blank textual field from {@code node} without trimming.
     *
     * @param node parent JSON node
     * @param field field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the non-blank text value
     * @throws E if the field is absent, non-textual, or blank
     */
    public static <E extends Exception> String requireNonBlankText(
            final JsonNode node, final String field, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final String text = node.path(field).asText("");
        if (text.isBlank()) {
            throw onError.create("Missing or blank field '" + field + "'");
        }
        return text;
    }

    /**
     * Extracts a required trimmed non-blank string bounded to {@code 1..maxLength} UTF-16
     * characters.
     *
     * @param node parent JSON node
     * @param field field name
     * @param maxLength maximum trimmed length
     * @param onError exception factory
     * @param <E> exception type
     * @return the trimmed non-blank text
     * @throws E if the field is absent, non-textual, blank, or longer than {@code maxLength}
     */
    public static <E extends Exception> String requireTrimmedText(
            final JsonNode node, final String field, final int maxLength, final MessageExceptionFactory<E> onError)
            throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw onError.create("Missing string field: " + field);
        }
        final String text = value.textValue().trim();
        if (text.isEmpty() || text.length() > maxLength) {
            throw onError.create(field + " must contain 1-" + maxLength + " characters");
        }
        return text;
    }

    /**
     * Extracts a required textual field whose Unicode code-point count falls within
     * {@code [minCodePoints, maxCodePoints]}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param minCodePoints minimum allowed code-point count
     * @param maxCodePoints maximum allowed code-point count
     * @param onError exception factory
     * @param <E> exception type
     * @return the text value
     * @throws E if the field is absent, non-textual, or outside the code-point bounds
     */
    public static <E extends Exception> String requireCodePointBoundedString(
            final JsonNode node,
            final String field,
            final int minCodePoints,
            final int maxCodePoints,
            final MessageExceptionFactory<E> onError)
            throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw onError.create(field + " must be a string");
        }
        final String text = value.textValue();
        final int length = text.codePointCount(0, text.length());
        if (length < minCodePoints || length > maxCodePoints) {
            throw onError.create(field + " length is out of bounds");
        }
        return text;
    }

    /**
     * Extracts an optional non-blank textual field from {@code node}, returning
     * {@link Optional#empty()} when absent, {@code null}, non-textual, or blank.
     *
     * @param node parent JSON node
     * @param field field name
     * @return the optional non-blank text value
     */
    public static Optional<String> optionalNonBlankText(final JsonNode node, final String field) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        final JsonNode value = node.get(field);
        if (value == null
                || value.isNull()
                || !value.isTextual()
                || value.textValue().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.textValue());
    }

    /**
     * Extracts a required 32-bit integral field from {@code node}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the integer value
     * @throws E if the field is absent or not a 32-bit integral number
     */
    public static <E extends Exception> int requireInt(
            final JsonNode node, final String field, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw onError.create("missing required integer field: " + field);
        }
        return value.intValue();
    }

    /**
     * Extracts a required 64-bit integral field from {@code node}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the long value
     * @throws E if the field is absent or not a 64-bit integral number
     */
    public static <E extends Exception> long requireLong(
            final JsonNode node, final String field, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw onError.create("missing required long field: " + field);
        }
        return value.longValue();
    }

    /**
     * Extracts a required 64-bit integral field within {@code [min, max]}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param min inclusive lower bound
     * @param max inclusive upper bound
     * @param onError exception factory
     * @param <E> exception type
     * @return the bounded long value
     * @throws E if the field is absent, non-integral, or outside {@code [min, max]}
     */
    public static <E extends Exception> long requireBoundedLong(
            final JsonNode node,
            final String field,
            final long min,
            final long max,
            final MessageExceptionFactory<E> onError)
            throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw onError.create(field + " must be an integer");
        }
        final long number = value.longValue();
        if (number < min || number > max) {
            throw onError.create(field + " is out of bounds: " + number);
        }
        return number;
    }

    /**
     * Extracts an optional positive 64-bit integer (in {@code [1, max]}) from {@code value}.
     *
     * @param value candidate JSON value node, or {@code null}
     * @param max inclusive upper bound
     * @param onInvalidType exception factory when {@code value} is not a 64-bit integer
     * @param onOutOfRange exception factory when {@code value} is outside {@code [1, max]}
     * @param <E> exception type
     * @return {@link OptionalLong#empty()} when {@code value} is {@code null} or JSON null,
     *     otherwise the validated positive value
     * @throws E if {@code value} is non-integral or outside {@code [1, max]}
     */
    public static <E extends Exception> OptionalLong optionalPositiveLong(
            final JsonNode value,
            final long max,
            final MessageExceptionFactory<E> onInvalidType,
            final MessageExceptionFactory<E> onOutOfRange)
            throws E {
        Objects.requireNonNull(onInvalidType, "onInvalidType");
        Objects.requireNonNull(onOutOfRange, "onOutOfRange");
        if (value == null || value.isNull()) {
            return OptionalLong.empty();
        }
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw onInvalidType.create("must be an integer");
        }
        final long converted = value.longValue();
        if (converted < 1L || converted > max) {
            throw onOutOfRange.create("is outside the allowed range");
        }
        return OptionalLong.of(converted);
    }

    /**
     * Extracts a required boolean field from {@code node}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param onError exception factory
     * @param <E> exception type
     * @return the boolean value
     * @throws E if the field is absent or not a boolean
     */
    public static <E extends Exception> boolean requireBoolean(
            final JsonNode node, final String field, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (value == null || !value.isBoolean()) {
            throw onError.create(field + " must be a boolean");
        }
        return value.booleanValue();
    }

    /**
     * Extracts an optional boolean field from {@code node}, returning {@code fallback} when absent
     * or JSON null.
     *
     * @param node parent JSON node
     * @param field field name
     * @param fallback default value when absent or null
     * @param onError exception factory
     * @param <E> exception type
     * @return the boolean value or {@code fallback}
     * @throws E if the field is present and non-null but not a boolean
     */
    public static <E extends Exception> boolean optionalBoolean(
            final JsonNode node, final String field, final boolean fallback, final MessageExceptionFactory<E> onError)
            throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return fallback;
        }
        if (!value.isBoolean()) {
            throw onError.create("Expected boolean field: " + field);
        }
        return value.asBoolean();
    }

    /**
     * Extracts a required {@link ArrayNode} whose element count falls within
     * {@code [minItems, maxItems]}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param minItems inclusive minimum element count
     * @param maxItems inclusive maximum element count
     * @param onError exception factory
     * @param <E> exception type
     * @return the validated array node
     * @throws E if the field is absent, not an array, or outside {@code [minItems, maxItems]}
     */
    public static <E extends Exception> ArrayNode requireArray(
            final JsonNode node,
            final String field,
            final int minItems,
            final int maxItems,
            final MessageExceptionFactory<E> onError)
            throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode value = node.get(field);
        if (!(value instanceof ArrayNode array)) {
            throw onError.create(field + " must be an array");
        }
        if (array.size() < minItems || array.size() > maxItems) {
            throw onError.create(field + " size is out of bounds: " + array.size());
        }
        return array;
    }

    /**
     * Extracts a required JSON array of 32-bit integers from {@code node}.
     *
     * @param node parent JSON node
     * @param field field name
     * @param onError exception factory
     * @param <E> exception type
     * @return list of integer elements
     * @throws E if the field is absent, not an array, or contains a non-integer element
     */
    public static <E extends Exception> List<Integer> requireIntList(
            final JsonNode node, final String field, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(onError, "onError");
        final JsonNode child = node.get(field);
        if (child == null || !child.isArray()) {
            throw onError.create("Missing int array field: " + field);
        }
        final List<Integer> values = new ArrayList<>(child.size());
        for (final JsonNode element : child) {
            if (!element.isInt()) {
                throw onError.create("Non-int element in array field: " + field);
            }
            values.add(element.asInt());
        }
        return values;
    }

    /**
     * Extracts an optional ISO-8601 {@link Instant} from {@code value}.
     *
     * @param value candidate JSON value node, or {@code null}
     * @param requireUtcSuffix when {@code true}, requires the textual value to end with {@code "Z"}
     * @param onInvalidFormat exception factory when {@code value} is non-textual, blank, or lacks
     *     the required {@code "Z"} suffix
     * @param onParseError exception factory when {@link Instant#parse(CharSequence)} fails
     * @param <E> exception type
     * @return {@link Optional#empty()} when {@code value} is {@code null} or JSON null, otherwise
     *     the parsed {@link Instant}
     * @throws E if {@code value} is not a valid timestamp
     */
    public static <E extends Exception> Optional<Instant> optionalInstant(
            final JsonNode value,
            final boolean requireUtcSuffix,
            final MessageExceptionFactory<E> onInvalidFormat,
            final CauseExceptionFactory<E> onParseError)
            throws E {
        Objects.requireNonNull(onInvalidFormat, "onInvalidFormat");
        Objects.requireNonNull(onParseError, "onParseError");
        if (value == null || value.isNull()) {
            return Optional.empty();
        }
        if (!value.isTextual()) {
            throw onInvalidFormat.create("invalid timestamp");
        }
        final String text = value.textValue();
        if (text.isBlank() || (requireUtcSuffix && !text.endsWith("Z"))) {
            throw onInvalidFormat.create("invalid timestamp");
        }
        try {
            return Optional.of(Instant.parse(text));
        } catch (DateTimeParseException invalid) {
            throw onParseError.create("invalid timestamp", invalid);
        }
    }

    /**
     * Extracts an optional HTTP ETag header value from {@code value}, rejecting blank text,
     * over-long values, and CR/LF characters.
     *
     * @param value candidate JSON value node, or {@code null}
     * @param maxLength maximum allowed UTF-16 length
     * @param onError exception factory
     * @param <E> exception type
     * @return {@link Optional#empty()} when {@code value} is {@code null} or JSON null, otherwise
     *     the validated ETag string
     * @throws E if {@code value} is not a valid ETag string
     */
    public static <E extends Exception> Optional<String> optionalEtag(
            final JsonNode value, final int maxLength, final MessageExceptionFactory<E> onError) throws E {
        Objects.requireNonNull(onError, "onError");
        if (value == null || value.isNull()) {
            return Optional.empty();
        }
        if (!value.isTextual()) {
            throw onError.create("invalid etag");
        }
        final String text = value.textValue();
        if (text.isBlank() || text.length() > maxLength || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
            throw onError.create("invalid etag");
        }
        return Optional.of(text);
    }
}

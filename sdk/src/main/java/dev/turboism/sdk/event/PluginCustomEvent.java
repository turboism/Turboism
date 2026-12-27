package dev.turboism.sdk.event;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable cross-plugin envelope event routed by logical {@code (providerId, eventId)} topic
 * without sharing plugin-defined JVM bytecode across ClassLoaders.
 *
 * <p>Payloads are recursively validated and deep-copied into immutable pure-data structures.
 * Only {@code null}, primitive wrappers ({@link Boolean}, {@link Byte}, {@link Short},
 * {@link Integer}, {@link Long}, {@link Float}, {@link Double}), {@link String}, defensively
 * copied {@code byte[]}, immutable {@link List}s, and immutable {@link String}-keyed {@link Map}s
 * are permitted. Host object handles, filesystem {@link java.nio.file.Path} values, and arbitrary
 * Java instances are rejected, and nesting depth, total entry count, and estimated byte size are
 * strictly bounded.</p>
 *
 * @param providerId reverse-domain plugin identifier of the declaring event provider
 * @param eventId stable lowercase event identifier declared in {@code eventExports}
 * @param contractVersion semantic {@code MAJOR.MINOR.PATCH} version of the exported event contract
 * @param payload immutable pure-data payload map delivered to authorized subscribers
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record PluginCustomEvent(String providerId, String eventId, String contractVersion, Map<String, ?> payload)
        implements TurboismEvent {

    /** Maximum permitted container nesting depth for {@link #payload()}. */
    public static final int MAX_PAYLOAD_DEPTH = 16;

    /** Maximum total map entries and list elements permitted across the entire {@link #payload()} tree. */
    public static final int MAX_PAYLOAD_ENTRIES = 256;

    /** Maximum estimated serialized byte budget permitted for {@link #payload()}. */
    public static final int MAX_PAYLOAD_BYTES = 256 * 1024;

    private static final int SCALAR_COST_BYTES = 8;

    /**
     * Validates metadata fields and defensively deep-copies {@code payload} into an immutable
     * pure-data tree within explicit depth, entry-count, and byte-size limits.
     *
     * @param providerId reverse-domain plugin identifier of the declaring event provider
     * @param eventId stable lowercase event identifier declared in {@code eventExports}
     * @param contractVersion semantic {@code MAJOR.MINOR.PATCH} version of the exported event contract
     * @param payload pure-data payload map (or {@code null} for an empty payload)
     */
    public PluginCustomEvent {
        providerId = requireNonBlank(providerId, "providerId");
        eventId = requireNonBlank(eventId, "eventId");
        contractVersion = requireNonBlank(contractVersion, "contractVersion");
        payload = sanitizeRootPayload(payload);
    }

    /**
     * Sanitizes and validates a candidate custom event payload map using the same pure-data and
     * size constraints enforced by {@link PluginCustomEvent}.
     *
     * @param payload candidate payload map, or {@code null} for an empty map
     * @return deeply immutable copy of {@code payload}
     * @throws IllegalArgumentException if any key, value type, depth, entry count, or byte budget is invalid
     */
    public static Map<String, ?> sanitizePayload(final Map<String, ?> payload) {
        return sanitizeRootPayload(payload);
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static Map<String, ?> sanitizeRootPayload(final Map<String, ?> payload) {
        if (payload == null || payload.isEmpty()) {
            return Map.of();
        }
        final PayloadBudget budget = new PayloadBudget();
        return sanitizeMap(payload, 1, budget);
    }

    private static Map<String, Object> sanitizeMap(
            final Map<?, ?> source, final int depth, final PayloadBudget budget) {
        if (depth > MAX_PAYLOAD_DEPTH) {
            throw new IllegalArgumentException(
                    "PluginCustomEvent payload nesting depth exceeds maximum of " + MAX_PAYLOAD_DEPTH);
        }
        final Map<String, Object> copy = new LinkedHashMap<>(source.size() * 2);
        for (final Map.Entry<?, ?> entry : source.entrySet()) {
            final Object rawKey = entry.getKey();
            if (!(rawKey instanceof String key)) {
                throw new IllegalArgumentException("PluginCustomEvent payload map keys must be non-null String values");
            }
            budget.recordEntry();
            budget.recordBytes(key.getBytes(StandardCharsets.UTF_8).length);
            final Object sanitizedValue = sanitizeValue(entry.getValue(), depth + 1, budget);
            copy.put(key, sanitizedValue);
        }
        return Collections.unmodifiableMap(copy);
    }

    private static List<Object> sanitizeList(final List<?> source, final int depth, final PayloadBudget budget) {
        if (depth > MAX_PAYLOAD_DEPTH) {
            throw new IllegalArgumentException(
                    "PluginCustomEvent payload nesting depth exceeds maximum of " + MAX_PAYLOAD_DEPTH);
        }
        final List<Object> copy = new ArrayList<>(source.size());
        for (final Object item : source) {
            budget.recordEntry();
            copy.add(sanitizeValue(item, depth + 1, budget));
        }
        return Collections.unmodifiableList(copy);
    }

    private static Object sanitizeValue(final Object value, final int depth, final PayloadBudget budget) {
        if (value == null) {
            budget.recordBytes(SCALAR_COST_BYTES);
            return null;
        }
        if (value instanceof Boolean
                || value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof Float
                || value instanceof Double) {
            budget.recordBytes(SCALAR_COST_BYTES);
            return value;
        }
        if (value instanceof String text) {
            budget.recordBytes(text.getBytes(StandardCharsets.UTF_8).length);
            return text;
        }
        if (value instanceof byte[] bytes) {
            budget.recordBytes(bytes.length);
            return bytes.clone();
        }
        if (value instanceof List<?> list) {
            return sanitizeList(list, depth, budget);
        }
        if (value instanceof Map<?, ?> map) {
            return sanitizeMap(map, depth, budget);
        }
        throw new IllegalArgumentException("Unsupported PluginCustomEvent payload value type: "
                + value.getClass().getName());
    }

    private static final class PayloadBudget {
        private int entries;
        private int bytes;

        private void recordEntry() {
            entries++;
            if (entries > MAX_PAYLOAD_ENTRIES) {
                throw new IllegalArgumentException(
                        "PluginCustomEvent payload entry count exceeds maximum of " + MAX_PAYLOAD_ENTRIES);
            }
        }

        private void recordBytes(final int amount) {
            if (amount < 0 || bytes > MAX_PAYLOAD_BYTES - amount) {
                throw new IllegalArgumentException(
                        "PluginCustomEvent payload byte size exceeds maximum of " + MAX_PAYLOAD_BYTES);
            }
            bytes += amount;
        }
    }
}

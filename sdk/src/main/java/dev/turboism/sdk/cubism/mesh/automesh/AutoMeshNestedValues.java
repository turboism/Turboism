package dev.turboism.sdk.cubism.mesh.automesh;

import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Canonical JSON validation for nested auto-mesh parameter descriptors.
 *
 * <p>Nested values travel through the existing canonical text channel as strict JSON text. This
 * helper owns the conversion between descriptor defaults, parsed JSON-native values and canonical
 * JSON text, so object, array and map descriptors share one grammar and deterministic ordering.</p>
 */
final class AutoMeshNestedValues {

    private static final String ARRAY_ITEM_CONTEXT = "array item";
    private static final String MAP_VALUE_CONTEXT = "map value";

    private AutoMeshNestedValues() {}

    static void requireObjectFields(final List<AlgorithmParameterDescriptor> fields) {
        Objects.requireNonNull(fields, "fields");
        if (fields.isEmpty() || fields.size() > AlgorithmParameterDescriptor.MAX_OBJECT_FIELDS) {
            throw new IllegalArgumentException(
                    "fields must contain between 1 and " + AlgorithmParameterDescriptor.MAX_OBJECT_FIELDS + " entries");
        }
        final HashSet<String> ids = new HashSet<>();
        int childDepth = 0;
        for (final AlgorithmParameterDescriptor field : fields) {
            Objects.requireNonNull(field, "field");
            if (!ids.add(field.id())) {
                throw new IllegalArgumentException("field ids must be unique: " + field.id());
            }
            childDepth = Math.max(childDepth, depth(field));
        }
        requireDepth(childDepth + 1, "object");
    }

    static void requireElementDepth(final AlgorithmParameterDescriptor element, final String kind) {
        Objects.requireNonNull(element, "element");
        requireDepth(depth(element) + 1, kind);
    }

    static String defaultObject(final List<AlgorithmParameterDescriptor> fields) {
        final LinkedHashMap<String, Object> value = new LinkedHashMap<>();
        for (final AlgorithmParameterDescriptor field : fields) {
            value.put(field.id(), toJsonValue(field, field.canonicalDefaultValue()));
        }
        return Json.stringify(value);
    }

    static String canonicalObject(final List<AlgorithmParameterDescriptor> fields, final String value) {
        requireStructuredText(value);
        final Map<String, ?> parsed = parseJsonObject(value);
        final Map<String, AlgorithmParameterDescriptor> declared = new LinkedHashMap<>();
        for (final AlgorithmParameterDescriptor field : fields) {
            declared.put(field.id(), field);
        }
        for (final String key : parsed.keySet()) {
            if (!declared.containsKey(key)) {
                throw new IllegalArgumentException("object field is not declared: " + key);
            }
        }
        final LinkedHashMap<String, Object> canonical = new LinkedHashMap<>();
        for (final AlgorithmParameterDescriptor field : fields) {
            final String fieldCanonical;
            if (!parsed.containsKey(field.id())) {
                fieldCanonical = field.canonicalDefaultValue();
            } else {
                fieldCanonical = canonicalChild(field, parsed.get(field.id()), field.id());
            }
            canonical.put(field.id(), toJsonValue(field, fieldCanonical));
        }
        return Json.stringify(canonical);
    }

    static String canonicalArray(
            final AlgorithmParameterDescriptor element, final int minItems, final int maxItems, final String value) {
        requireStructuredText(value);
        final List<?> parsed = parseJsonArray(value);
        if (parsed.size() < minItems || parsed.size() > maxItems) {
            throw new IllegalArgumentException(
                    "array must contain between " + minItems + " and " + maxItems + " items");
        }
        final List<Object> canonical = new ArrayList<>(parsed.size());
        for (final Object item : parsed) {
            final String itemCanonical = canonicalChild(element, item, ARRAY_ITEM_CONTEXT);
            canonical.add(toJsonValue(element, itemCanonical));
        }
        return Json.stringify(canonical);
    }

    static String canonicalMap(
            final AlgorithmParameterDescriptor valueDescriptor, final int maxEntries, final String value) {
        requireStructuredText(value);
        final Map<String, ?> parsed = parseJsonObject(value);
        if (parsed.size() > maxEntries) {
            throw new IllegalArgumentException("map must contain at most " + maxEntries + " entries");
        }
        final TreeMap<String, Object> canonical = new TreeMap<>();
        for (final Map.Entry<String, ?> entry : parsed.entrySet()) {
            final String key = entry.getKey();
            AutoMeshContracts.requireValue(key, "map key");
            final String childCanonical = canonicalChild(valueDescriptor, entry.getValue(), MAP_VALUE_CONTEXT);
            canonical.put(key, toJsonValue(valueDescriptor, childCanonical));
        }
        return Json.stringify(canonical);
    }

    private static String canonicalChild(
            final AlgorithmParameterDescriptor descriptor, final Object jsonValue, final String context) {
        validateJsonValue(descriptor, jsonValue, context);
        return descriptor.canonicalize(jsonText(jsonValue, context));
    }

    private static void validateJsonValue(
            final AlgorithmParameterDescriptor descriptor, final Object value, final String context) {
        if (value == null) {
            throw new IllegalArgumentException(context + " must not be null");
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.IntParameter) {
            if (!(value instanceof Long
                    || value instanceof Integer
                    || value instanceof Short
                    || value instanceof Byte)) {
                throw new IllegalArgumentException(context + " must be a JSON integer");
            }
            return;
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.DoubleParameter) {
            if (!(value instanceof Number)) {
                throw new IllegalArgumentException(context + " must be a JSON number");
            }
            return;
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.BoolParameter) {
            if (!(value instanceof Boolean)) {
                throw new IllegalArgumentException(context + " must be a JSON boolean");
            }
            return;
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.EnumParameter
                || descriptor instanceof AlgorithmParameterDescriptor.TextParameter) {
            if (!(value instanceof String)) {
                throw new IllegalArgumentException(context + " must be a JSON string");
            }
            return;
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.ArrayParameter) {
            if (!(value instanceof List<?>)) {
                throw new IllegalArgumentException(context + " must be a JSON array");
            }
            return;
        }
        if (!(value instanceof Map<?, ?>)) {
            throw new IllegalArgumentException(context + " must be a JSON object");
        }
    }

    static Object toJsonValue(final AlgorithmParameterDescriptor descriptor, final String canonicalText) {
        if (descriptor instanceof AlgorithmParameterDescriptor.IntParameter) {
            return Long.parseLong(canonicalText);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.DoubleParameter) {
            return new BigDecimal(canonicalText);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.BoolParameter) {
            return Boolean.valueOf(canonicalText);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.EnumParameter
                || descriptor instanceof AlgorithmParameterDescriptor.TextParameter) {
            return canonicalText;
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.ObjectParameter) {
            return parseJsonObject(canonicalText);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.ArrayParameter) {
            return parseJsonArray(canonicalText);
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.MapParameter) {
            return parseJsonObject(canonicalText);
        }
        throw new IllegalArgumentException("unsupported parameter descriptor: " + descriptor);
    }

    static String jsonText(final Object value, final String context) {
        if (value == null) {
            throw new IllegalArgumentException(context + " must not be null");
        }
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Boolean bool) {
            return Boolean.toString(bool);
        }
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return value.toString();
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }
        if (value instanceof Map<?, ?> map) {
            return Json.stringify(requireStringKeyedMap(map, context));
        }
        if (value instanceof List<?> list) {
            return Json.stringify(list);
        }
        throw new IllegalArgumentException(context + " is not a JSON scalar, object or array");
    }

    static int depth(final AlgorithmParameterDescriptor descriptor) {
        if (descriptor instanceof AlgorithmParameterDescriptor.ObjectParameter object) {
            int childDepth = 0;
            for (final AlgorithmParameterDescriptor field : object.fields()) {
                childDepth = Math.max(childDepth, depth(field));
            }
            return childDepth + 1;
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.ArrayParameter array) {
            return depth(array.element()) + 1;
        }
        if (descriptor instanceof AlgorithmParameterDescriptor.MapParameter map) {
            return depth(map.value()) + 1;
        }
        return 1;
    }

    private static void requireDepth(final int depth, final String kind) {
        if (depth > AlgorithmParameterDescriptor.MAX_NESTING_DEPTH) {
            throw new IllegalArgumentException(kind + " exceeds the maximum parameter nesting depth of "
                    + AlgorithmParameterDescriptor.MAX_NESTING_DEPTH);
        }
    }

    private static void requireStructuredText(final String value) {
        Objects.requireNonNull(value, "value");
        if (value.length() > AlgorithmParameterDescriptor.MAX_STRUCTURED_VALUE_LENGTH) {
            throw new IllegalArgumentException("structured value must contain at most "
                    + AlgorithmParameterDescriptor.MAX_STRUCTURED_VALUE_LENGTH
                    + " characters");
        }
    }

    private static Map<String, ?> parseJsonObject(final String text) {
        try {
            return Json.parseObject(text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("value must be a strict JSON object: " + invalid.getMessage(), invalid);
        }
    }

    private static List<?> parseJsonArray(final String text) {
        try {
            return Json.parseArray(text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("value must be a strict JSON array: " + invalid.getMessage(), invalid);
        }
    }

    private static Map<String, Object> requireStringKeyedMap(final Map<?, ?> map, final String context) {
        final LinkedHashMap<String, Object> copied = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(context + " object keys must be strings");
            }
            copied.put(key, entry.getValue());
        }
        return copied;
    }
}
